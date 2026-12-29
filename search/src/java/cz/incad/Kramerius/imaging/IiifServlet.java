package cz.incad.Kramerius.imaging;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.name.Named;
import cz.incad.Kramerius.AbstractImageServlet;
import cz.incad.Kramerius.imaging.utils.CDKIIIFServletUtils;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.cdk.CDKUtils;
import cz.incad.kramerius.iiif.IIIFRequestGuard;
import cz.incad.kramerius.iiif.IIIFUtils;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.Instances;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.OneInstance;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.DeleteTriggerSupport;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.item.ProxyItemHandler;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.source.CDKDocumentSourceProvider;
import cz.incad.kramerius.security.RightsResolver;
import cz.incad.kramerius.security.SecuredActions;
import cz.incad.kramerius.security.User;
import cz.incad.kramerius.statistics.ReportedAction;
import cz.incad.kramerius.statistics.AccessLogFields;
import cz.incad.kramerius.statistics.ImageAccessKind;
import cz.incad.kramerius.statistics.ImageAccessLogPolicy;
import cz.incad.kramerius.statistics.accesslogs.solr.SolrStatisticsAccessLogImpl;
import cz.incad.kramerius.statistics.accesslogs.AggregatedAccessLogs;
import cz.incad.kramerius.utils.FedoraUtils;
import cz.incad.kramerius.utils.IPAddressUtils;
import cz.incad.kramerius.utils.RESTHelper;
import cz.incad.kramerius.utils.conf.KConfiguration;
import cz.incad.kramerius.utils.imgs.KrameriusImageSupport;
import cz.incad.kramerius.utils.pid.LexerException;
import cz.inovatika.monitoring.APICallMonitor;
import cz.inovatika.monitoring.ApiCallEvent;
import org.apache.commons.lang3.tuple.Triple;
import org.apache.commons.io.IOUtils;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.ceskaexpedice.akubra.AkubraRepository;
import org.json.JSONException;
import org.json.JSONObject;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.net.HttpURLConnection;
import java.net.URLDecoder;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.StringTokenizer;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Created by rumanekm on 5.8.15.
 */
public class IiifServlet extends AbstractImageServlet {

    @Inject
    @Named("cachedSolrAccess")
    private SolrAccess solrAccess;

    @Inject
    private CDKDocumentSourceProvider documentProvider;

    @Inject
    @Named("cachedRightsResolver")
    private RightsResolver rightsResolver;

    @Inject
    private Provider<User> userProvider;

    @Inject
    private AkubraRepository akubraRepository;

    @Inject
    DeleteTriggerSupport deleteTriggerSupport;


    @Inject
    AggregatedAccessLogs aggregatedAccessLogs;

    @Inject
    APICallMonitor apiCallMonitor;

    // CDK injection
    @Inject
    Instances instances;

    @Inject
    @jakarta.inject.Named("forward-client")
    Provider<CloseableHttpClient> apacheClient;


