package cz.incad.kramerius.auth.thirdparty.keycloack.cdk;

import com.google.inject.Inject;
import com.google.inject.Injector;
import cz.incad.kramerius.auth.thirdparty.ExtAuthFilter;
import cz.incad.kramerius.auth.thirdparty.ThirdPartyUsersSupport;
import cz.incad.kramerius.security.UserManager;
import jakarta.servlet.FilterConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;

import java.util.logging.Level;

public class CDKKeycloakFilter extends ExtAuthFilter {

    @Inject
    UserManager userManager;

//    @Inject
//    LoggedUsersSingleton loggedUsersSingleton;

    @Inject
    KeycloakCDKCache groupCache;
    
    private CDKUserSupport cdkUserSupport;

    @Override
    protected ThirdPartyUsersSupport getThirdPartyUsersSupport() {
        return this.cdkUserSupport;
    }

    @Override
    protected boolean userStoreIsNeeded(HttpServletRequest httpReq) {
        try {
            String header = httpReq.getHeader("CDK_TOKEN_PARAMETERS");
            if (header == null || header.isEmpty()) {
                header = httpReq.getHeader("CDK-TOKEN-PARAMETERS");
            }
            return header != null;
        }catch (Throwable th){
            LOGGER.log(Level.SEVERE,"Error retrieving KeycloakAccount", th);
        }
        return false;
    }

    @Override
    public void init(FilterConfig filterConfig) throws ServletException {
        Injector injector = getInjector(filterConfig);
        injector.injectMembers(this);
        this.cdkUserSupport = new CDKUserSupport();
        injector.injectMembers(this.cdkUserSupport);
        this.cdkUserSupport.setCache(this.groupCache);
        this.cdkUserSupport.setUserManager(this.userManager);
        //this.cdkUserSupport.setLoggedUsersSingleton(this.loggedUsersSingleton);

    }

    protected Injector getInjector(FilterConfig config) {
        return (Injector) config.getServletContext().getAttribute(Injector.class.getName());
    }

}
