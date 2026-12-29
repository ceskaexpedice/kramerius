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
package cz.incad.kramerius.rest.apiNew.client.v70;

import com.google.inject.Inject;
import com.google.inject.Provider;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.auth.ClientKeycloakConfig;
import cz.incad.kramerius.imaging.ImageStreams;
import cz.incad.kramerius.rest.api.exceptions.GenericApplicationException;
import cz.incad.kramerius.rest.api.k5.client.utils.UsersUtils;
import cz.incad.kramerius.rest.api.replication.exceptions.ObjectNotFound;
import cz.incad.kramerius.rest.apiNew.exceptions.BadRequestException;
import cz.incad.kramerius.security.*;
import cz.incad.kramerius.security.impl.DatabaseRightsManager;
import cz.incad.kramerius.security.licenses.License;
import cz.incad.kramerius.security.licenses.LicensesManager;
import cz.incad.kramerius.security.licenses.LicensesManagerException;
import cz.incad.kramerius.security.licenses.lock.ExclusiveLockMaps;
import cz.incad.kramerius.security.utils.PasswordDigest;
import cz.incad.kramerius.users.UserProfileManager;
import cz.incad.kramerius.utils.IPAddressUtils;
import cz.incad.kramerius.utils.StringUtils;
import cz.incad.kramerius.workmode.WorkMode;
import cz.incad.kramerius.workmode.WorkModeService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.*;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;
import jakarta.ws.rs.client.Entity;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Form;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.apache.commons.io.IOUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import jakarta.inject.Named;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static cz.incad.kramerius.Constants.WORKING_DIR;


/**
 * Client user's resource
 */
@Path("/client/v7.0/user")
public class ClientUserResource {

    public static final Logger LOGGER  = Logger.getLogger(ClientUserResource.class.getName());

    /** Criteria for licenses associations */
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
    Provider<User> userProvider;

    @Inject
    UserManager userManager;


    @Inject
    DatabaseRightsManager databaseRightsManager;


    @Inject
    RightCriteriumContextFactory ctxFactory;


    @Inject
    Provider<HttpServletRequest> provider;

    @Inject
    @Named("new-index")
    SolrAccess solrAccess;
    
    @Inject
    RightsResolver rightsResolver;

    @Inject
    LicensesManager licensesManager;

    @Inject
    ExclusiveLockMaps exclusiveMaps;

    @jakarta.inject.Inject
    @Named("dbWorkMode")
    WorkModeService workModeService;

    @GET
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    public Response info(@QueryParam("sessionAttributes") String sessionAttributes) {
        try {
        	
        	Boolean flag  = Boolean.valueOf(sessionAttributes);
        	if (flag == null) {
        		flag = false;
        	}
        	
            User user = this.userProvider.get();
            LOGGER.fine(String.format("Returning principal %s (%s)", user.getLoginname(), Arrays.asList(user.getGroups()).stream().map(Role::getName).collect(Collectors.joining(","))));
            List<String> labels = findLabels(user);
            if (user != null) {
                return Response.ok().entity(UsersUtils.userToJSON(user,labels,flag).toString())
                        .build();
            } else {
                return Response.ok().entity("{}").build();
            }
        } catch (JSONException e) {
            throw new GenericApplicationException(e.getMessage());
        }
    }

    private List<String> findLabels(User user) {
        // find all rights associated with current user and labels criteria
        Right[] rightsAsssignedWithLabels = this.databaseRightsManager.findAllRightByCriteriumNames(
                SecuredActions.A_READ.getFormalName(),
                LICENSES_CRITERIA,
                user
        );
        // mock evaluate this criteria
        List<String> evaluatedObjects = new ArrayList<>();
        RightCriteriumContext ctx = this.ctxFactory.create(SpecialObjects.REPOSITORY.getPid(), ImageStreams.IMG_FULL.name(), user, this.provider.get().getRemoteHost(), IPAddressUtils.getRemoteAddress(this.provider.get()), null, exclusiveMaps);
        Arrays.stream(rightsAsssignedWithLabels).forEach(right -> {
            try {
                EvaluatingResultState result = right.mockEvaluate(ctx, this.databaseRightsManager, DataMockExpectation.EXPECT_DATA_VAUE_EXISTS);
                if (result.equals(EvaluatingResultState.TRUE)) {
                    String name = right.getCriteriumWrapper().getLicense().getName();
                    evaluatedObjects.add(name);
                }
            } catch (RightCriteriumException e) {
                LOGGER.log(Level.SEVERE, e.getMessage(), e);
            }
        });


        List<String> userLicenses =  evaluatedObjects.stream().filter(label-> {
            if (label != null && label.length() > 0) {
                return  (Character.isAlphabetic(label.charAt(0)));
            } else {
                return false;
            }
        }).collect(Collectors.toList());
        

        
        try {
            List<License> licenses = this.licensesManager.getLicenses();
            licenses.sort(new Comparator<License>() {
                @Override
                public int compare(License o1, License o2) {
                    return Integer.valueOf(o1.getPriority()).compareTo(Integer.valueOf(o2.getPriority()));
                }
            });
            
            List<String> retvals = new ArrayList<>();
            for (License license : licenses) {
                if (userLicenses.contains(license.getName())) {
                    retvals.add(license.getName());
                }
            }

            return retvals;
        } catch (LicensesManagerException e) {
            LOGGER.log(Level.SEVERE,e.getMessage());
            return userLicenses;
        }
    }