    private static final java.util.logging.Logger LOGGER = java.util.logging.Logger.getLogger(IiifServlet.class.getName());
    private static final long PROBE_CACHE_TTL_MS = 60_000L;
    private static final int PROBE_CACHE_MAX_SIZE = 10000;
    private final Map<String, ProbeCacheEntry> probeCache = new ConcurrentHashMap<>();

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        ApiCallEvent infoJsonEvent = null;
        try {
            boolean cdkServerMode = KConfiguration.getInstance().getConfiguration().getBoolean("cdk.server.mode");
            if (cdkServerMode) {
                String requestURL = req.getRequestURL().toString();
                String zoomUrl = DeepZoomServlet.disectZoom(requestURL);
                boolean monitorInfoJson = zoomUrl != null && zoomUrl.endsWith("/info.json");
                StringTokenizer tokenizer = new StringTokenizer(zoomUrl, "/");

                if (!tokenizer.hasMoreTokens()) {
                    resp.sendError(HttpServletResponse.SC_BAD_REQUEST);
                    return;
                }

                String firstToken = URLDecoder.decode(tokenizer.nextToken(), "UTF-8");
                String pid;
                String acronym = null;

                if (!firstToken.contains(":")) {
                    acronym = firstToken;
                    if (tokenizer.hasMoreTokens()) {
                        pid = URLDecoder.decode(tokenizer.nextToken(), "UTF-8");
                    } else {
                        resp.sendError(HttpServletResponse.SC_BAD_REQUEST, "Missing PID after acronym: " + acronym);
                        return;
                    }
                } else {
                    pid = firstToken;
                }

                if (monitorInfoJson) {
                    infoJsonEvent = this.apiCallMonitor.start("/iiif", zoomUrl, req.getQueryString(), "GET", pid);
                }

                if (acronym == null) {
                    long sourceLookupStart = System.currentTimeMillis();
                    List<String> sources = this.documentProvider.getDocumentSources(pid);
                    if (sources != null && !sources.isEmpty()) {
                        acronym = sources.stream().filter(instances::isEnabledInstance).findFirst().orElse(sources.get(0));
                    } else {
                        acronym = this.documentProvider.getDocumentSource(pid);
                    }
                    addSnapshot(infoJsonEvent, "source-resolution", sourceLookupStart, System.currentTimeMillis());
                    //acronym = defaultDocumentSource(pid);
                }

                if (infoJsonEvent != null && acronym != null) {
                    infoJsonEvent.addLabel(acronym);
                }

                OneInstance sourceInstance = acronym != null ? instances.find(acronym) : null;
                if (sourceInstance != null && !sourceInstance.isConnected()) {
                    if (infoJsonEvent != null) infoJsonEvent.setStatusCode(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                    resp.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                    resp.setContentType("application/json;charset=UTF-8");
                    resp.getWriter().write(new JSONObject()
                            .put("code", "source_disabled")
                            .put("source", acronym)
                            .put("message", "The requested source is currently disabled")
                            .toString());
                    return;
                }

                String forwardUrl = forwardUrl(acronym);
                if (forwardUrl == null) {
                    if (infoJsonEvent != null) infoJsonEvent.setStatusCode(HttpServletResponse.SC_NOT_FOUND);
                    resp.sendError(HttpServletResponse.SC_NOT_FOUND, "Source not found for PID: " + pid + (acronym != null ? " (acronym: " + acronym + ")" : ""));
                    return;
                }

                String cdkIiifBaseUrl = forwardUrl + (forwardUrl.endsWith("/") ? "" : "/") + "api/cdk/v7.0/forward/iiif/" + pid;
                StringBuilder iiifUrl = new StringBuilder(cdkIiifBaseUrl);
                boolean isInfoRequest = false;
                List<String> iiifTokens = new ArrayList<>();
                while (tokenizer.hasMoreTokens()) {
                    String token = tokenizer.nextToken();
                    iiifTokens.add(token);
                    iiifUrl.append("/").append(token);
                    if ("info.json".equals(token)) isInfoRequest = true;
                }

                if (isInfoRequest) {
                    proxyInfoJson(acronym, iiifUrl.toString(), req, resp, infoJsonEvent);
                } else {
                    String region = iiifTokens.size() > 0 ? iiifTokens.get(0) : null;
                    String size = iiifTokens.size() > 1 ? iiifTokens.get(1) : null;
                    int maxTileSize = KConfiguration.getInstance().getConfiguration()
                            .getInt("iiif.tile.maxsize", IIIFRequestGuard.DEFAULT_MAX_TILE_SIZE);
                    if (IIIFRequestGuard.requiresInfoJsonProbe(region, size, maxTileSize)) {
                        //int status = probeInfoJson(acronym, cdkIiifBaseUrl + "/info.json", req);
                        int status = probeInfoJsonCached(acronym, pid, cdkIiifBaseUrl + "/info.json", req);
                        if (status != HttpServletResponse.SC_OK) {
                            resp.sendError(status);
                            return;
                        }
                    }
                    proxyTile(acronym, iiifUrl.toString(), req, resp);
                }
            } else {
                String requestURL = req.getRequestURL().toString();
                String zoomUrl = DeepZoomServlet.disectZoom(requestURL);
                StringTokenizer tokenizer = new StringTokenizer(zoomUrl, "/");
                String pid = tokenizer.nextToken();

                pid = URLDecoder.decode(pid, "UTF-8");

                ObjectPidsPath[] paths = solrAccess.getPidPaths(pid);
                boolean permited = false;
                for (ObjectPidsPath pth : paths) {
                    permited = this.rightsResolver.isActionAllowed(userProvider.get(), SecuredActions.A_READ.getFormalName(), pid, null, pth.injectRepository()).flag();
                    if (permited) break;
                }
                if (permited) {
                    try {
                        String u = IIIFUtils.iiifImageEndpoint(pid, akubraRepository);
                        if (u != null) {
                            StringBuilder url = new StringBuilder(u);
                            List<String> imageTokens = new ArrayList<>();
                            while (tokenizer.hasMoreTokens()) {
                                String nextToken = tokenizer.nextToken();
                                imageTokens.add(nextToken);
                                url.append("/").append(nextToken);
                                if ("info.json".equals(nextToken)) {
                                    reportAccess(pid);
                                    resp.setContentType("application/ld+json");
                                    resp.setCharacterEncoding("UTF-8");
                                    String json = IIIFUtils.fetchInfoJson(url.toString());
                                    JSONObject object = new JSONObject(json);
                                    String urlRequest = req.getRequestURL().toString();
                                    object.put("@id", urlRequest.substring(0, urlRequest.lastIndexOf('/')));
                                    PrintWriter out = resp.getWriter();
                                    out.print(object.toString());
                                    out.flush();
                                    return;
                                }
                            }
                            reportRegionAccess(pid, imageTokens, req);
                            copyFromImageServer(url.toString(), resp);
                        } else {
                            LOGGER.severe(String.format("No iip url for %s", pid));
                            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                        }
                    } catch (JSONException e) {
                        LOGGER.log(Level.SEVERE, e.getMessage(), e);
                        resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                    }
                } else {
                    resp.sendError(HttpServletResponse.SC_FORBIDDEN);
                }
            }
        } catch (IOException e) {
            if (infoJsonEvent != null) infoJsonEvent.setStatusCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        } catch (Exception e) {
            if (infoJsonEvent != null) infoJsonEvent.setStatusCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        } finally {
            if (infoJsonEvent != null) {
                if (infoJsonEvent.getStatusCode() == 0) {
                    infoJsonEvent.setStatusCode(HttpServletResponse.SC_OK);
                }
                this.apiCallMonitor.stop(infoJsonEvent, monitoringUserId());
            }
        }
    }

