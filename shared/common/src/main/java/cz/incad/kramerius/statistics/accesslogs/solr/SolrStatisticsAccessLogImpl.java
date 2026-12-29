package cz.incad.kramerius.statistics.accesslogs.solr;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.sun.jersey.api.client.Client;
import cz.incad.kramerius.ObjectModelsPath;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.database.VersionService;
import cz.incad.kramerius.security.SpecialObjects;
import cz.incad.kramerius.security.impl.criteria.Licenses;
import cz.incad.kramerius.statistics.accesslogs.AccessEvent;
import cz.incad.kramerius.statistics.ReportedAction;
import cz.incad.kramerius.statistics.StatisticReport;
import cz.incad.kramerius.statistics.StatisticsAccessLogSupport;
import cz.incad.kramerius.statistics.accesslogs.AbstractStatisticsAccessLog;
import cz.incad.kramerius.statistics.accesslogs.LogRecord;
import cz.incad.kramerius.statistics.accesslogs.LogRecordDetail;
import cz.incad.kramerius.statistics.accesslogs.utils.SElemUtils;
import cz.incad.kramerius.utils.XMLUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;
import cz.incad.kramerius.utils.solr.SolrUpdateUtils;
import cz.incad.kramerius.utils.solr.SolrUtils;
import org.apache.commons.configuration.Configuration;
import org.apache.http.client.HttpResponseException;
import org.apache.http.client.methods.CloseableHttpResponse;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClients;
import org.ceskaexpedice.akubra.AkubraRepository;
import org.json.JSONObject;
import org.w3c.dom.Document;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerException;
import javax.xml.xpath.XPathExpressionException;
import java.io.IOException;
import java.io.StringWriter;
import java.util.*;
import java.util.regex.Pattern;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.apache.http.HttpStatus.SC_OK;

public class SolrStatisticsAccessLogImpl extends AbstractStatisticsAccessLog {

    private static final String DATE_RANGE_START_YEAR_FIELD = "date_range_start.year";
    private static final String DATE_RANGE_END_YEAR_FIELD = "date_range_end.year";
    private static final String DATE_STR_FIELD = "date.str";


    private static final String SOLR_POINT = "k7.log.solr.point";
    private static final String SOLR_POINT_NEW = "api.log.point";


    static final java.util.logging.Logger LOGGER = java.util.logging.Logger.getLogger(SolrStatisticsAccessLogImpl.class.getName());


    @Inject
    @Named("new-index")
    SolrAccess solrAccess;

    @Inject
    AkubraRepository akubraRepository;


//    @Inject
//    LoggedUsersSingleton loggedUsersSingleton;

    @Inject
    Set<StatisticReport> reports;

    @Inject
    VersionService versionService;

    //private XPathFactory xpfactory;
    private Client client;
    private DocumentBuilderFactory documentBuilderFactory;

    public SolrStatisticsAccessLogImpl() {
        //this.xpfactory = XPathFactory.newInstance();

        this.client = Client.create();
        this.documentBuilderFactory = DocumentBuilderFactory.newInstance();

        client.setReadTimeout(Integer.parseInt(KConfiguration.getInstance().getProperty("http.timeout", "10000")));
        client.setConnectTimeout(Integer.parseInt(KConfiguration.getInstance().getProperty("http.timeout", "10000")));
    }

    @Override
    public void reportAccess(final String pid, final String streamName, String actionName) throws IOException {
        // Access logging is handled asynchronously by AsyncStatisticsAccessLog.
    }

    /** header sent by clients; comma separated values describe why the request was made */
    public static final String HEADER_INTENT = "X-Kramerius-Intent";
    public static final String HEADER_CLIENT_URL = "X-Kramerius-Client-Url";
    public static final String HEADER_CLIENT_APP = "X-Kramerius-Client-App";
    public static final String HEADER_CLIENT_VERSION = "X-Kramerius-Client-Version";

    static final int INTENT_MAX_VALUES = 5;
    static final int INTENT_MAX_LENGTH = 32;
    private static final Pattern INTENT_VALUE = Pattern.compile("[a-z0-9][a-z0-9-]*");

