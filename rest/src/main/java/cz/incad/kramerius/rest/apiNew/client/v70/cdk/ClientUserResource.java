/*
 * Copyright (C) 2013 Pavel Stastny
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package cz.incad.kramerius.rest.apiNew.client.v70.cdk;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import cz.incad.kramerius.auth.ClientKeycloakConfig;
import jakarta.inject.Named;

import jakarta.servlet.http.HttpServletRequest;

import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.inovatika.monitoring.APICallMonitor;
import cz.inovatika.monitoring.ApiCallEvent;
import cz.incad.kramerius.security.*;
import cz.incad.kramerius.security.impl.DatabaseRightsManager;
import cz.incad.kramerius.utils.IPAddressUtils;
import cz.incad.kramerius.utils.StringUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;

import jakarta.ws.rs.*;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.Response;
import org.apache.commons.io.IOUtils;

import org.apache.commons.lang3.tuple.Pair;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import com.google.inject.Inject;
import com.google.inject.Provider;

import cz.incad.kramerius.rest.api.exceptions.BadRequestException;
import cz.incad.kramerius.rest.api.exceptions.GenericApplicationException;
import cz.incad.kramerius.rest.api.k5.client.utils.UsersUtils;
import cz.incad.kramerius.rest.api.replication.exceptions.ObjectNotFound;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.Instances;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.OneInstance;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.ProxyHandlerException;
import cz.incad.kramerius.rest.apiNew.client.v70.redirection.user.ProxyUserHandler;
import cz.incad.kramerius.security.RightsResolver;
import cz.incad.kramerius.security.User;
import cz.incad.kramerius.security.UserManager;
import cz.incad.kramerius.security.utils.PasswordDigest;
import cz.incad.kramerius.users.UserProfileManager;

import static cz.incad.kramerius.Constants.WORKING_DIR;


//@Path("/v5.0/user")
@Path("/client/v7.0/user")
public class ClientUserResource {

//	public static final boolean DEBUG = true;
	
    public static final Logger LOGGER  = Logger.getLogger(ClientUserResource.class.getName());

    public static final String[] LICENSES_CRITERIA = new String[]{
            "cz.incad.kramerius.security.impl.criteria.ReadDNNTLabels",
            "cz.incad.kramerius.security.impl.criteria.ReadDNNTLabelsIPFiltered",
            "cz.incad.kramerius.security.impl.criteria.Licenses",
            "cz.incad.kramerius.security.impl.criteria.LicensesIPFiltered",
            "cz.incad.kramerius.security.impl.criteria.LicensesGEOIPFiltered"
            
    };

    @Inject
    UserProfileManager userProfileManager;

    @Inject
    RightsResolver rightsResolver;

    @Inject
    Provider<User> userProvider;

    @Inject
    UserManager userManager;

    @Inject
    @Named("new-index")
    SolrAccess solrAccess;

    @Inject
    DatabaseRightsManager databaseRightsManager;

    @Inject
    RightCriteriumContextFactory ctxFactory;

    @Inject
    Provider<HttpServletRequest> provider;
    
    @Inject
    Instances instances;

    @Inject
    @Named("forward-client")
    Provider<Client> clientProvider;

    @Inject
    @Named("forward-client")
    Provider<CloseableHttpClient> closeableHttpClientProvider;

    @Inject
    APICallMonitor apiCallMonitor;

    @GET
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    public Response info(@QueryParam("sessionAttributes") String sessionAttributes) {
        ApiCallEvent event = this.apiCallMonitor.start("/client/v7.0/user", "/client/v7.0/user", String.format("sessionAttributes=%s",sessionAttributes), "GET");
        String userLogin = null;
        try {
        	Boolean flag  = Boolean.valueOf(sessionAttributes);
        	if (flag == null) {
        		flag = false;
        	}
        	User user = this.userProvider.get();
            if (user != null) {
                userLogin = user.getLoginname();
            }
    		LOGGER.fine(String.format("Returning principal %s (%s)", user != null ? user.getLoginname() : null, user != null && user.getGroups() != null ? Arrays.asList(user.getGroups()).stream().map(Role::getName).collect(Collectors.joining(",")): ""));
            if (user != null) {
            	if (user.getId() > -1) {
                	List<String> labels = findLabels(user,event);
                	return Response.ok().entity(UsersUtils.userToJSON(user,labels,flag).toString())
                            .build();
            	} else {
                    List<String> labels = findLabels(user,event);
                	return Response.ok().entity(UsersUtils.userToJSON(user,labels,flag).toString())
                            .build();
            	}
            } else {
                return Response.ok().entity("{}").build();
            }
        } catch (JSONException e) {
            throw new GenericApplicationException(e.getMessage());
        } finally {
            if (event != null) {
                this.apiCallMonitor.stop(event, userLogin);
            }
        }
    }

    private List<String> findLabels(User user, ApiCallEvent event) {
    	List<String> licenses = new ArrayList<>();
        boolean detectLabels = KConfiguration.getInstance().getConfiguration().getBoolean("cdk.infer.licenses", true);
        if (detectLabels) {
            CloseableHttpClient closeableHttpClient = this.closeableHttpClientProvider.get();

            String remoteAddress = IPAddressUtils.getRemoteAddress(this.provider.get(), KConfiguration.getInstance().getConfiguration());
            
            List<OneInstance> userAggegations = new ArrayList<>();
            List<OneInstance> eInstances = this.instances.enabledInstances();
            eInstances.forEach(eI -> {
                if (eI.hasFullAccess()) {
                    userAggegations.add(eI);
                }
            });
            
            for (OneInstance oneInstance : userAggegations) {
                try {
                    ProxyUserHandler proxyUserHandler = oneInstance.createProxyUserHandler(user,  closeableHttpClient, solrAccess, oneInstance.getName(), remoteAddress);
                    Pair<User,List<String>> retval = proxyUserHandler.user(event);
                    if (retval != null) {
                        licenses.addAll(retval.getValue());
                        /** disabled attributes
                         *
                         * Map<String, String> sessionAttributes = retval.getKey().getSessionAttributes();
                         * sessionAttributes.keySet().forEach(key-> {
                         * user.addSessionAttribute(oneInstance.getName()+"_"+key, sessionAttributes.get(key));
                         * });
                         */
                    }
                } catch (ProxyHandlerException e) {
                    LOGGER.log(Level.SEVERE,e.getMessage());
                }
            }
        }
    	
    	return licenses;
    }

    //TODO: Merge with actionsForPids
    @GET
    @Path("actions")
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    public Response allowedActions(@QueryParam("pid") String pid) {
        ApiCallEvent event = this.apiCallMonitor.start("/client/v7.0/user", "/client/v7.0/user/actions", String.format("pid=%s",pid), "GET");
        User user;
        String userLogin = null;
        try {
            user = this.userProvider.get();
            if (user != null) {
                userLogin = user.getLoginname();
            }
            if (pid == null || !StringUtils.isAnyString(pid)) {
                pid = SpecialObjects.REPOSITORY.getPid();
            }

            ObjectPidsPath[] pidPaths = this.solrAccess.getPidPaths(pid);
            user = this.userProvider.get();
            
            SecuredActions[] values = SecuredActions.values();
            if (!SpecialObjects.REPOSITORY.getPid().equals(pid)) {
                values = Arrays.stream(values).filter(it-> {
                    return !it.isGlobalAction();
                }).toArray(SecuredActions[]::new);
            }

            values = Arrays.stream(values).filter(it-> {
                String formalName = it.getFormalName();
                return formalName.startsWith("a_");
            }).toArray(SecuredActions[]::new);


            JSONObject retobject = new JSONObject();
            Set<String> set = actionsForPid(pid, pidPaths, values);
            JSONArray jsonArray = new JSONArray();
            set.forEach(jsonArray::put);
            retobject.put("actions", jsonArray);

            return Response.ok().entity(retobject.toString()).build();
        } catch (UnsupportedEncodingException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (JSONException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (IOException e) {
            throw new GenericApplicationException(e.getMessage());
        } finally {
            if (event != null) {
                this.apiCallMonitor.stop(event, userLogin);
            }
        }
    }

    private Set<String> actionsForPid(String pid, ObjectPidsPath[] pidPaths, SecuredActions[] values) {
        Set<String> set = new LinkedHashSet<>();
        for (SecuredActions sa : values) {
            if(pid.startsWith("cdk")){
                set.add(sa.getFormalName());
                continue;
            }

            for (ObjectPidsPath pth : pidPaths) {
                pth = pth.injectRepository();
                RightsReturnObject actionAllowed = this.rightsResolver.isActionAllowed(userProvider.get(), sa.getFormalName(),pid,null,pth.injectRepository());
                if (actionAllowed.getState() == EvaluatingResultState.TRUE) {
                    set.add(sa.getFormalName());
                }
            }
        }         
        return set;
    }

    
    @POST
    @Path("pids_actions")
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    @Consumes(MediaType.APPLICATION_JSON)
    public Response pidsActionsGET(JSONObject rawdata) {
        //@QueryParam("pids") String pids
        User user;
        try {
            JSONObject rawdata = new JSONObject(rawdataSt);
            if (rawdata.has("pids") && (rawdata.get("pids") instanceof JSONArray)) {
                JSONArray jsonArray = rawdata.getJSONArray("pids");
                user = this.userProvider.get();
                JSONObject retobject = new JSONObject();
                for (int i = 0; i < jsonArray.length(); i++) {
                    String pid = jsonArray.getString(i);

                    SecuredActions[] values = actions(rawdata, pid);
                    
                    ObjectPidsPath[] pidPaths = this.solrAccess.getPidPaths(pid);
                    user = this.userProvider.get();

                    Set<String> set = actionsForPid(pid, pidPaths, values);
                    JSONArray retArray = new JSONArray();
                    set.forEach(retArray::put);
                    retobject.put(pid, retArray);
                }

                return Response.ok().entity(retobject.toString()).build();
            } else {
                throw new BadRequestException("expecting 'pids' array");
            }
            
        } catch (UnsupportedEncodingException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (JSONException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (IOException e) {
            throw new GenericApplicationException(e.getMessage());
        }
        
    }

    private SecuredActions[] actions(JSONObject rawdata, String pid) {
        SecuredActions[] values = SecuredActions.values();
        if (!SpecialObjects.REPOSITORY.getPid().equals(pid)) {
            values = Arrays.stream(values).filter(it-> {
                return !it.isGlobalAction();
            }).toArray(SecuredActions[]::new);
        }

        values = Arrays.stream(values).filter(it-> {
            String formalName = it.getFormalName();
            return formalName.startsWith("a_");
        }).toArray(SecuredActions[]::new);

        
        if (rawdata.has("actions")) {

            JSONArray actionsArray = rawdata.getJSONArray("actions");
            List<String> splitted = new ArrayList<>();
            for (int i = 0; i < actionsArray.length(); i++) { splitted.add(actionsArray.getString(i)); }
            
            values = Arrays.stream(values).filter(it-> {
                String formalName = it.getFormalName();
                return splitted.contains(formalName);
            }).toArray(SecuredActions[]::new);

        }
        return values;
    }

    @POST
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    @Consumes(MediaType.APPLICATION_JSON)
    public Response changePassword(JSONObject rawdata) {
        User user;
        try {
            JSONObject rawdata = new JSONObject(rawdataSt);
            user = this.userProvider.get();
            if (user != null && user.getId() != -1) {
                if (rawdata.has("pswd")) {
                    String newPswd = PasswordDigest.messageDigest(rawdata
                            .getString("pswd"));
                    this.userManager.saveNewPassword(user.getId(), newPswd);
                    return Response.ok()
                            .entity(UsersUtils.userToJSON(user,false).toString())
                            .build();
                } else {
                    throw new ObjectNotFound("cannot find user " + user.getId());
                }
            } else {
                throw new ObjectNotFound("cannot find user " + user.getId());
            }
        } catch (SQLException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (NoSuchAlgorithmException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (UnsupportedEncodingException e) {
            throw new GenericApplicationException(e.getMessage());
        } catch (JSONException e) {
            throw new GenericApplicationException(e.getMessage());
        }
    }

    
    
    @GET
    @Path("auth/login")
    public Response login(@QueryParam("redirect_uri") String redirectUri, @QueryParam("type") String type,
                          @QueryParam("state") String state) {
        try {
            String path = WORKING_DIR + "/keycloak.json";
            String str = IOUtils.toString(new FileInputStream(path),"UTF-8");
            ClientKeycloakConfig cnf = ClientKeycloakConfig.load(new JSONObject(str));
            URI uri = URI.create(cnf.loginKeycloak(redirectUri, type, state));
            return Response.temporaryRedirect(uri).build();
        } catch (IOException e) {
            throw new GenericApplicationException(e.getMessage());
        }
    }
    



    @GET
    @Path("auth/token")
    @Produces(MediaType.APPLICATION_JSON + ";charset=utf-8")
    public Response token(@QueryParam("code") String code,
                          @QueryParam("redirect_uri") String redirectUri) {
        try {
            // Load Keycloak configuration
            String path = WORKING_DIR + "/keycloak.json";
            String json = IOUtils.toString(
                    new FileInputStream(path),
                    StandardCharsets.UTF_8
            );
            ClientKeycloakConfig cnf =
                    ClientKeycloakConfig.load(new JSONObject(json));

            // Build form data
            MultivaluedHashMap<String, String> form =
                    new MultivaluedHashMap<>();
            form.add("grant_type", "authorization_code");
            form.add("code", code);
            form.add("client_id", cnf.getResource());
            form.add("client_secret", cnf.getSecret());
            form.add("redirect_uri", redirectUri);

            Client client = ClientBuilder.newClient();
            WebTarget target = client.target(cnf.token(code));

            jakarta.ws.rs.core.Response kcResponse = target.request(MediaType.APPLICATION_JSON).post(Entity.form(form));

            String entity = kcResponse.readEntity(String.class);

            return Response
                    .status(kcResponse.getStatus())
                    .entity(entity)
                    .build();

        } catch (Exception e) {
            throw new GenericApplicationException(e.getMessage(), e);
        }
    }


    @GET
    @Path("auth/logout")
    public Response logout(@QueryParam("redirect_uri") String redirectUri) {
        try {
            String path = WORKING_DIR + "/keycloak.json";
            String str = IOUtils.toString(new FileInputStream(path),"UTF-8");
            ClientKeycloakConfig cnf = ClientKeycloakConfig.load(new JSONObject(str));
            URI uri = URI.create(cnf.logoutKeycloak(redirectUri));
            return Response.temporaryRedirect(uri).build();
        } catch (IOException e) {
            throw new GenericApplicationException(e.getMessage());
        }
    }
    
    // Legacy logout - support for old client. 
    // Will be removed in future
    @GET
    @Path("logout")
    public Response logout() {
        HttpServletRequest httpServletRequest = this.provider.get();
        httpServletRequest.getSession().invalidate();
        return Response.ok().entity("{}").build();
    }


}