    @Override
    public KrameriusImageSupport.ScalingMethod getScalingMethod() {
        return null;
    }

    @Override
    public boolean turnOnIterateScaling() {
        return false;
    }

    /**
     * Logs an IIIF image request (region/size/rotation/quality) unless it is a tile of a zoomable viewer:
     * the viewers ask for info.json first (logged) and then load dozens of tiles per page.
     */
    private void reportRegionAccess(String pid, List<String> imageTokens, HttpServletRequest req) {
        if (imageTokens.size() != 4) {
            return;
        }
        try {
            String region = URLDecoder.decode(imageTokens.get(0), "UTF-8");
            String size = URLDecoder.decode(imageTokens.get(1), "UTF-8");
            int maxTileSize = KConfiguration.getInstance().getConfiguration()
                    .getInt("iiif.tile.maxsize", ImageAccessLogPolicy.DEFAULT_MAX_TILE_SIZE);
            boolean logTiles = KConfiguration.getInstance().getConfiguration()
                    .getBoolean(ImageAccessLogPolicy.CONF_LOG_TILES, false);
            String intent = req.getHeader(SolrStatisticsAccessLogImpl.HEADER_INTENT);
            if (!ImageAccessLogPolicy.shouldLog(region, size, imageTokens.get(2), imageTokens.get(3), maxTileSize, intent, logTiles)) {
                return;
            }
            this.aggregatedAccessLogs.reportAccess(pid, FedoraUtils.IMG_FULL_STREAM, ReportedAction.READ.name(),
                    AccessLogFields.kind(ImageAccessLogPolicy.kindOf(region, size, imageTokens.get(2), imageTokens.get(3), maxTileSize, intent)));
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Can't write statistic records for " + pid, e);
        }
    }

