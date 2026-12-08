package cz.incad.kramerius.rest.apiNew.client.v70;

import com.google.inject.Inject;
import cz.incad.kramerius.processes.client.ProcessManagerClient;
import cz.incad.kramerius.processes.client.ProcessManagerMapper;
import cz.incad.kramerius.processes.notifications.GenerationMetadata;
import cz.incad.kramerius.security.User;
import cz.inovatika.dochub.DocumentType;
import cz.inovatika.dochub.UserContentBundle;
import cz.inovatika.dochub.UserContentSpace;
import org.apache.commons.io.IOUtils;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.inject.Provider;
import javax.ws.rs.*;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.StreamingOutput;
import javax.ws.rs.core.CacheControl;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.logging.Logger;

@Path("/client/v7.0/userrequests")
public class UsersRequestsResource extends ClientApiResource {

    public static Logger LOGGER = Logger.getLogger(UsersRequestsResource.class.getName());

    @javax.inject.Inject
    @javax.inject.Named("forward-client")
    private CloseableHttpClient apacheClient;

    @Inject
    UserContentSpace userContentSpace;

    @javax.inject.Inject
    protected Provider<User> userProvider;


    @GET
    @Path("requests/{reqid}")
    @Produces(MediaType.APPLICATION_JSON)
    @Consumes(MediaType.APPLICATION_JSON)
    public Response requests(@PathParam("reqid") String reqid) {

        ProcessManagerClient processManagerClient = new ProcessManagerClient(apacheClient);
        JSONObject process = processManagerClient.getProcess(reqid);
        if (process != null) {
            return Response.ok().entity(process.toString()).build();
        } else {
            throw new NotFoundException("there's no process with process_id=" + reqid);
        }
    }

    /**
     * Public bearer-link page for checking a queued process. The process UUID is
     * treated as an unguessable capability; keep the response free of process
     * payloads, owner details and logs.
     */
    @GET
    @Path("status/{token}")
    @Produces(MediaType.TEXT_HTML + ";charset=utf-8")
    public Response processStatusPage(@PathParam("token") String token,
                                      @HeaderParam("Accept-Language") Locale locale) {
        if (!isValidProcessToken(token)) {
            throw new NotFoundException();
        }
        String html = UserRequestStatusPageHtml.render(locale);
        return noCache(Response.ok(html, MediaType.TEXT_HTML_TYPE)).build();
    }

    /** Small status response used by the HTML page; never returns Process Manager's raw process JSON. */
    @GET
    @Path("status/{token}/data")
    @Produces(MediaType.APPLICATION_JSON)
    public Response processStatusData(@PathParam("token") String token,
                                      @HeaderParam("Accept-Language") Locale locale,
                                      @QueryParam("includeMetadata") boolean includeMetadata) {
        if (!isValidProcessToken(token)) {
            throw new NotFoundException();
        }
        JSONObject process = new ProcessManagerClient(apacheClient).getProcess(token);
        if (process == null) {
            throw new NotFoundException();
        }
        String status = process.optString(ProcessManagerMapper.PCP_STATUS, "UNKNOWN").toUpperCase(java.util.Locale.ROOT);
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
        JSONObject payload = process.optJSONObject(ProcessManagerMapper.PCP_PAYLOAD);
        String pid = payload != null ? payload.optString("pid", null) : null;
        if (includeMetadata && pid != null) {
            String acronym = cz.incad.kramerius.utils.conf.KConfiguration.getInstance()
                    .getConfiguration().getString("acronym", "");
            if (acronym.matches("[A-Za-z0-9_-]{1,64}")) {
                result.put("sourceAcronym", acronym);
                result.put("sourceName", acronym);
                result.put("sourceIconUrl", "https://registr.digitalniknihovna.cz/api/libraries/" + acronym.toLowerCase(java.util.Locale.ROOT) + "/logo");
            }
            String client = cz.incad.kramerius.utils.conf.KConfiguration.getInstance()
                    .getConfiguration().getString("client", "");
            String workUrl = UserRequestStatusPageHtml.workUrl(client, pid);
            if (workUrl != null) result.put("workUrl", workUrl);
            try {
                JSONObject metadata = GenerationMetadata.fromSolrResponse(solrAccess.getJSONSolrDataByPid(pid), pid);
                if (GenerationMetadata.hasDisplayableValues(metadata, pid)) result.put("metadata", metadata);
            } catch (IOException e) {
                LOGGER.warning("Unable to load bibliographic metadata for export status page, pid=" + pid + ": " + e.getMessage());
            }
        }
        if (isSuccessfulStatus(status) && pid != null) {
            String user = payload != null ? payload.optString("user", null) : null;
            if (user == null || user.isEmpty()) user = process.optString(ProcessManagerMapper.PCP_OWNER_ID_SCH, null);
            String documentType = documentType(process.optString(ProcessManagerMapper.PCP_PROFILE_ID, ""));
            if (user != null && documentType != null) {
                String stoken = null;
                try {
                    stoken = userContentSpace.getToken(pid, user);
                    DocumentType type = DocumentType.valueOf(documentType.toUpperCase(java.util.Locale.ROOT));
                    boolean available = isUserBundleAvailable(user, stoken, type);
                    result.put("available", available);
                    if (available) {
                        String apiUrl = apiClientPath();
                        if (apiUrl != null) {
                            result.put("downloadUrl", apiUrl + "/userrequests/userspace/" + stoken + "/" + documentType);
                            result.put("label", UserRequestStatusPageHtml.message(locale, "status.ready"));
                            result.put("labelKey", "status.ready");
                            result.put("terminal", true);
                        }
                    } else {
                        result.put("label", UserRequestStatusPageHtml.message(locale, "status.fileMissing"));
                        result.put("labelKey", "status.fileMissing");
                        result.put("terminal", true);
                    }
                } catch (Exception e) {
                    LOGGER.warning("Unable to check exported file availability for process " + stoken + ": " + e.getMessage());
                }
            } else {
                result.put("label", UserRequestStatusPageHtml.message(locale, "status.complete"));
                result.put("labelKey", "status.complete");
                result.put("terminal", true);
            }
        }
        return noCache(Response.ok(result.toString(), MediaType.APPLICATION_JSON_TYPE)).build();
    }

