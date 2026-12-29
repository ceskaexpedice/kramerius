package cz.incad.Kramerius;

import jakarta.servlet.*;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.logging.Logger;

public class CORSFilter implements Filter {

    public static final Logger LOGGER = Logger.getLogger(CORSFilter.class.getName());
    
    @Override
    public void init(FilterConfig filterConfig) throws ServletException {

    }

    @Override
    public void doFilter(ServletRequest req, ServletResponse res, FilterChain chain) throws IOException, ServletException {
        HttpServletResponse response = (HttpServletResponse) res;
        if (!response.containsHeader("Access-Control-Allow-Origin")) {
            LOGGER.fine(String.format("Set access-control-header %s ", "Access-Control-Allow-Origin *"));
            response.setHeader("Access-Control-Allow-Origin", "*");
        }
        response.setHeader("Access-Control-Allow-Methods", "OPTIONS, POST, GET, PUT, DELETE");
        response.setHeader("Access-Control-Max-Age", "3600");
        response.setHeader("Access-Control-Allow-Headers", "x-requested-with" +
                ",content-type" + //for API HTTP POSTs
                ",authorization" + //for basic access authentication (deprecated)
                ",access-token, client, uid" + //for authorization by account service
                ",x-kramerius-client-url,x-kramerius-client-app,x-kramerius-client-version,x-kramerius-intent" //client identification and intent for the access log
        );
        chain.doFilter(req, res);
    }

    @Override
    public void destroy() {

    }
}
