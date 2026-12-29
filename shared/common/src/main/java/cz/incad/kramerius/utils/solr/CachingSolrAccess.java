package cz.incad.kramerius.utils.solr;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import cz.incad.kramerius.AbstractObjectPath;
import cz.incad.kramerius.ObjectModelsPath;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.inovatika.monitoring.ApiCallEvent;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

public class CachingSolrAccess implements SolrAccess {

    private final SolrAccess delegate;

    private final Map<String, Document> documents = new HashMap<>();
    private final Map<String, ObjectPidsPath[]> pidPaths = new HashMap<>();

    public CachingSolrAccess(SolrAccess delegate) {
        this.delegate = delegate;
    }

    @Override
    public Document getSolrDataByPid(String pid) throws IOException {
        if (!documents.containsKey(pid)) {
            documents.put(pid, delegate.getSolrDataByPid(pid));
        }
        return documents.get(pid);
    }

    @Override
    public ObjectPidsPath[] getPidPaths(String pid) throws IOException {
        if (!pidPaths.containsKey(pid)) {
            pidPaths.put(pid, delegate.getPidPaths(pid));
        }
        return pidPaths.get(pid);
    }

    @Override
    public JSONObject getJSONSolrDataByPid(String pid) throws IOException {
        return delegate.getJSONSolrDataByPid(pid);
    }

    @Override
    public List<String> getExistingPids(List<String> pids) throws IOException {
        return delegate.getExistingPids(pids);
    }

    @Override
    public boolean documentExist(String pid) throws IOException {
        return delegate.documentExist(pid);
    }

    @Override
    public Document getSolrDataByPid(String pid, String fl) throws IOException {
        return delegate.getSolrDataByPid(pid, fl);
    }

    @Override
    public Document getSolrDataByHandle(String handle) throws IOException {
        return delegate.getSolrDataByHandle(handle);
    }

    @Override
    public Document getSolrDataByParentPid(String parentPid, String offset) throws IOException {
        return delegate.getSolrDataByParentPid(parentPid, offset);
    }

    @Override
    public ObjectPidsPath[] getPidPaths(Document solrDataDoc) throws IOException {
        return delegate.getPidPaths(solrDataDoc);
    }

    @Override
    public ObjectPidsPath[] getOwnPidPaths(Document solrDataDoc) throws IOException {
        return delegate.getOwnPidPaths(solrDataDoc);
    }

    @Override
    public ObjectPidsPath[] getPidPaths(String datastreamName, Document solrDocParentElement) throws IOException {
        return delegate.getPidPaths(datastreamName, solrDocParentElement);
    }

    @Override
    public ObjectPidsPath[] getPidPaths(String datastreamName, Element solrDocParentElement) throws IOException {
        return delegate.getPidPaths(datastreamName, solrDocParentElement);
    }

    @Override
    public ObjectModelsPath[] getModelPaths(String pid) throws IOException {
        return delegate.getModelPaths(pid);
    }

    @Override
    public ObjectModelsPath[] getModelPaths(Document solrDataDoc) throws IOException {
        return delegate.getModelPaths(solrDataDoc);
    }

    @Override
    public Map<String, AbstractObjectPath[]> getModelAndPidPaths(String pid) throws IOException {
        return delegate.getModelAndPidPaths(pid);
    }

    @Override
    public Document requestWithSelectReturningXml(String query, ApiCallEvent event) throws IOException {
        return delegate.requestWithSelectReturningXml(query, event);
    }

    @Override
    public JSONObject requestWithSelectReturningJson(String query, ApiCallEvent event) throws IOException {
        return delegate.requestWithSelectReturningJson(query, event);
    }

    @Override
    @Deprecated
    public InputStream requestWithSelectReturningInputStream(
            String query, String type, ApiCallEvent event) throws IOException {
        return delegate.requestWithSelectReturningInputStream(query, type, event);
    }

    @Override
    public String requestWithSelectReturningString(
            String query, String type, ApiCallEvent event) throws IOException {
        return delegate.requestWithSelectReturningString(query, type, event);
    }

    @Override
    public InputStream requestWithTerms(String query, String type) throws IOException {
        return delegate.requestWithTerms(query, type);
    }

    @Override
    public Map<String, Document> getSolrDataByPids(List<String> pids) throws IOException {
        return delegate.getSolrDataByPids(pids);
    }
}
