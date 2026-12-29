package cz.incad.kramerius.rest.apiNew.client.v70.cdk;

import com.google.inject.Inject;
import cz.incad.kramerius.processes.notifications.GenerationNotification;
import cz.incad.kramerius.processes.notifications.GenerationNotificationDispatcher;
import cz.incad.kramerius.processes.notifications.GenerationMetadata;
import cz.incad.kramerius.rest.apiNew.client.v70.ClientApiResource;
import cz.incad.kramerius.rest.apiNew.client.v70.UserRequestStatusPageHtml;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.Instances;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.OneInstance;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.item.ProxyItemHandler;
import cz.incad.kramerius.rest.apiNew.exceptions.BadRequestException;
import cz.incad.kramerius.rest.apiNew.exceptions.ForbiddenException;
import cz.incad.kramerius.rest.apiNew.exceptions.InternalErrorException;
import cz.incad.kramerius.security.User;
import cz.incad.kramerius.service.impl.MailerImpl;
import cz.incad.kramerius.utils.IPAddressUtils;
import cz.incad.kramerius.utils.StringUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;
import cz.inovatika.dochub.DocumentType;
import cz.inovatika.dochub.UserContentSpace;
import cz.incad.kramerius.utils.pid.LexerException;
import org.apache.commons.io.IOUtils;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.mail.Message;
import javax.mail.Session;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;
import javax.inject.Provider;
import javax.servlet.http.HttpServletRequest;
import javax.ws.rs.*;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.StreamingOutput;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

@Path("/client/v7.0/userrequests")
public class UsersRequestsResource extends ClientApiResource {

    public static final String DELIMITER = ":";
    public static final String X_API_KEY = "X-API-KEY";


    public static Logger LOGGER = Logger.getLogger(UsersRequestsResource.class.getName());

    @javax.inject.Inject
    @javax.inject.Named("forward-client")
    private CloseableHttpClient apacheClient;

    @javax.inject.Inject
    protected Provider<User> userProvider;

    @Inject
    Instances instances;

    @Inject
    UserContentSpace userContentSpace;

    @Inject
    com.google.inject.Provider<HttpServletRequest> requestProvider;

    @POST
    @Path("notifications")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public Response notifications(@HeaderParam(X_API_KEY) String apiKey, String notificationBody) {
        JSONObject payload = parseNotification(notificationBody);
        String source = payload.optString("source", null);
        if (!isAllowedNotificationSource(source, apiKey)) {
            LOGGER.log(Level.WARNING, String.format(
                    "CDK notification denied: source=%s, xApiKeyPresent=%s",
                    source,
                    apiKey != null
            ));
            throw new ForbiddenException("Access denied: Valid source API key required.");
        }

        String downloadToken = payload.optString("downloadToken", null);
        String downloadCDKToken = payload.optString("downloadCDKToken", null);
        //String downloadUrl = payload.optString("downloadUrl", null);
        String documentType = payload.optString("documentType", null);
        String processId = payload.optString("processId", null);
        String apiBase = KConfiguration.getInstance().getConfiguration().getString("api.client.point", "");
        while (apiBase.endsWith("/")) apiBase = apiBase.substring(0, apiBase.length() - 1);
        String statusUrl = StringUtils.isAnyString(processId) && StringUtils.isAnyString(apiBase)
                ? apiBase + "/userrequests/status/" + statusToken(source, processId) : "";

        LOGGER.fine("Payload "+payload.toString()+"\n\n");

        String api = KConfiguration.getInstance().getConfiguration().getString("api.client.point");
        String link = String.format("%s/%s/%s/%s", api, "userrequests/userspace", downloadCDKToken != null ? downloadCDKToken : source+":"+downloadToken, documentType);

        GenerationNotificationDispatcher.notify(
                new GenerationNotification.Builder()
                        .pid(payload.optString("pid", null))
                        .user(payload.optString("user", null))
                        .email(payload.optString("email", null))
                        .documentType(documentType)
                        .downloadCDKToken(downloadCDKToken)
                        .filename(payload.optString("filename", null))
                        .downloadToken(downloadToken)
                        .downloadUrl(StringUtils.isAnyString(statusUrl) ? statusUrl : link)
                        .title(payload.optString("title", payload.optString("filename", null)))
                        .author(payload.optString("author", null))
                        .publisher(payload.optString("publisher", null))
                        .publicationPlace(payload.optString("publicationPlace", null))
                        .year(payload.optString("year", null))
                        .clientUrl(payload.optString("clientUrl", null))
                        .source(source)
                        .processId(processId)
                        .statusUrl(statusUrl)
                        .build(),
                GenerationNotificationDispatcher.MODE_LOCAL,
                null,
                new GenerationNotificationDispatcher.LocalMailConfiguration(
                        "generate.notification.email.sender",
                        "generate.notification.email.subject",
                        "generate.notification.email.body",
                        null,
                        null,
                        "Soubor pripraven ke stazeni",
                        "Dobry den,\nsoubor $filename$ je pripraven ke stazeni.\nOdkaz ke stazeni: $link$"
                ),
                this::sendEmailNotification
        );

        return Response.ok(new JSONObject().put("status", "accepted").toString()).type(MediaType.APPLICATION_JSON).build();
    }