    private void reportAccess(String pid) {
        try {
            this.aggregatedAccessLogs.reportAccess(pid, FedoraUtils.IMG_FULL_STREAM, ReportedAction.READ.name(),
                    AccessLogFields.kind(ImageAccessKind.IIIF_INFO));
        } catch (Exception e) {
            LOGGER.log(Level.WARNING, "Can't write statistic records for " + pid, e);
        }
    }

    private static String afterServlet(String pathInfo) {
        String afterServlet = pathInfo.substring(pathInfo.indexOf("search/iiif/") + "search/iiif/".length());
        return afterServlet;
    }


    protected String forwardUrl(String source) {
        String baseurl = KConfiguration.getInstance().getConfiguration()
                .getString("cdk.collections.sources." + source + ".forwardurl");
        return baseurl;
    }


    private int probeInfoJson(String source, String url, HttpServletRequest req) throws IOException {
        org.apache.hc.client5.http.classic.methods.HttpGet get = new org.apache.hc.client5.http.classic.methods.HttpGet(url);
        get.setHeader("X-CDK-Probe", "1");
        CDKIIIFServletUtils.httpRequestAPIKey(source, get);
        String remoteAddress = IPAddressUtils.getRemoteAddress(req, KConfiguration.getInstance().getConfiguration());
        CDKIIIFServletUtils.httpRequestCDKPARAMETERS(source, this.userProvider.get(), remoteAddress, get);

        try (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse response = (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse) apacheClient.get().execute(get)) {
            int code = response.getCode();
            org.apache.hc.core5.http.HttpEntity entity = response.getEntity();
            if (entity != null) {
                org.apache.hc.core5.http.io.entity.EntityUtils.consume(entity);
            }
            return code;
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Error during probing info.json from: " + url, e);
            return HttpServletResponse.SC_INTERNAL_SERVER_ERROR;
        }
    }


    private void proxyInfoJson(String source, String url, HttpServletRequest req, HttpServletResponse resp, ApiCallEvent event) throws IOException {
        org.apache.hc.client5.http.classic.methods.HttpGet get = new org.apache.hc.client5.http.classic.methods.HttpGet(url);

        CDKIIIFServletUtils.httpRequestAPIKey(source, get);
        String remoteAddress = IPAddressUtils.getRemoteAddress(req, KConfiguration.getInstance().getConfiguration());
        CDKIIIFServletUtils.httpRequestCDKPARAMETERS(source, this.userProvider.get(), remoteAddress, get);

        long upstreamStart = System.currentTimeMillis();
        boolean upstreamSnapshotRecorded = false;
        try (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse response = (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse) apacheClient.get().execute(get)) {
            int code = response.getCode();
            if (event != null) event.setStatusCode(code);
            if (code == 200) {
                String json = org.apache.commons.io.IOUtils.toString(response.getEntity().getContent(), java.nio.charset.StandardCharsets.UTF_8);
                addSnapshot(event, "http-info-json/" + source, upstreamStart, System.currentTimeMillis());
                upstreamSnapshotRecorded = true;
                JSONObject object = new JSONObject(json);

                String urlRequest = req.getRequestURL().toString();
                if (urlRequest.endsWith("/info.json")) {
                    object.put("@id", urlRequest.substring(0, urlRequest.lastIndexOf("/info.json")));
                } else {
                    object.put("@id", urlRequest);
                }

                resp.setContentType("application/ld+json");
                resp.setCharacterEncoding("UTF-8");
                PrintWriter out = resp.getWriter();
                out.print(object.toString());
                out.flush();
            } else {
                addSnapshot(event, "http-info-json/" + source, upstreamStart, System.currentTimeMillis());
                upstreamSnapshotRecorded = true;
                LOGGER.log(Level.WARNING, "Remote info.json failed with code: {0} for URL: {1}", new Object[]{code, url});
                resp.sendError(code);
            }
        } catch (Exception e) {
            if (event != null) event.setStatusCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            addSnapshot(event, "http-info-json/" + source, upstreamStart, System.currentTimeMillis());
            upstreamSnapshotRecorded = true;
            LOGGER.log(Level.SEVERE, "Error during proxying info.json from: " + url, e);
            resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        } finally {
            if (!upstreamSnapshotRecorded) {
                addSnapshot(event, "http-info-json/" + source, upstreamStart, System.currentTimeMillis());
            }
        }
    }