    static List<String> parseIntents(String header) {
        List<String> intents = new ArrayList<>();
        if (header == null) {
            return intents;
        }
        for (String part : header.split(",")) {
            String value = part.trim().toLowerCase(Locale.ROOT);
            if (value.isEmpty() || value.length() > INTENT_MAX_LENGTH || !INTENT_VALUE.matcher(value).matches()) {
                continue;
            }
            if (!intents.contains(value)) {
                intents.add(value);
            }
            if (intents.size() >= INTENT_MAX_VALUES) {
                break;
            }
        }
        return intents;
    }

    @Override
    public void processAccessLog(ReportedAction reportedAction, StatisticsAccessLogSupport sup) {
        // TODO Auto-generated method stub
    }

    @Override
    public StatisticReport[] getAllReports() {
        return (StatisticReport[]) this.reports.toArray(new StatisticReport[this.reports.size()]);
    }

    @Override
    public StatisticReport getReportById(String reportId) {
        for (StatisticReport rep : this.reports) {
            if (rep.getReportId().equals(reportId)) return rep;
        }
        return null;
    }

    @Override
    public int cleanData(Date dateFrom, Date dateTo) throws IOException {
        // delete by query
        String loggerPoint = KConfiguration.getInstance().getProperty(SOLR_POINT, "http://localhost:8983/solr/logs");
        String updateEndpoint = loggerPoint + (loggerPoint.endsWith("/") ? "" : "/") + "update";

        HttpPost httpPost = new HttpPost(updateEndpoint);

        String xml = String.format("<delete><query>date:[%s TO %s]</query></delete>", StatisticReport.SOLR_DATE_FORMAT.format(dateFrom), StatisticReport.SOLR_DATE_FORMAT.format(dateTo));
        StringEntity entity = new StringEntity(xml);
        httpPost.setEntity(entity);
        httpPost.setHeader("Accept", "application/xml");
        httpPost.setHeader("Content-type", "application/xml");
        httpPost.setEntity(entity);

        try (CloseableHttpClient client = HttpClients.createDefault()) {
            try (CloseableHttpResponse response = client.execute(httpPost)) {
                if (response.getStatusLine().getStatusCode() == SC_OK) {
                    // HttpEntity respEntity = response.getEntity();
                    //InputStream content = respEntity.getContent();
                    //String resp = IOUtils.toString(content, "UTF-8");
                    //resp is not used
                    return 0;
                } else {
                    throw new HttpResponseException(response.getStatusLine().getStatusCode(), response.getStatusLine().getReasonPhrase());
                }
            }
        }
    }

    @Override
    public void refresh() throws IOException {
    }

//    public void processAccessEvent(AccessEvent event) throws IOException {
//        String pid = event.getPid();
//        Document solrDoc = solrAccess.getSolrDataByPid(pid);
//        processAccessEvent(event, solrDoc);
//    }

