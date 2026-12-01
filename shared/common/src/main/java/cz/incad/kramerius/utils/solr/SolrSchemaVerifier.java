package cz.incad.kramerius.utils.solr;

import com.sun.jersey.api.client.Client;
import com.sun.jersey.api.client.ClientResponse;
import com.sun.jersey.api.client.WebResource;
import cz.incad.kramerius.utils.XMLUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.ws.rs.core.MediaType;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Read-only check that packaged common-schema field names exist in a Solr core. */
public final class SolrSchemaVerifier {

    private static final Set<String> SUPPORTED_CORES = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("logs", "search", "processing")));

    private SolrSchemaVerifier() {
    }

    /**
     * Checks declared static and dynamic field names. It only uses the Solr Schema API GET
     * endpoints; it does not change the schema. The URL must address the core itself, e.g. http://host/solr/logs.
     */
    public static SchemaCheckResult verifyCore(Client client, String coreName, String coreUrl) throws IOException {
        if (!SUPPORTED_CORES.contains(coreName)) {
            throw new IllegalArgumentException("Unsupported common-schema core: " + coreName);
        }
        if (client == null || coreUrl == null || coreUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Solr client and core URL are required");
        }

        Set<String> expectedFields = readExpectedFieldNames(coreName, "field");
        Set<String> expectedDynamicFields = readExpectedFieldNames(coreName, "dynamicField");
        Set<String> actualFields = readSchemaFieldNames(client, coreUrl, "fields", "fields");
        Set<String> actualDynamicFields = readSchemaFieldNames(client, coreUrl, "dynamicfields", "dynamicFields");

        List<String> differences = new ArrayList<>();
        compareFieldNames("field", expectedFields, actualFields, differences);
        compareFieldNames("dynamicField", expectedDynamicFields, actualDynamicFields, differences);
        return new SchemaCheckResult(coreName, coreUrl, differences);
    }

    private static Set<String> readExpectedFieldNames(String coreName, String tagName) throws IOException {
        String resourceName = "/common-schema/" + coreName + "/fields.xml";
        URL resource = SolrSchemaVerifier.class.getResource(resourceName);
        if (resource == null) {
            throw new IOException("Packaged schema resource not found: " + resourceName);
        }
        try (InputStream input = resource.openStream()) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document document = factory.newDocumentBuilder().parse(input);
            List<Element> elements = XMLUtils.getElements(document.getDocumentElement(),
                    element -> tagName.equals(element.getTagName()));
            Set<String> fields = new HashSet<>();
            for (Element element : elements) {
                fields.add(element.getAttribute("name"));
            }
            return fields;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("Could not parse " + resourceName, e);
        }
    }

    private static Set<String> readSchemaFieldNames(Client client, String coreUrl, String endpoint,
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
            Set<String> fields = new HashSet<>();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject entry = entries.getJSONObject(i);
                fields.add(entry.getString("name"));
            }
            return fields;
        } catch (RuntimeException e) {
            throw new IOException("Could not read Solr Schema API response from " + normalizedUrl, e);
        } finally {
            response.close();
        }
    }

    private static void compareFieldNames(String kind, Set<String> expected, Set<String> actual,
                                          List<String> differences) {
        for (String name : expected) {
            if (!actual.contains(name)) {
                differences.add("Missing " + kind + " '" + name + "'");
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