    @GET
    @Path("requests/{processId}")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    public Response requests(@PathParam("processId") String processId) {
        String[] parts = processId.split(DELIMITER, 2);
        if (parts.length != 2) throw new NotFoundException("Invalid process token");
        String source = parts[0];
        String processIdWithoutSource = parts[1];
        try {
            ProxyItemHandler redirectHandler = findRedirectHandler(source);
            if (redirectHandler != null) {
                return redirectHandler.requestsStatus(processIdWithoutSource);
            } else {
                return Response.ok().build();
            }
        } catch (WebApplicationException e) {
            throw e;
        } catch (Throwable e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            throw new InternalErrorException(e.getMessage());
        }
    }

    @GET
    @Path("status/{token}")
    @Produces(MediaType.TEXT_HTML + ";charset=utf-8")
    public Response processStatusPage(@PathParam("token") String token,
                                      @HeaderParam("Accept-Language") Locale locale) {
        if (!isValidProcessToken(token)) throw new NotFoundException();
        String html = UserRequestStatusPageHtml.render(locale);
        return noCache(Response.ok(html, MediaType.TEXT_HTML_TYPE)).build();
    }

    @GET
    @Path("status/{token}/data")
    @Produces(MediaType.APPLICATION_JSON)
    public Response processStatusData(@PathParam("token") String token,
                                      @HeaderParam("Accept-Language") Locale locale,
                                      @QueryParam("includeMetadata") boolean includeMetadata) {
        if (!isValidProcessToken(token)) throw new NotFoundException();
        Response remote = requests(token);
        if (remote.getStatus() != Response.Status.OK.getStatusCode()) {
            throw new NotFoundException();
        }
        JSONObject process;
        try {
            process = new JSONObject(readResponseEntity(remote));
        } catch (Exception e) {
            throw new InternalErrorException("Unable to read process status");
        }
        String status = process.optString("status", "UNKNOWN").toUpperCase(java.util.Locale.ROOT);
        String label;
        String labelKey;
        boolean terminal;
        switch (status) {
            case "PLANNED": case "QUEUED": case "PENDING":
                labelKey = "status.waiting"; terminal = false; break;
            case "RUNNING": case "STARTED":
                labelKey = "status.running"; terminal = false; break;
            case "SUCCESS": case "SUCCESSED": case "SUCCEEDED": case "FINISHED": case "COMPLETED":
                labelKey = "status.checking"; terminal = false; break;
            case "FAILED": case "ERROR":
                labelKey = "status.failed"; terminal = true; break;
            case "CANCELLED": case "CANCELED":
                labelKey = "status.cancelled"; terminal = true; break;
            default:
                labelKey = "status.unknown"; terminal = false;
        }
        label = UserRequestStatusPageHtml.message(locale, labelKey) + ("status.unknown".equals(labelKey) ? " " + status : "");
        JSONObject result = new JSONObject().put("status", status).put("label", label).put("labelKey", labelKey).put("terminal", terminal);
        JSONObject payload = process.optJSONObject("payload");
        if (includeMetadata) {
            String source = token.substring(0, token.indexOf(DELIMITER));
            addSourceLibraryInfo(result, source);
            if (payload != null) {
                String pid = payload.optString("pid", null);
                if (pid != null) {
                    org.apache.commons.configuration.Configuration configuration = KConfiguration.getInstance().getConfiguration();
                    String client = configuration.getString("client", "");
                    String workUrl = UserRequestStatusPageHtml.workUrl(client, pid);
                    if (workUrl == null) {
                        String sourceClient = configuration.getString("cdk.collections.sources." + source + ".client", "");
                        workUrl = UserRequestStatusPageHtml.workUrl(sourceClient, pid);
                    }
                    if (workUrl != null) result.put("workUrl", workUrl);
                    try {
                        JSONObject metadata = GenerationMetadata.fromSolrResponse(solrAccess.getJSONSolrDataByPid(pid), pid);
                        if (GenerationMetadata.hasDisplayableValues(metadata, pid)) result.put("metadata", metadata);
                    } catch (IOException e) {
                        LOGGER.log(Level.FINE, "Unable to load bibliographic metadata for export status page, pid=" + pid, e);
                    }
                }
            }
        }
        if (isSuccessfulStatus(status) && payload != null) {
            String source = token.substring(0, token.indexOf(DELIMITER));
            String pid = payload.optString("pid", null);
            String documentType = documentType(process.optString("profileId", ""));
            String user = payload.optString("user", null);
            if (pid != null && user != null && documentType != null) {
                try {
                    String downloadToken = userContentSpace.getToken(pid, user);
                    ProxyItemHandler sourceHandler = findRedirectHandler(source);
                    if (sourceHandler != null) {
                        Response file = sourceHandler.requestsUserSpaceHead(downloadToken, documentType);
                        if (file.getStatus() == Response.Status.OK.getStatusCode()) {
                            result.put("available", true);
                            String apiBase = apiClientPath();
                            if (apiBase != null) {
                                result.put("downloadUrl", apiBase + "/userrequests/userspace/" + source + DELIMITER + downloadToken + "/" + documentType);
                                result.put("label", UserRequestStatusPageHtml.message(locale, "status.ready"));
                                result.put("labelKey", "status.ready");
                                result.put("terminal", true);
                            }
                        } else if (file.getStatus() == Response.Status.NOT_FOUND.getStatusCode()) {
                            result.put("available", false);
                            result.put("label", UserRequestStatusPageHtml.message(locale, "status.fileMissing"));
                            result.put("labelKey", "status.fileMissing");
                            result.put("terminal", true);
                        }
                    }
                } catch (Exception e) {
                    LOGGER.log(Level.WARNING, "Unable to check exported file availability for process " + token, e);
                }
            }
        }
        return noCache(Response.ok(result.toString(), MediaType.APPLICATION_JSON_TYPE)).build();
    }