    private LogRecord processAccessEvent(AccessEvent event, Document solrDoc, Map<String, LogFields> logFieldsCache)
            throws IOException {
        String pid = event.getPid();

        // Odvození cest z již načteného Solr dokumentu
        ObjectPidsPath[] paths = solrAccess.getPidPaths(solrDoc);
        ObjectModelsPath[] mpaths = solrAccess.getModelPaths(solrDoc);
        ObjectPidsPath[] ownPidPaths = solrAccess.getOwnPidPaths(solrDoc);

        // Založení záznamu
        LogRecord logRecord = LogRecord.buildRecord(pid);
        logRecord.setDate(event.getTimestamp());
        logRecord.setStreamName(event.getStreamName());
        logRecord.setExtraFields(event.getExtraFields());

        // Údaje zachycené v HTTP vlákně
        logRecord.setSessionToken(event.getSessionToken());
        logRecord.setRequestedUrl(event.getRequestedUrl());
        logRecord.setIpAddress(event.getRemoteAddress());
        logRecord.setUser(event.getUserLogin());
        logRecord.setReportedAction(event.getActionName());
        logRecord.setUserSessionAttributes(event.getUserSessionAttributes());

        // PID cesty
        Set<String> pidPaths = new LinkedHashSet<>();
        for (ObjectPidsPath path : paths) {
            pidPaths.add(String.join("/", path.getPathFromRootToLeaf()));
        }
        logRecord.setPidsPaths(pidPaths);
        // Vlastní modelová cesta – zachováváme původní použití první cesty.
        if (mpaths.length > 0) {
            logRecord.setOwnModelPath(String.join("/", mpaths[0].getPathFromRootToLeaf()));
        }
        // Vlastní PID cesta – zachováváme původní použití první cesty.
        if (ownPidPaths.length > 0) {
            logRecord.setOwnPidpath(String.join("/", ownPidPaths[0].getPathFromRootToLeaf()));
        }
        try {
            // Root informace
            logRecord.setRootTitle(SolrUtils.rootTitle(solrDoc));
            logRecord.setRootModel(SolrUtils.rootModel(solrDoc));
            logRecord.setRootPid(SolrUtils.rootPid(solrDoc));
            // Licence
            logRecord.setLicenses(new LinkedHashSet<>(SolrUtils.disectLicenses(solrDoc.getDocumentElement())));
            // Informace o vyhodnocení licence
            Map<String, String> evaluateInfoMap = event.getEvaluateInfoMap();
            if (!evaluateInfoMap.isEmpty()) {
                try {
                    JSONObject evaluateMap = new JSONObject(evaluateInfoMap);
                    logRecord.setEvaluatedMap(evaluateMap.toString());
                    String providedByLicense = null;
                    if (evaluateMap.has(Licenses.PROVIDED_BY_LICENSE)) {
                        providedByLicense = evaluateMap.getString(Licenses.PROVIDED_BY_LICENSE);
                    } else if (evaluateMap.has(Licenses.PROVIDED_BY_LABEL)) {
                        providedByLicense = evaluateMap.getString(Licenses.PROVIDED_BY_LABEL);
                    }
                    if (providedByLicense != null) {
                        logRecord.setProvidedByLicense(providedByLicense);
                    }
                } catch (Exception e) {
                    LOGGER.log(Level.SEVERE, e.getMessage(), e);
                }
            }
            // Verze databáze
            logRecord.setDbVersion(versionService.getVersion());
            // Issue #1046
            Object dateFromSolr = SElemUtils.selem("str", DATE_STR_FIELD, solrDoc);
            if (dateFromSolr != null) {
                logRecord.setDateStr(dateFromSolr.toString());
            } else {
                LOGGER.fine("No " + DATE_STR_FIELD);
            }
            Object dateRangeEnd = SElemUtils.selem("int", DATE_RANGE_END_YEAR_FIELD, solrDoc);
            if (dateRangeEnd != null) {
                logRecord.setDateRangeEnd(dateRangeEnd.toString());
            } else {
                LOGGER.fine("No " + DATE_RANGE_END_YEAR_FIELD);
            }
            Object dateRangeStart = SElemUtils.selem("int", DATE_RANGE_START_YEAR_FIELD, solrDoc);
            if (dateRangeStart != null) {
                logRecord.setDateRangeStart(dateRangeStart.toString());
            } else {
                LOGGER.fine("No " + DATE_RANGE_START_YEAR_FIELD);
            }

            // HTTP hlavičky zachycené v původním request vlákně
            Map<String, List<String>> headers = new HashMap<>();
            if (event.getReferer() != null) {
                headers.put("Referer", Arrays.asList(event.getReferer()));
            }
            if (event.getClient() != null) {
                headers.put("Kramerius-client", Arrays.asList(event.getClient()));
            }

            logRecord.setFieldsFromHttpRequestHeaders(headers);

            // Zpracování FOXML předků – cache je sdílená v rámci celé dávky
            for (int i = 0; i < paths.length; i++) {
                if (paths[i].contains(SpecialObjects.REPOSITORY.getPid())) {
                    paths[i] = paths[i].cutHead(0);
                }
                String[] pathFromLeafToRoot = paths[i].getPathFromLeafToRoot();
                for (String detailPid : pathFromLeafToRoot) {
                    LogFields logFields = logFieldsCache.get(detailPid);
                    if (logFields == null) {
                        Document foXml = akubraRepository.get(detailPid).asDom(true);
                        logFields = new LogFields(foXml);
                        logFieldsCache.put(detailPid, logFields);
                    }
                    LogRecordDetail logDetail = LogRecordDetail.buildDetail(detailPid, logFields.getRelsExtModel());
                    String dateFromDC = logFields.getDCDate();
                    if (dateFromDC != null) {
                        logRecord.addIssueDate(dateFromDC);
                    }
                    String languageFromDc = logFields.getDCLanguage();
                    if (languageFromDc != null) {
                        logRecord.addLang(languageFromDc);
                    }
                    String titleFromDc = logFields.getDCTitle();
                    if (titleFromDc != null) {
                        logRecord.addTitle(titleFromDc);
                        logDetail.setTitle(titleFromDc);
                    }
                    for (String creator : logFields.getDCCreators()) {
                        logRecord.addAuthor(creator);
                    }
                    for (String publisher : logFields.getDCPublishers()) {
                        logRecord.addPublisher(publisher);
                    }
                    if (logFields.getDC() != null) {
                        try {
                            Map<String, List<String>> identifiers = logFields.getModsIdentifiers();
                            for (String key : identifiers.keySet()) {
                                if (key.equals(ISBN_MODS_KEY)) {
                                    identifiers.get(ISBN_MODS_KEY).forEach(logRecord::addISBN);
                                }
                                if (key.equals(ISSN_MODS_KEY)) {
                                    identifiers.get(ISSN_MODS_KEY).forEach(logRecord::addISSN);
                                }
                                if (key.equals(CCNB_MODS_KEY)) {
                                    identifiers.get(CCNB_MODS_KEY).forEach(logRecord::addCCNB);
                                }
                            }
                        } catch (XPathExpressionException e) {
                            LOGGER.log(Level.SEVERE, e.getMessage(), e);
                        }
                    }
                    logRecord.addDetail(logDetail);
                }
            }
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
        }
        return logRecord;
    }

