package cz.incad.kramerius.statistics.accesslogs;


import com.google.inject.Inject;
import com.google.inject.Provider;
import cz.incad.kramerius.security.RightsReturnObject;
import cz.incad.kramerius.security.User;
import cz.incad.kramerius.security.impl.criteria.utils.CriteriaLicenseUtils;
import cz.incad.kramerius.statistics.ReportedAction;
import cz.incad.kramerius.statistics.StatisticReport;
import cz.incad.kramerius.statistics.StatisticsAccessLogSupport;
import cz.incad.kramerius.statistics.accesslogs.solr.SolrStatisticsAccessLogImpl;
import cz.incad.kramerius.utils.IPAddressUtils;
import org.json.JSONObject;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;


public class AsyncStatisticsAccessLog extends AbstractStatisticsAccessLog {
    private static final int QUEUE_CAPACITY = 10000;
    private static final int BATCH_SIZE = 100;
    private static final int BATCH_FLUSH_SECONDS = 5;

    @Inject
    Provider<User> userProvider;
    @Inject
    Provider<HttpServletRequest> requestProvider;

    private final SolrStatisticsAccessLogImpl delegate;
    private final BlockingQueue<AccessEvent> queue;
    private final Thread worker;
    private volatile boolean running = true;
    private final AtomicLong droppedEvents = new AtomicLong(0);
    private volatile long lastQueueFullWarningTime;

    @Inject
    public AsyncStatisticsAccessLog(SolrStatisticsAccessLogImpl delegate) {
        this.delegate = delegate;
        this.queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
        this.worker = new Thread(this::runWorker, "async-statistics-access-log");
        this.worker.setDaemon(true);
        this.worker.start();
    }

    @Override
    public void reportAccess(final String pid, final String streamName, final String actionName) throws IOException {
        reportAccess(pid, streamName, actionName, null);
    }

    @Override
    public void reportAccess(final String pid, final String streamName, final String actionName,
                             final Map<String, String> extraFields) throws IOException {
        if (!running) {
            return;
        }
        User user = userProvider.get();
        HttpServletRequest request = requestProvider.get();

        String sessionToken = null;
        String userLogin = null;
        String userSessionAttributes = null;

        if (user != null) {
            sessionToken = request.getSession().getId();
            userLogin = user.getLoginname();
            if (user.getSessionAttributes() != null) {
                userSessionAttributes = new JSONObject(user.getSessionAttributes()).toString();
            }
        }

        RightsReturnObject rightsReturnObject = CriteriaLicenseUtils.currentThreadReturnObject.get();
        Map<String, String> evaluateInfoMap =
                rightsReturnObject != null ? rightsReturnObject.getEvaluateInfoMap() : new HashMap<>();

        String referer = request.getHeader("Referer");
        String client = request.getHeader("client");

        AccessEvent event = new AccessEvent(
                pid,
                streamName,
                actionName,
                new Date(),
                sessionToken,
                request.getRequestURL().toString(),
                IPAddressUtils.getRemoteAddress(request),
                referer,
                client,
                userLogin,
                userSessionAttributes,
                evaluateInfoMap,
                extraFields
        );
        if (!running) {
            return;
        }
        if (!queue.offer(event)) {
            handleQueueFull(pid);
        }
    }

    private void runWorker() {
        while (running || !queue.isEmpty()) {
            try {
                AccessEvent event = queue.poll(1, TimeUnit.SECONDS);
                if (event != null) {
                    processBatch(event);
                }
            } catch (InterruptedException e) {
                if (running) {
                    LOGGER.log(Level.WARNING, "Statistics access log worker interrupted.", e);
                }
                // Při vypínání pokračujeme ve zpracování zbývajících událostí ve frontě.
            } catch (Exception e) {
                LOGGER.log(Level.SEVERE, "Error while processing statistics access event.", e);
            }
        }
    }

    private void processBatch(AccessEvent firstEvent) {
        List<AccessEvent> batch = new ArrayList<>();
        batch.add(firstEvent);

        // Maximální doba sbírání událostí od první události.
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BATCH_FLUSH_SECONDS);
        while (batch.size() < BATCH_SIZE) {
            // Při vypínání už nečekáme na další události.
            if (!running) {
                queue.drainTo(batch, BATCH_SIZE - batch.size());
                break;
            }
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            try {
                AccessEvent event = queue.poll(remaining, TimeUnit.NANOSECONDS);
                if (event == null) {
                    break;
                }
                batch.add(event);
            } catch (InterruptedException e) {
                if (running) {
                    LOGGER.log(Level.WARNING, "Statistics access log worker interrupted.", e);
                }
                break;
            }
        }
        try {
            delegate.processAccessEvents(batch);
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Error processing statistics access batch.", e);
        }
    }

    private void handleQueueFull(String pid) {
        long dropped = droppedEvents.incrementAndGet();
        long now = System.currentTimeMillis();
        if (now - lastQueueFullWarningTime >= 60_000) {
            synchronized (this) {
                if (now - lastQueueFullWarningTime >= 60_000) {
                    lastQueueFullWarningTime = now;
                    LOGGER.warning("Statistics access log queue is full. " + "Dropped events so far: " + dropped
                            + ", latest PID: " + pid
                    );
                }
            }
        }
    }

    @Override
    public void processAccessLog(ReportedAction reportedAction, StatisticsAccessLogSupport sup) {
        delegate.processAccessLog(reportedAction, sup);
    }

    @Override
    public StatisticReport[] getAllReports() {
        return delegate.getAllReports();
    }

    @Override
    public StatisticReport getReportById(String reportId) {
        return delegate.getReportById(reportId);
    }

    @Override
    public int cleanData(Date dateFrom, Date dateTo) throws IOException {
        return delegate.cleanData(dateFrom, dateTo);
    }

    @Override
    public void refresh() throws IOException {
        delegate.refresh();
    }

    public void shutdown() {
        running = false;
        worker.interrupt();
        try {
            worker.join(10_000);
            if (worker.isAlive()) {
                LOGGER.warning("Statistics access log worker did not stop within 10 seconds.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOGGER.log(Level.WARNING, "Interrupted while waiting for statistics access log worker.", e);
        }
    }

}