    private static boolean isSuccessfulStatus(String status) {
        return "SUCCESS".equals(status) || "SUCCEEDED".equals(status)
                || "FINISHED".equals(status) || "COMPLETED".equals(status) || "SUCCESSED".equals(status);
    }

    static String statusToken(String source, String processId) {
        String prefix = source + DELIMITER;
        String normalizedProcessId = processId;
        while (normalizedProcessId != null && normalizedProcessId.startsWith(prefix)) {
            normalizedProcessId = normalizedProcessId.substring(prefix.length());
        }
        return prefix + normalizedProcessId;
    }

    private static String documentType(String profileId) {
        switch (profileId) {
            case "generate_pdf": return "pdf";
            case "special_needs_ebook": return "epub";
            case "special_needs_text": return "text";
            default: return null;
        }
    }

    private static String readResponseEntity(Response response) throws IOException {
        Object entity = response.getEntity();
        if (entity instanceof String) return (String) entity;
        if (entity instanceof byte[]) return new String((byte[]) entity, StandardCharsets.UTF_8);
        if (entity instanceof StreamingOutput) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ((StreamingOutput) entity).write(output);
            return output.toString(StandardCharsets.UTF_8.name());
        }
        throw new IOException("Unsupported forwarded process response entity: "
                + (entity == null ? "null" : entity.getClass().getName()));
    }

    private static boolean isValidProcessToken(String token) {
        return token != null && token.matches("[A-Za-z0-9_-]{1,64}:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    }

    private static String apiClientPath() {
        String apiUrl = KConfiguration.getInstance().getConfiguration().getString("api.client.point");
        if (!StringUtils.isAnyString(apiUrl)) return null;
        try {
            String path = URI.create(apiUrl).getRawPath();
            if (path == null || path.isEmpty()) return null;
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            return path;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void addSourceLibraryInfo(JSONObject result, String source) {
        OneInstance sourceInstance = instances != null ? instances.find(source) : null;
        String acronym = sourceInstance != null ? sourceInstance.getName() : source;
        String sourceName = source;
        if (sourceInstance != null) {
            String registeredName = sourceInstance.getRegistrInfo().get(OneInstance.NAME_CZE);
            if (!StringUtils.isAnyString(registeredName)) {
                registeredName = sourceInstance.getRegistrInfo().get(OneInstance.NAME_ENG);
            }
            if (StringUtils.isAnyString(registeredName)) sourceName = registeredName;
        }
        result.put("sourceAcronym", acronym);
        result.put("sourceName", sourceName);
        result.put("sourceIconUrl", "https://registr.digitalniknihovna.cz/api/libraries/" + acronym.toLowerCase(Locale.ROOT) + "/logo");
    }

    private static Response.ResponseBuilder noCache(Response.ResponseBuilder response) {
        javax.ws.rs.core.CacheControl cacheControl = new javax.ws.rs.core.CacheControl();
        cacheControl.setNoCache(true);
        cacheControl.setNoStore(true);
        return response.cacheControl(cacheControl).header("X-Content-Type-Options", "nosniff");
    }

    @GET
    @Path("{source}/userspace")
    @Produces(MediaType.APPLICATION_JSON)
    public Response userspace(@PathParam("source") String source) {
        try {
            OneInstance oneInstance = instances.find(source);
            if (oneInstance == null) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }
            JSONArray aggregated = new JSONArray();
            ProxyItemHandler redirectHandler = findRedirectHandler(oneInstance);
            if (redirectHandler == null) {
                return Response.status(Response.Status.NOT_FOUND).build();
            }
            Response response = redirectHandler.requestsUserSpace();
            String json = (String) response.getEntity();
            JSONArray responseArray = new JSONArray(json);
            for (int i = 0; i < responseArray.length(); i++) {
                JSONObject item = responseArray.getJSONObject(i);
                item.put("source", oneInstance.getName());
                aggregated.put(item);
            }
            return Response.ok(aggregated.toString()).type(MediaType.APPLICATION_JSON).build();
        } catch (WebApplicationException e) {
            throw e;
        } catch (Throwable e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            throw new InternalErrorException(e.getMessage());
        }
    }

//    @GET
//    @Path("userspace}")
//    @Produces(MediaType.APPLICATION_JSON)
//    public Response userspace() {
//        try {
//            List<OneInstance> oneInstances = instances.allInstances();
//            JSONArray aggregated = new JSONArray();
//            for (OneInstance instance : oneInstances) {
//                ProxyItemHandler redirectHandler = findRedirectHandler(instance);
//                if (redirectHandler == null) {
//                    continue;
//                }
//                Response response = redirectHandler.requestsUserSpace();
//                String json = (String) response.getEntity();
//                JSONArray responseArray = new JSONArray(json);
//                for (int i = 0; i < responseArray.length(); i++) {
//                    JSONObject item = responseArray.getJSONObject(i);
//                    item.put("source", instance.getName());
//                    aggregated.put(item);
//                }
//            }
//            return Response.ok(aggregated.toString()).type(MediaType.APPLICATION_JSON).build();
//        } catch (WebApplicationException e) {
//            throw e;
//        } catch (Throwable e) {
//            LOGGER.log(Level.SEVERE, e.getMessage(), e);
//            throw new InternalErrorException(e.getMessage());
//        }
//    }

    @GET
    @Path("userspace")
    @Produces(MediaType.APPLICATION_JSON)
    public Response userspace() {
        JSONArray merged = new JSONArray();
        for (OneInstance instance : this.instances.enabledInstances()) {
            String source = instance.getName();
            if (!instance.hasFullAccess()) {
                continue;
            }
            try {
                JSONArray sourceItems = requestUserspace(source);
                for (int i = 0; i < sourceItems.length(); i++) {
                    JSONObject item = sourceItems.getJSONObject(i);
                    item.put("source", source);
                    if (item.has("token")) {
                        item.put("token", source + DELIMITER + item.getString("token"));
                    }
                    merged.put(item);
                }
            } catch (Exception e) {
                LOGGER.log(Level.WARNING, String.format("Cannot fetch userspace list from source=%s", source), e);
            }
        }
        return Response.ok(merged.toString()).type(MediaType.APPLICATION_JSON).build();
    }

    @GET
    @Path("userspace/{spacetoken}/{docType}")
    public Response userspace(@PathParam("spacetoken") String token, @PathParam("docType") String docTypeStr) {
        String[] parts = token.split(DELIMITER, 2);
        if (parts.length != 2 || !StringUtils.isAnyString(parts[0]) || !StringUtils.isAnyString(parts[1])) {
            throw new BadRequestException("Invalid userspace token: " + token);
        }
        String source = parts[0];
        String tokenWithoutSource = parts[1];
        DocumentType docType = parseDocumentType(docTypeStr);
        User currentUser = userProvider.get();
        if (currentUser == null || currentUser.getId() == -1 || currentUser.getLoginname() == null
                || "not_logged".equals(currentUser.getLoginname())) {
            throw new javax.ws.rs.NotAuthorizedException("Bearer");
        }
        try {
            ProxyItemHandler redirectHandler = findRedirectHandler(source);
            if (redirectHandler != null) {
                Response response = redirectHandler.requestsUserSpace(tokenWithoutSource, docTypeStr, currentUser.getLoginname());
                if (response.getStatus() == Response.Status.OK.getStatusCode()) {
                    return Response.fromResponse(response)
                            .header("Content-Disposition", contentDisposition(tokenWithoutSource, docType))
                            .type(mediaType(docType))
                            .build();
                }
                return response;
            } else {
                return Response.ok().build();
            }
        } catch (WebApplicationException e) {
            throw e;
        } catch (Throwable e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            throw new InternalErrorException(e.getMessage());
        }
    }

    private DocumentType parseDocumentType(String docTypeStr) {
        try {
            return DocumentType.valueOf(docTypeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid document type: " + docTypeStr);
        }
    }

    private String contentDisposition(String token, DocumentType docType) {
        return "attachment; filename=\"" + switch (docType) {
            case PDF -> "export_" + token + ".pdf";
            case TEXT -> "export_" + token + ".txt";
            case EPUB -> "export_" + token + ".epub";
        } + "\"";
    }

    private String mediaType(DocumentType docType) {
        return switch (docType) {
            case PDF -> "application/pdf";
            case TEXT -> "text/plain";
            case EPUB -> "application/epub+zip";
        };
    }

    private ProxyItemHandler findRedirectHandler(String source) throws LexerException, IOException {
        OneInstance found = instances.find(source);
        if (found != null) {
            return findRedirectHandler(found);
        } else {
            return null;
        }
    }

    private ProxyItemHandler findRedirectHandler(OneInstance oneInstance) {
        String remoteAddress = IPAddressUtils.getRemoteAddress(this.requestProvider.get(), KConfiguration.getInstance().getConfiguration());
        ProxyItemHandler proxyHandler = oneInstance.createProxyItemHandler(this.userProvider.get(), this.apacheClient, null, this.solrAccess, oneInstance.getName(), null, remoteAddress);
        return proxyHandler;
    }

    private JSONArray requestUserspace(String source) throws IOException {
        String baseurl = forwardUrl(source);
        String url = baseurl + (baseurl.endsWith("/") ? "" : "/") + "api/cdk/v7.0/forward/userspace";
        HttpGet get = new HttpGet(url);
        get.setHeader("User-Agent", "CDK/1.0");
        addCdkHeaders(get, source);

        try (CloseableHttpResponse response = apacheClient.execute(get)) {
            int code = response.getCode();
            if (code == Response.Status.OK.getStatusCode()) {
                String json = IOUtils.toString(response.getEntity().getContent(), StandardCharsets.UTF_8);
                return new JSONArray(json);
            } else {
                LOGGER.log(Level.WARNING, String.format("Userspace list request failed: source=%s, status=%d, url=%s", source, code, url));
                return new JSONArray();
            }
        }
    }

    private void addCdkHeaders(HttpGet get, String source) {
        User user = this.userProvider.get();
        if (user != null && user.getId() != -1) {
            String header = prepareForwardHeader(source);
            get.setHeader("CDK-TOKEN-PARAMETERS", header);
            get.setHeader("CDK_TOKEN_PARAMETERS", header);
        }
        String apiKey = apiKey(source);
        if (apiKey != null && !apiKey.isEmpty()) {
            get.addHeader("X-API-KEY", apiKey);
        }
    }

    private String prepareForwardHeader(String source) {
        KConfiguration configuration = KConfiguration.getInstance();
        String prefixHeaders = configuration.getConfiguration().getString("cdk.shibboleth.forward.headers");
        boolean shibbolethAttributes = configuration.getConfiguration()
                .getBoolean("cdk.collections.sources." + source + ".shibboleth_attributes", true);

        String header = "";
        User user = this.userProvider.get();
        if (shibbolethAttributes && user != null) {
            header = header + user.getSessionAttributes().keySet().stream()
                    .map(key -> "header_" + key + "=" + user.getSessionAttributes().get(key))
                    .collect(Collectors.joining("|"));
        }

        String remoteAddress = IPAddressUtils.getRemoteAddress(this.requestProvider.get(), configuration.getConfiguration());
        if (remoteAddress != null) {
            header = header + (header.isEmpty() ? "" : "|") + "header_ip_address=" + remoteAddress;
        }
        if (prefixHeaders != null && !prefixHeaders.isEmpty()) {
            header = prefixHeaders + header;
        }
        return header;
    }

    private String forwardUrl(String source) {
        return KConfiguration.getInstance().getConfiguration()
                .getString("cdk.collections.sources." + source + ".forwardurl");
    }

    private String apiKey(String source) {
        return KConfiguration.getInstance().getConfiguration()
                .getString("cdk.collections.sources." + source + ".apikey");
    }

    private JSONObject parseNotification(String notificationBody) {
        if (!StringUtils.isAnyString(notificationBody)) {
            throw new BadRequestException("Notification body is empty");
        }
        try {
            return new JSONObject(notificationBody);
        } catch (Exception e) {
            throw new BadRequestException("Invalid notification JSON");
        }
    }

    private boolean isAllowedNotificationSource(String source, String apiKey) {
        if (!StringUtils.isAnyString(source) || !StringUtils.isAnyString(apiKey)) {
            return false;
        }
        String expectedApiKey = apiKey(source);
        return StringUtils.isAnyString(expectedApiKey) && expectedApiKey.equals(apiKey);
    }

    private void sendEmailNotification(String emailFrom, List<Object> recipients, String subject, String text) throws javax.mail.MessagingException {
        LOGGER.info("\t Sending email notification: from=" + emailFrom + ", recipients=" + recipients + ", subject=" + subject + ", text=" + text);
        Session session = new MailerImpl().getSession(null, null);
        Message message = new MimeMessage(session);
        message.setFrom(new InternetAddress(emailFrom));
        InternetAddress[] addresses = new InternetAddress[recipients.size()];
        for (int i = 0; i < recipients.size(); i++) {
            addresses[i] = new InternetAddress(String.valueOf(recipients.get(i)));
        }
        message.setRecipients(Message.RecipientType.TO, addresses);
        message.setSubject(subject);
        message.setText(text);
        Transport.send(message);
    }

}