    private static boolean isSuccessfulStatus(String status) {
        return "SUCCESS".equals(status) || "SUCCEEDED".equals(status)
                || "FINISHED".equals(status) || "COMPLETED".equals(status) || "SUCCESSED".equals(status);
    }

    private boolean isUserBundleAvailable(String user, String token, DocumentType type) throws IOException {
        for (UserContentBundle bundle : userContentSpace.listBundles(user)) {
            if (token.equals(bundle.getToken()) && type == bundle.getType()) {
                return bundle.isAvailable();
            }
        }
        return false;
    }

    private static String documentType(String profileId) {
        switch (profileId) {
            case "generate_pdf": return "pdf";
            case "special_needs_ebook": return "epub";
            case "special_needs_text": return "text";
            default: return null;
        }
    }

    private static String apiClientPath() {
        String apiUrl = cz.incad.kramerius.utils.conf.KConfiguration.getInstance()
                .getConfiguration().getString("api.client.point");
        if (apiUrl == null || apiUrl.isEmpty()) return null;
        try {
            String path = URI.create(apiUrl).getRawPath();
            if (path == null || path.isEmpty()) return null;
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            return path;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean isValidProcessToken(String token) {
        // Process Platform process IDs are UUIDs. Validate before using the
        // bearer token as a path component or polling target.
        return token != null && token.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    }

    private static Response.ResponseBuilder noCache(Response.ResponseBuilder response) {
        CacheControl cacheControl = new CacheControl();
        cacheControl.setNoCache(true);
        cacheControl.setNoStore(true);
        return response.cacheControl(cacheControl).header("X-Content-Type-Options", "nosniff");
    }

    private static StreamingOutput streamingOutput(final InputStream is) {
        return new StreamingOutput() {
            public void write(OutputStream output) throws IOException, WebApplicationException {
                try {
                    IOUtils.copy(is, output);
                } catch (Exception e) {
                    throw new WebApplicationException(e);
                }
            }
        };
    }

    @GET
    @Path("userspace")
    @Produces(MediaType.APPLICATION_JSON)
    public Response userspace() {
        User user = this.userProvider.get();
        try {
            List<UserContentBundle> bundles = this.userContentSpace.listBundles(user.getLoginname());
            JSONArray jsonArray = new JSONArray();
            for (UserContentBundle bundle : bundles) {
                JSONObject item = new JSONObject();
                item.put("token", bundle.getToken());
                item.put("pid", bundle.getPid());
                item.put("type", bundle.getType().name().toLowerCase());
                item.put("created", bundle.getCreated().toString());
                item.put("size", bundle.getSize());
                item.put("available", bundle.isAvailable());
                jsonArray.put(item);
            }
            return Response.ok(jsonArray.toString()).type(MediaType.APPLICATION_JSON).build();
        } catch (Exception e) {
            throw new WebApplicationException(e);
        }
    }

    @GET
    @Path("{source}/userspace")
    @Produces(MediaType.APPLICATION_JSON)
    public Response userspace(@PathParam("source") String source) {
        throw new UnsupportedOperationException("Supported for CDK only");
    }

    @GET
    @Path("userspace/{spacetoken}/{docType}")
    public Response userspace(@PathParam("spacetoken") String token, @PathParam("docType") String docTypeStr) {
        LOGGER.fine("Requesting user space with token: " + token + " and docType: " + docTypeStr);
        DocumentType docType;
        try {
            docType = DocumentType.valueOf(docTypeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new cz.incad.kramerius.rest.apiNew.exceptions.BadRequestException("Invalid document type: " + docTypeStr);
        }
        User user = this.userProvider.get();
        String requestingUser = user != null && !"not_logged".equals(user.getLoginname())
                ? user.getLoginname() : null;
        if (requestingUser == null) {
            throw new NotFoundException();
        }
        return userspaceForUser(token, docTypeStr, requestingUser);
    }

    /** Called only by the authenticated CDK forward channel; the source still checks the bundle owner. */
    public Response userspaceTrusted(String token, String docTypeStr, String owner) {
        if (owner == null || owner.isEmpty()) throw new NotFoundException();
        return userspaceForUser(token, docTypeStr, owner);
    }

    private Response userspaceForUser(String token, String docTypeStr, String requestingUser) {
        DocumentType docType;
        try {
            docType = DocumentType.valueOf(docTypeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new cz.incad.kramerius.rest.apiNew.exceptions.BadRequestException("Invalid document type: " + docTypeStr);
        }

        if (!this.userContentSpace.exists(token, docType)) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(new JSONObject().put("error", "User content space for token=" + token + " not found").toString())
                    .type(MediaType.APPLICATION_JSON)
                    .build();
        }
        try {
            Optional<InputStream> bundle = this.userContentSpace.getBundle(token, requestingUser, docType);
            if (!bundle.isPresent()) {
                return Response.status(Response.Status.NOT_FOUND)
                        .entity(new JSONObject().put("error", "Bundle for token=" + token + " and docType=" + docType + " not found").toString())
                        .type(MediaType.APPLICATION_JSON)
                        .build();
            }

            InputStream is = bundle.get();
            StreamingOutput stream = output -> {
                try (is) {
                    is.transferTo(output);
                    output.flush();
                } catch (Exception e) {
                    throw new WebApplicationException(e);
                }
                boolean deleteAfterDownload = cz.incad.kramerius.utils.conf.KConfiguration.getInstance()
                        .getConfiguration().getBoolean("dochub.user.delete.after.download", false);
                if (deleteAfterDownload) {
                    try {
                        userContentSpace.deleteBundle(token, docType);
                    } catch (IOException e) {
                        LOGGER.warning("Downloaded user bundle could not be deleted, token=" + token + ": " + e.getMessage());
                    }
                }
            };
            return Response.ok(stream)
                    .header("Content-Disposition", "attachment; filename=\"" +
                            switch (docType) {
                                case PDF -> "export_" + token + ".pdf";
                                case TEXT -> "export_" + token + ".txt";
                                case EPUB -> "export_" + token + ".epub";
                            } + "\"")
                    .type(switch (docType) {
                        case PDF -> "application/pdf";
                        case TEXT -> "text/plain";
                        case EPUB -> "application/epub+zip";
                    })
                    .build();
        } catch (ClientErrorException e) {
            throw e;
        } catch (Exception e) {
            throw new WebApplicationException(e);
        }
    }

    /** Checks whether a generated export still exists without streaming its contents. */
    @HEAD
    @Path("userspace/{spacetoken}/{docType}")
    public Response userspaceHead(@PathParam("spacetoken") String token, @PathParam("docType") String docTypeStr) {
        DocumentType docType;
        try {
            docType = DocumentType.valueOf(docTypeStr.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new cz.incad.kramerius.rest.apiNew.exceptions.BadRequestException("Invalid document type: " + docTypeStr);
        }
        return userContentSpace.exists(token, docType)
                ? Response.ok().build()
                : Response.status(Response.Status.NOT_FOUND).build();
    }
}