    //TODO: Merge with actionsForPids
    @GET
    @Path("actions")
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    public Response allowedActions(@QueryParam("pid") String pid) {
        User user;
        try {
            user = this.userProvider.get();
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
        }
    }

    private Set<String> actionsForPid(String pid, ObjectPidsPath[] pidPaths, SecuredActions[] values) {
        Set<String> set = new LinkedHashSet<>();
        for (SecuredActions sa : values) {
            for (ObjectPidsPath pth : pidPaths) {
                pth = pth.injectRepository();
                RightsReturnObject actionAllowed = this.rightsResolver.isActionAllowed(
                        userProvider.get(),
                        sa.getFormalName(),
                        pid,
                        null,
                        pth.injectRepository()
                );
                if (actionAllowed.getState() == EvaluatingResultState.TRUE) {
                    set.add(sa.getFormalName());
                    break; // we only need one path to be true
                }
            }
        }

        // Filter out actions restricted in read-only mode
        WorkMode workMode = workModeService.getWorkMode();
        if (workMode != null && workMode.isReadOnly()) {
            set.removeIf(actionName -> {
                for (SecuredActions sa : values) {
                    if (sa.getFormalName().equals(actionName) && sa.isRestrictedInReadOnly()) {
                        return true;
                    }
                }
                return false;
            });
        }

        return set;
    }

    
    @POST
    @Path("pids_actions")
    @Produces({ MediaType.APPLICATION_JSON + ";charset=utf-8" })
    @Consumes(MediaType.APPLICATION_JSON)
    public Response pidsActionsGET(String rawdataSt) {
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
    public Response changePassword(String rawdataSt) {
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
            String path = WORKING_DIR + "/keycloak.json";
            String str = IOUtils.toString(new FileInputStream(path), "UTF-8");
            ClientKeycloakConfig cnf =  ClientKeycloakConfig.load(new JSONObject(str));
            Client client = ClientBuilder.newClient();
            WebTarget target = client.target(cnf.token(code));
            Form form = new Form()
                    .param("grant_type", "authorization_code")
                    .param("code", code)
                    .param("client_id", cnf.getResource())
                    .param("client_secret", cnf.getSecret())
                    .param("redirect_uri", redirectUri);
            Response response = target
                    .request(MediaType.APPLICATION_JSON_TYPE)
                    .post(Entity.entity(form,
                            MediaType.APPLICATION_FORM_URLENCODED_TYPE));
            String entity = response.readEntity(String.class);
            return Response.ok(entity).build();
        } catch (Exception e) {
            throw new GenericApplicationException(e.getMessage());
        }
    }

    @POST
    @Path("auth/refresh")
    @Consumes(MediaType.APPLICATION_FORM_URLENCODED)
    @Produces(MediaType.APPLICATION_JSON + ";charset=utf-8")
    public Response refreshToken(@FormParam("refresh_token") String refreshToken) {
        try {
            String path = WORKING_DIR + "/keycloak.json";
            String str = IOUtils.toString(new FileInputStream(path), "UTF-8");
            ClientKeycloakConfig cnf = ClientKeycloakConfig.load(new JSONObject(str));
            Client client = ClientBuilder.newClient();
            WebTarget target = client.target(cnf.token(null));
            Form form = new Form()
                    .param("grant_type", "refresh_token")
                    .param("refresh_token", refreshToken)
                    .param("client_id", cnf.getResource())
                    .param("client_secret", cnf.getSecret());
            Response response = target
                    .request(MediaType.APPLICATION_JSON_TYPE)
                    .post(Entity.entity(form, MediaType.APPLICATION_FORM_URLENCODED_TYPE));
            String entity = response.readEntity(String.class);
            return Response.ok(entity).build();
        } catch (Exception e) {
            throw new GenericApplicationException(e.getMessage());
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