    public void processAccessEvents(List<AccessEvent> events) {
        if (events == null || events.isEmpty()) {
            return;
        }
        // Získání unikátních PID
        Set<String> pids = events.stream()
                .map(AccessEvent::getPid)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        // Hromadné načtení Solr dokumentů
        final Map<String, Document> documents;
        try {
            documents = solrAccess.getSolrDataByPids(new ArrayList<>(pids));
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Error loading Solr documents for statistics access batch.", e);
            return;
        }
        // Společná FOXML cache pro celou dávku
        Map<String, LogFields> logFieldsCache = new HashMap<>();
        // Připravené logovací záznamy
        List<LogRecord> logRecords = new ArrayList<>();
        for (AccessEvent event : events) {
            try {
                Document solrDoc = documents.get(event.getPid());
                if (solrDoc == null) {
                    LOGGER.warning("Solr document not found for PID: " + event.getPid());
                    continue;
                }
                LogRecord logRecord = processAccessEvent(event, solrDoc, logFieldsCache);
                if (logRecord != null) {
                    LOGGER.fine("Log record is " + logRecord.toString());
                    logRecords.add(logRecord);
                }
            } catch (Exception e) {
                LOGGER.log(Level.SEVERE, "Error processing statistics access event for PID: " + event.getPid(), e);
            }
        }
        // Pokud nemáme žádné záznamy, není co zapisovat
        if (logRecords.isEmpty()) {
            return;
        }
        try {
            // Zjištění cílového Solru – pouze jednou pro celou dávku
            String loggerPoint;
            String updateUrl;
            Configuration config = KConfiguration.getInstance().getConfiguration();
            if (config.containsKey(SOLR_POINT)) {
                loggerPoint = KConfiguration.getInstance().getProperty(SOLR_POINT, "http://localhost:8983/solr/logs");
            } else if (config.containsKey(SOLR_POINT_NEW)) {
                loggerPoint = KConfiguration.getInstance().getProperty(SOLR_POINT_NEW, "http://localhost:8983/solr/logs");
            } else {
                loggerPoint = KConfiguration.getInstance().getProperty(SOLR_POINT, "http://localhost:8983/solr/logs");
            }
            updateUrl = loggerPoint + (loggerPoint.endsWith("/") ? "" : "/") + "update";
            // Vytvoření jednoho XML dokumentu se všemi záznamy
            Document batch = LogRecord.toSolrBatch(logRecords, this.documentBuilderFactory);
            // Diagnostický výpis XML
            try {
                StringWriter writer = new StringWriter();
                XMLUtils.print(batch, writer);
                LOGGER.log(Level.FINE, "Update doc => {0}", writer.toString());
            } catch (TransformerException e) {
                LOGGER.log(Level.SEVERE, e.getMessage(), e);
            }
            // Jediný HTTP UPDATE požadavek pro celou dávku
            SolrUpdateUtils.sendToDest(this.client, batch, updateUrl);
        } catch (Exception e) {
            LOGGER.log(Level.SEVERE, "Error writing statistics access batch to Solr.", e);
        }
    }

}
