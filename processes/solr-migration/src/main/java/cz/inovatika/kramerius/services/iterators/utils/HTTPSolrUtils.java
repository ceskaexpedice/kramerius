package cz.inovatika.kramerius.services.iterators.utils;

//import com.sun.jersey.api.client.*;

//import cz.incad.kramerius.rest.api.k5.client.utils.SOLRUtils;
import cz.inovatika.kramerius.services.config.ResponseHandlingConfig;
import cz.inovatika.kramerius.services.iterators.ApacheHTTPRequestEnricher;
import cz.inovatika.kramerius.services.iterators.IterationItem;
import cz.incad.kramerius.utils.IOUtils;
import cz.incad.kramerius.utils.XMLUtils;
import cz.inovatika.kramerius.services.utils.ResultsUtils;
import jakarta.ws.rs.core.MediaType;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.HttpHeaders;
import org.apache.hc.core5.http.HttpStatus;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.StringEntity;
//import org.jetbrains.annotations.NotNull;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.TransformerException;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Stack;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;


public class HTTPSolrUtils {

    public static final Logger LOGGER = Logger.getLogger(HTTPSolrUtils.class.getName());

    private HTTPSolrUtils() {}

    // TODO: Replace by SolrUpdateUtils.sendToDest
//    public static String sendToDest(String destSolr, Client jerseyClient, Document batchDoc) {
//        try {
//            StringWriter writer = new StringWriter();
//            XMLUtils.print(batchDoc, writer);
//            return sendBatchToDestJersey(destSolr, jerseyClient, batchDoc, writer);
//        } catch (UniformInterfaceException | ClientHandlerException  | TransformerException | IOException e) {
//            LOGGER.log(Level.SEVERE, e.getMessage(), e);
//            throw new RuntimeException(e);
//        }
//    }

    // TODO: Replace by SolrUpdateUtils.sendToDest
    public static String sendToDest(String destSolr, CloseableHttpClient apacheClient, Document batchDoc) {
        try {
            StringWriter writer = new StringWriter();
            XMLUtils.print(batchDoc, writer);
            return sendBatchToDestApache(destSolr, apacheClient, batchDoc, writer);
        } catch ( TransformerException | IOException e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            throw new RuntimeException(e);
        }
    }



    private static String sendBatchToDestApache(String destSolr, CloseableHttpClient apacheClient, Document batchDoc, StringWriter writer) throws TransformerException, IOException {
        HttpPost httpPost = new HttpPost(destSolr);

        httpPost.setHeader(HttpHeaders.ACCEPT, MediaType.TEXT_XML);
        httpPost.setHeader(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_XML);
        httpPost.setEntity(new StringEntity(writer.toString(), StandardCharsets.UTF_8));
        try (CloseableHttpResponse response = apacheClient.execute(httpPost)) {
            int statusCode = response.getCode();
            HttpEntity entity = response.getEntity();

            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (entity != null) {
                try (InputStream entityInputStream = entity.getContent()) {
                    IOUtils.copyStreams(entityInputStream, bos);
                }
            }

            if (statusCode != HttpStatus.SC_OK) {
                String responseBody = bos.toString(StandardCharsets.UTF_8);
                LOGGER.warning("Problematic batch, status code " + statusCode + ", Solr response: " + responseBody
                        + "\nProblematic batch XML:\n" + writer);
                return responseBody;
            } else {
                return bos.toString(StandardCharsets.UTF_8);
            }

        } catch (IOException e) {
            throw new RuntimeException("Error during HTTP POST to Solr", e);
        }
    }

//    private static String sendBatchToDestJersey(String destSolr, Client client, Document batchDoc, StringWriter writer) throws TransformerException, IOException {
//        WebResource r = client.resource(destSolr);
//        ClientResponse resp = r.accept(MediaType.TEXT_XML).type(MediaType.TEXT_XML).entity(writer.toString(), MediaType.TEXT_XML).post(ClientResponse.class);
//        if (resp.getStatus() != ClientResponse.Status.OK.getStatusCode()) {
//
//            StringWriter stringWriter = new StringWriter();
//            XMLUtils.print(batchDoc,stringWriter);
//            LOGGER.warning("Problematic batch: ");
//            LOGGER.warning(stringWriter.toString());
//
//            ByteArrayOutputStream bos = new ByteArrayOutputStream();
//            InputStream entityInputStream = resp.getEntityInputStream();
//            IOUtils.copyStreams(entityInputStream, bos);
//            return new String(bos.toByteArray(), "UTF-8");
//        } else {
//            ByteArrayOutputStream bos = new ByteArrayOutputStream();
//            InputStream entityInputStream = resp.getEntityInputStream();
//            IOUtils.copyStreams(entityInputStream, bos);
//            return new String(bos.toByteArray(), "UTF-8");
//        }
//    }

//    public static void printToConsole(Document batchDoc)  {
//        try {
//            StringWriter writer = new StringWriter();
//            XMLUtils.print(batchDoc, writer);
//            System.out.println(writer.toString());
//        } catch (UniformInterfaceException | ClientHandlerException | TransformerException e) {
//            LOGGER.log(Level.SEVERE, e.getMessage(), e);
//            throw new RuntimeException(e);
//        }
//    }



