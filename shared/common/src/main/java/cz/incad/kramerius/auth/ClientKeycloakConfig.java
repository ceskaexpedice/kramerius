package cz.incad.kramerius.auth;

import cz.incad.kramerius.utils.StringUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;
import org.json.JSONObject;

public class ClientKeycloakConfig {
    
    private String realm;
    private String authServer;
    private String resource;
    private String secret;
    
    
    public ClientKeycloakConfig(String realm, String authServer, String resource, String secret) {
        super();
        this.realm = realm;
        this.authServer = authServer;
        this.resource = resource;
        this.secret = secret;
    }
    
    public String getRealm() {
        return realm;
    }
    
    public String getAuthServer() {
        return authServer;
    }
    
    public String getResource() {
        return resource;
    }
    
    public String getSecret() {
        return secret;
    }

    public String loginKeycloak(String redirectUrl, String type) {
        return loginKeycloak(redirectUrl, type, null);
    }

    public String loginKeycloak(String redirectUrl, String type, String state) {
        
        if (type == null || !StringUtils.isAnyString(type)) {
            type = KConfiguration.getInstance().getConfiguration().getString("default.eduid.type","all");;
        }
        
        StringBuilder builder = new StringBuilder();
        builder.append(this.authServer);
        if (!builder.toString().endsWith("/")) builder.append("/");
        builder.append("realms/");
        builder.append(this.realm);
        builder.append("/protocol/openid-connect/auth?client_id=").append(this.resource);
        if (StringUtils.isAnyString(redirectUrl)) {
            builder.append("&redirect_uri=").append(encodeQueryValue(redirectUrl));
        }
        builder.append("&response_type=code");
        if (StringUtils.isAnyString(state)) {
            builder.append("&state=").append(encodeQueryValue(state));
        }
        
        if (type!= null) {
            builder.append("#"+type);
        }
        
        return builder.toString();
    }

    private static String encodeQueryValue(String value) {
        try {
            // Keep URI separators readable for backwards-compatible URLs, but
            // escape query delimiters so a callback's own query is not merged
            // into the Keycloak authorization request.
            return java.net.URLEncoder.encode(value, "UTF-8")
                    .replace("%3A", ":")
                    .replace("%2F", "/");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException("UTF-8 is not available", e);
        }
    }

    public String logoutKeycloak(String redirectUrl) {
        StringBuilder builder = new StringBuilder();
        builder.append(this.authServer);
        if (!builder.toString().endsWith("/")) builder.append("/");
        builder.append("realms/");
        builder.append(this.realm);
        builder.append("/protocol/openid-connect/logout");
        if (StringUtils.isAnyString(redirectUrl)) {
            builder.append("?redirect_uri="+redirectUrl);
        }
        return builder.toString();
    }

    public String issuer() {
        StringBuilder builder = new StringBuilder();
        builder.append(this.authServer);
        if (!builder.toString().endsWith("/")) builder.append("/");
        builder.append("realms/");
        builder.append(this.realm);
        return builder.toString();
    }

    public String jwks() {
        StringBuilder builder = new StringBuilder();
        builder.append(issuer());
        if (!builder.toString().endsWith("/")) builder.append("/");
        builder.append("protocol/openid-connect/certs");
        return builder.toString();
    }

    public String token(String code) {
        StringBuilder builder = new StringBuilder();
        builder.append(this.authServer);
        if (!builder.toString().endsWith("/")) builder.append("/");
        builder.append("realms/");
        builder.append(this.realm);
        builder.append("/protocol/openid-connect/token");
        return builder.toString();
    }
    
    public static ClientKeycloakConfig load(JSONObject conf) {
        String realm = conf.optString("realm");
        String authServer = conf.optString("auth-server-url");
        String resource = conf.optString("resource");
        String secret = null;
        JSONObject credentials = conf.optJSONObject("credentials");
        if (credentials != null) {
            secret = credentials.optString("secret");
        }
        return new ClientKeycloakConfig(realm, authServer, resource, secret);
    }
    
}
