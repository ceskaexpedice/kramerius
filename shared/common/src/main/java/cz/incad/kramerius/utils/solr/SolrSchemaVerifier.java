package cz.incad.kramerius.utils.solr;

import com.sun.jersey.api.client.Client;
import com.sun.jersey.api.client.ClientResponse;
import com.sun.jersey.api.client.WebResource;
import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.ws.rs.core.MediaType;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/** Read-only comparison of packaged common-schema field declarations with a Solr core schema. */
public final class SolrSchemaVerifier {

    private static final Set<String> SUPPORTED_CORES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("logs", "search", "processing")));

    private SolrSchemaVerifier() {
    }

    /**
     * Checks declared static and dynamic field names and field types. It only uses the Solr Schema API GET
     * endpoints; it does not change the schema. The URL must address the core itself, e.g. http://host/solr/logs.
     */
    public static SchemaCheckResult verifyCore(Client client, String coreName, String coreUrl) throws IOException {
        if (!SUPPORTED_CORES.contains(coreName)) {
            throw new IllegalArgumentException("Unsupported common-schema core: " + coreName);
        }
        if (client == null || coreUrl == null || coreUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Solr client and core URL are required");
        }

        Map<String, String> expectedFields = readExpectedFields(coreName, "field");
        Map<String, String> expectedDynamicFields = readExpectedFields(coreName, "dynamicField");
        Map<String, String> actualFields = readSchemaFields(client, coreUrl, "fields", "fields");
        Map<String, String> actualDynamicFields = readSchemaFields(client, coreUrl, "dynamicfields", "dynamicFields");

        List<String> differences = new ArrayList<>();
        compareFields("field", expectedFields, actualFields, differences);
        compareFields("dynamicField", expectedDynamicFields, actualDynamicFields, differences);
        return new SchemaCheckResult(coreName, coreUrl, differences);
    }

    private static Map<String, String> readExpectedFields(String coreName, String tagName) throws IOException {
        String resourceName = "/common-schema/" + coreName + "/fields.xml";
        URL resource = SolrSchemaVerifier.class.getResource(resourceName);
        if (resource == null) {
            throw new IOException("Packaged schema resource not found: " + resourceName);
        }
        try (InputStream input = resource.openStream()) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            NodeList nodes = factory.newDocumentBuilder().parse(input).getElementsByTagName(tagName);
            Map<String, String> fields = new LinkedHashMap<>();
            for (int i = 0; i < nodes.getLength(); i++) {
                Node node = nodes.item(i);
                if (node instanceof Element) {
                    Element element = (Element) node;
                    fields.put(element.getAttribute("name"), element.getAttribute("type"));
                }
            }
            return fields;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Could not parse " + resourceName, e);
        }
    }

    private static Map<String, String> readSchemaFields(Client client, String coreUrl, String endpoint,
                                                        String responseKey) throws IOException {
        String normalizedUrl = coreUrl.endsWith("/")
                ? coreUrl.substring(0, coreUrl.length() - 1)
                : coreUrl;
        WebResource resource = client.resource(normalizedUrl + "/schema/" + endpoint + "?wt=json");
        ClientResponse response = resource.accept(MediaType.APPLICATION_JSON).get(ClientResponse.class);
        try {
            String body = response.getEntity(String.class);
            if (response.getStatus() != ClientResponse.Status.OK.getStatusCode()) {
                throw new IOException("Solr Schema API returned HTTP " + response.getStatus() + " for "
                        + normalizedUrl + "/schema/" + endpoint + ": " + body);
            }
            JSONObject json = new JSONObject(body);
            JSONArray entries = json.optJSONArray(responseKey);
            if (entries == null) {
                throw new IOException("Solr Schema API response has no '" + responseKey + "' array for " + normalizedUrl);
            }
            Map<String, String> fields = new LinkedHashMap<>();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                fields.put(entry.getString("name"), entry.optString("type", ""));
            }
            return fields;
        } catch (RuntimeException e) {
            throw new IOException("Could not read Solr Schema API response from " + normalizedUrl, e);
        } finally {
            response.close();
        }
    }

    private static void compareFields(String kind, Map<String, String> expected, Map<String, String> actual,
                                      List<String> differences) {
        for (Map.Entry<String, String> declaration : expected.entrySet()) {
            String actualType = actual.get(declaration.getKey());
            if (actualType == null) {
                differences.add("Missing " + kind + " '" + declaration.getKey() + "'");
            } else if (!declaration.getValue().equals(actualType)) {
                differences.add("Wrong type for " + kind + " '" + declaration.getKey() + "': expected '"
                        + declaration.getValue() + "', found '" + actualType + "'");
            }
        }
    }

    public static final class SchemaCheckResult {
        private final String coreName;
        private final String coreUrl;
        private final List<String> differences;

        private SchemaCheckResult(String coreName, String coreUrl, List<String> differences) {
            this.coreName = coreName;
            this.coreUrl = coreUrl;
            this.differences = Collections.unmodifiableList(new ArrayList<>(differences));
        }

        public String getCoreName() {
            return coreName;
        }

        public String getCoreUrl() {
            return coreUrl;
        }

        public List<String> getDifferences() {
            return differences;
        }

        public boolean isValid() {
            return differences.isEmpty();
        }
    }
}