    private void addSnapshot(ApiCallEvent event, String name, long start, long stop) {
        if (event != null) {
            event.getGranularTimeSnapshots().add(Triple.of(name, start, stop));
        }
    }

    private String monitoringUserId() {
        try {
            User user = this.userProvider.get();
            return user == null ? null : user.getLoginname();
        } catch (RuntimeException e) {
            LOGGER.log(Level.FINE, "Cannot resolve user for IIIF monitoring event", e);
            return null;
        }
    }


    private void proxyTile(String source, String url, HttpServletRequest req, HttpServletResponse resp) throws IOException {
        org.apache.hc.client5.http.classic.methods.HttpGet get = new org.apache.hc.client5.http.classic.methods.HttpGet(url);

        CDKIIIFServletUtils.httpRequestAPIKey(source, get);
        String remoteAddress = IPAddressUtils.getRemoteAddress(req, KConfiguration.getInstance().getConfiguration());
        CDKIIIFServletUtils.httpRequestCDKPARAMETERS(source, this.userProvider.get(), remoteAddress, get);

        org.apache.hc.core5.http.HttpEntity entity = null;

        try (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse response = (org.apache.hc.client5.http.impl.classic.CloseableHttpResponse) apacheClient.get().execute(get)) {
            int code = response.getCode();
            resp.setStatus(code);
            if (code == 200) {
                entity = response.getEntity();

                if (entity.getContentType() != null) {
                    resp.setContentType(entity.getContentType());
                }

                long contentLength = entity.getContentLength();
                if (contentLength >= 0) {
                    resp.setHeader("Content-Length", String.valueOf(contentLength));
                }
                resp.setHeader("Access-Control-Allow-Origin", "*");
                CDKIIIFServletUtils.copyCacheHeaders(response, resp);
                try (InputStream is = entity.getContent()) {
                    org.apache.commons.io.IOUtils.copy(is, resp.getOutputStream());
                }
                resp.getOutputStream().flush();
            } else {
                LOGGER.log(Level.WARNING, "Remote tile failed with code: {0} for URL: {1}", new Object[]{code, url});
                org.apache.hc.core5.http.io.entity.EntityUtils.consume(response.getEntity());
            }
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Error during proxying tile from: " + url, e);
            if (!resp.isCommitted()) {
                resp.sendError(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            }
        } finally {
            if (entity != null) {
                try {
                    org.apache.hc.core5.http.io.entity.EntityUtils.consume(entity);
                } catch (Exception e) {
                }
            }
        }

    }

    private int probeInfoJsonCached(String source, String pid, String url, HttpServletRequest req) throws IOException {
        String remoteAddress = IPAddressUtils.getRemoteAddress(req, KConfiguration.getInstance().getConfiguration());
        String header = CDKIIIFServletUtils.prepareHeader(source, this.userProvider.get(), remoteAddress);
        String cacheKey = source + "|" + pid + "|" + header;
        ProbeCacheEntry cached = probeCache.get(cacheKey);
        if (cached != null && cached.isValid()) {
            return cached.status;
        }
        int status = probeInfoJson(source, url, req);
        if (status == HttpServletResponse.SC_OK) {
            probeCache.put(cacheKey, new ProbeCacheEntry(status));
            cleanupProbeCache();
        } else {
            probeCache.remove(cacheKey);
        }
        return status;
    }

    private static class ProbeCacheEntry {
        private final int status;
        private final long createdAt;

        private ProbeCacheEntry(int status) {
            this.status = status;
            this.createdAt = System.currentTimeMillis();
        }

        private boolean isValid() {
            return System.currentTimeMillis() - createdAt < PROBE_CACHE_TTL_MS;
        }
    }

    private void cleanupProbeCache() {
        if (probeCache.size() <= PROBE_CACHE_MAX_SIZE) {
            return;
        }
        for (Map.Entry<String, ProbeCacheEntry> entry : probeCache.entrySet()) {
            if (!entry.getValue().isValid()) {
                probeCache.remove(entry.getKey(), entry.getValue());
            }
        }
    }

}