    public static void commitApache(CloseableHttpClient closeableHttpClient, String destServer)  {
        String destSolr = destServer + "?commit=true";
        HttpPost post = new HttpPost(destSolr);
        post.setHeader(HttpHeaders.ACCEPT, MediaType.TEXT_XML);
        post.setHeader(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_XML);
        post.setEntity(new StringEntity("<commit/>", StandardCharsets.UTF_8));
        try (CloseableHttpResponse response = closeableHttpClient.execute(post)) {
            int statusCode = response.getCode();
            if (statusCode < HttpStatus.SC_OK || statusCode >= HttpStatus.SC_MULTIPLE_CHOICES) {
                throw new IOException("Solr commit failed with HTTP " + statusCode + " for " + destSolr);
            }
            LOGGER.info("Solr commit completed for " + destServer);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }


//    public static void commitJersey(Client client, String destServer)  {
//        try {
//            String destSolr = destServer + "?commit=true";
//            WebResource r = client.resource(destSolr);
//            Document document = XMLUtils.crateDocument("add");
//            StringWriter strWriter = new StringWriter();
//            XMLUtils.print(document, strWriter);
//            String t = r.accept(MediaType.TEXT_XML).type(MediaType.TEXT_XML).entity(strWriter.toString(), MediaType.TEXT_XML).post(String.class);
//        } catch (UniformInterfaceException | ClientHandlerException | ParserConfigurationException | TransformerException e) {
//            throw new RuntimeException(e);
//        }
//    }

    


    public static List<IterationItem> prepareIterationItems(Element elm, String source, String identKey) {

        Element result = XMLUtils.findElement(elm, new XMLUtils.ElementsFilter() {
            @Override
            public boolean acceptElement(Element element) {
                String nodeName = element.getNodeName();
                return nodeName.equals("result");
            }
        });
        if (result != null) {
            List<Element> elements = XMLUtils.getElements(result, new XMLUtils.ElementsFilter() {
                @Override
                public boolean acceptElement(Element element) {
                    String nodeName = element.getNodeName();
                    return nodeName.equals("doc");
                }
            });

            return elements.stream().map(ResultsUtils::doc).map(doc-> {
                Object ident = doc.get(identKey);
                if (ident != null) {
                    return new IterationItem(ident.toString(), source, doc);
                } else return null;
            }).collect(Collectors.toList());


        } else return new ArrayList<>();
    }


    public static Element executeQueryApache(CloseableHttpClient apacheClient, ApacheHTTPRequestEnricher enricher, String url, String query) {
        LOGGER.fine(String.format("Executing url,query: %s, %s " ,url, query));
        try {
            String t = executeSolrRequestApache(apacheClient, url, query, enricher);
            try {
                return getElement(t);
            } catch (SAXException e) {
                String requestUrl = url +(url.endsWith("/") ? "" : "/")+ query;
                LOGGER.log(Level.SEVERE, String.format(
                        "Could not parse Solr response as XML. URL: %s; response start (max 500 chars): %s",
                        requestUrl, responseStart(t)), e);
                throw e;
            }
        } catch (ParserConfigurationException | SAXException | IOException e) {
            if (!(e instanceof SAXException)) {
                LOGGER.log(Level.SEVERE, e.getMessage(), e);
            }
            throw new RuntimeException(e);
        }
    }

    /** Executes a Solr query using POST so large queries do not exceed URL limits. */
    public static Element executeQueryApachePost(CloseableHttpClient apacheClient, ApacheHTTPRequestEnricher enricher, String url, String formQuery) {
        LOGGER.fine(String.format("Executing POST url,query: %s, %s", url, formQuery));
        try {
            String response = executeSolrPostApache(apacheClient, url, formQuery, enricher);
            try {
                return getElement(response);
            } catch (SAXException e) {
                LOGGER.log(Level.SEVERE, String.format(
                        "Could not parse Solr POST response as XML. URL: %s; response start (max 500 chars): %s",
                        url, responseStart(response)), e);
                throw e;
            }
        } catch (ParserConfigurationException | SAXException | IOException e) {
            if (!(e instanceof SAXException)) {
                LOGGER.log(Level.SEVERE, e.getMessage(), e);
            }
            throw new RuntimeException(e);
        }
    }

    private static String responseStart(String response) {
        if (response == null) {
            return "<null>";
        }
        String start = response.substring(0, Math.min(response.length(), 500));
        return start.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
    }

//    public static Element executeQueryJersey(Client jerseyClient, String url, String query, ResponseHandlingConfig responseHandlingConfig) {
//        try {
//            String t = executeSolrRequestJersey(jerseyClient, url, query, responseHandlingConfig);
//            return getElement(t);
//        } catch (ParserConfigurationException | SAXException | IOException e) {
//            throw new RuntimeException(e);
//        }
//    }
//
//    public static Element executeQueryJersey(Client jerseyClient, String url, String query) {
//        try {
//            String t = executeSolrRequestJersey(jerseyClient, url, query);
//            return getElement(t);
//        } catch (ParserConfigurationException | SAXException | IOException e) {
//            throw new RuntimeException(e);
//        }
//    }

    private static Element getElement(String t) throws ParserConfigurationException, SAXException, IOException {
        Document parseDocument = XMLUtils.parseDocument(new StringReader(t));
        Stack<Element> stack = new Stack<>();
        stack.push(parseDocument.getDocumentElement());

        while(!stack.isEmpty()) {
            Element pop = stack.pop();
            if (pop.getNodeName().equals("str")) {
                String textContent = pop.getTextContent();
                if (textContent !=null && textContent.startsWith("uuid:") && textContent.contains("@") && !textContent.contains("/")) {
                    String[] split = textContent.split("@");
                    String formatted = String.format("%s/@%s", split[0], split[1]);
                    pop.setTextContent(formatted);
                }
            }
            XMLUtils.getElements(pop).stream().forEach(stack::push);
        }
        return parseDocument.getDocumentElement();
    }

    private static String executeSolrRequestApache(CloseableHttpClient client, String url, String query, ApacheHTTPRequestEnricher enricher) {
        String u = url +(url.endsWith("/") ? "" : "/")+ query;
        HttpGet get = new HttpGet(u);
        if (enricher != null) {
            enricher.enrich(get);
        }
        try(CloseableHttpResponse response = client.execute(get)) {
            InputStream is = response.getEntity().getContent();
            String content = org.apache.commons.io.IOUtils.toString(is, "UTF-8");
            ensureSuccessfulResponse(response.getCode(), content, u);
            return content;
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, ex.getMessage(), ex);
            throw new RuntimeException(ex);
        }
    }

    private static String executeSolrPostApache(CloseableHttpClient client, String url, String formQuery, ApacheHTTPRequestEnricher enricher) throws IOException {
        String u = url;
        HttpPost post = new HttpPost(u);
        post.setHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_XML);
        post.setEntity(new StringEntity(formQuery, ContentType.APPLICATION_FORM_URLENCODED.withCharset(StandardCharsets.UTF_8)));
        if (enricher != null) {
            enricher.enrich(post);
        }
        try (CloseableHttpResponse response = client.execute(post)) {
            HttpEntity entity = response.getEntity();
            String content = entity == null ? "" : org.apache.commons.io.IOUtils.toString(entity.getContent(), StandardCharsets.UTF_8);
            ensureSuccessfulResponse(response.getCode(), content, u);
            return content;
        }
    }

    private static void ensureSuccessfulResponse(int statusCode, String body, String url) throws IOException {
        if (statusCode < HttpStatus.SC_OK || statusCode >= HttpStatus.SC_MULTIPLE_CHOICES) {
            throw new IOException("Solr request failed with HTTP " + statusCode + " for " + url
                    + "; response start (max 500 chars): " + responseStart(body));
        }
    }

//    private static String executeSolrRequestJersey(Client client, String url, String query) {
//        return executeSolrRequestJersey(client, url, query, null);
//    }
//
//    private static String executeSolrRequestJersey(Client client, String url, String query, ResponseHandlingConfig config) {
//        int maxRetries = (config != null) ? config.getMaxRetries() : 0;
//        int delayMs = (config != null) ? config.getDelayMs() : 0;
//        int[] retryStatusCodes = (config != null) ? config.getRetryStatusCodes() : new int[0];
//        String u = url + (url.endsWith("/") ? "" : "/")+ query;
//        WebResource r = client.resource(u);
//
//        for (int attempt = 0; attempt <= maxRetries; attempt++) {
//            ClientResponse clientResponse = null;
//            try {
//                if (attempt > 0 && delayMs > 0) {
//                    LOGGER.info(String.format("[" + Thread.currentThread().getName() + "] sleeping %d before attempt %d", delayMs, attempt + 1));
//                    Thread.sleep(delayMs);
//                }
//
//                LOGGER.fine(String.format("[" + Thread.currentThread().getName() + "] Attempt %d/%d to URL: %s",
//                        attempt + 1, maxRetries + 1, u));
//                clientResponse = r.accept(MediaType.APPLICATION_XML).get(ClientResponse.class);
//                final int currentStatusCode = clientResponse.getStatus();
//
//                if (currentStatusCode == 200) {
//                    LOGGER.info(String.format("[" + Thread.currentThread().getName() + "] Request successful (Status: 200)."));
//                    return clientResponse.getEntity(String.class);
//                }
//
//                boolean shouldRetry = false;
//                if (config != null) {
//                    shouldRetry = Arrays.stream(retryStatusCodes)
//                            .anyMatch(code -> code == currentStatusCode);
//                }
//
//                if (shouldRetry && attempt < maxRetries) {
//                    LOGGER.warning(String.format("[" + Thread.currentThread().getName() + "] Status %d received. Preparing for retry...", currentStatusCode));
//                    continue;
//                }
//
//                throw new RuntimeException("Request failed after " + (attempt + 1) +
//                        " attempts with status code: " + currentStatusCode);
//
//            } catch (InterruptedException e) {
//                Thread.currentThread().interrupt();
//                throw new RuntimeException("Retry sleep interrupted", e);
//            } finally {
//                if (clientResponse != null) {
//                    clientResponse.close();
//                }
//            }
//        }
//        throw new RuntimeException("Internal error: Retry loop finished unexpectedly.");
//    }
}
