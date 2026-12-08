/*
 * Copyright (C) 2010 Pavel Stastny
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
package cz.incad.Kramerius;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

import javax.servlet.ServletConfig;
import javax.servlet.ServletException;

import com.google.inject.Inject;
import com.google.inject.Provider;
import com.google.inject.name.Named;
import com.sun.jersey.api.client.Client;

import cz.incad.Kramerius.backend.guice.GuiceServlet;
import cz.incad.kramerius.database.MostDesirableDbInitializer;
import cz.incad.kramerius.database.VersionDbInitializer;
import cz.incad.kramerius.database.VersionService;
import cz.incad.kramerius.database.provider.CDKCacheConnectionProvider;
import cz.incad.kramerius.pdf.GeneratePDFService;
import cz.incad.kramerius.rest.oai.db.OAIDBInitializer;
import cz.incad.kramerius.security.database.ConfigDBInitializer;
import cz.incad.kramerius.security.database.SecurityDbInitializer;
import cz.incad.kramerius.security.auth.AttributeRoleRulesService;
import cz.incad.kramerius.service.LifeCycleHookRegistry;
import cz.incad.kramerius.service.TextsService;
import cz.incad.kramerius.statistics.database.StatisticDbInitializer;
import cz.incad.kramerius.uiconfig.UIConfigDbInitializer;
import cz.incad.kramerius.users.database.LoggedUserDbHelper;
import cz.incad.kramerius.utils.DatabaseUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;
import cz.incad.kramerius.utils.solr.SolrSchemaVerifier;
import cz.inovatika.cdk.cache.CDKCacheInitializer;
import cz.incad.kramerius.workmode.WorkModeDbInitializer;
import cz.inovatika.folders.db.FolderDatabaseInitializer;

/**
 * Starting point for K4 application
 */
public class StartupServlet extends GuiceServlet {

    static java.util.logging.Logger LOGGER = java.util.logging.Logger.getLogger(StartupServlet.class.getName());

    @Inject
    @Named("kramerius4")
    Provider<Connection> systemConnectionProvider = null;

    @Inject
    @Named("users")
    Provider<Connection> usersConnectionProvider = null;

    @Inject
    @Named("cdk/cache")
    Provider<Connection> cdkCacheConnectionManager = null;

    @Inject
    TextsService textsService;

    @Inject
    GeneratePDFService pdfService;

    @Inject
    VersionService versionService;

    @Inject
    AttributeRoleRulesService attributeRoleRulesService;

    @Inject
    LifeCycleHookRegistry lifecycleRegistry;

    @Override
    public void init() throws ServletException {
        super.init();

        /**
         * try { GuiceConfigBean.Grapher grapher = new
         * GuiceConfigBean.Grapher(); grapher.graph("google-dependency.dot",
         * getInjector()); } catch (IOException e1) { LOGGER.log(Level.SEVERE,
         * e1.getMessage(),e1); }
         **/

        Connection k7dbConnection = null;
        Connection usersConnection = null;
        // optional connection
        Connection cdkCacheConnection = null;
        try {
            verifySolrSchemas();
            // system db connection
            k7dbConnection = this.systemConnectionProvider.get();
            usersConnection = this.usersConnectionProvider.get();

            // cdk cache connection
            cdkCacheConnection = this.cdkCacheConnectionManager.get();


            // -- Process database initialization --
            // read previous db version
            VersionDbInitializer.initDatabase(k7dbConnection);

            // work mode table
            WorkModeDbInitializer.initDatabase(k7dbConnection);

            // ui_config mode table
            UIConfigDbInitializer.initDatabase(k7dbConnection);

            // mostdesirable table
            MostDesirableDbInitializer.initDatabase(k7dbConnection, versionService);

            // all security tables
            SecurityDbInitializer.initDatabase(k7dbConnection, versionService);

            // init config table
            ConfigDBInitializer.initDatabase(k7dbConnection, versionService);
            attributeRoleRulesService.initialize();

            // statistics tables
            StatisticDbInitializer.initDatabase(k7dbConnection, versionService);

            // folder database
            if (usersConnection != null) {
                FolderDatabaseInitializer.initDatabase(usersConnection, versionService);
            }


            // delete session keys
            LoggedUserDbHelper.deleteAllSessionKeys(k7dbConnection);
            // -- End of process database initialization --


            // -- CDK cache initialization --
            if (cdkCacheConnection != null) {
                CDKCacheInitializer.initDatabase(cdkCacheConnection);
            }
            for (String category : CDKCacheConnectionProvider.dedicatedCategories()) {
                Connection dedicatedConnection = CDKCacheConnectionProvider.getDedicatedConnection(category);
                if (dedicatedConnection != null) {
                    try {
                        CDKCacheInitializer.initDatabase(dedicatedConnection);
                    } finally {
                        DatabaseUtils.tryClose(dedicatedConnection);
                    }
                }
            }
            // -- End of CDK cache initialization --


            // Default OAI sets initializer - configuration part
            OAIDBInitializer.initDatabase(k7dbConnection, versionService);

            // stores new db version to database if necessary
            versionService.updateVersionIfOutdated();

            this.pdfService.init();
            this.lifecycleRegistry.startNotification();

        } catch (Throwable e) {
            LOGGER.log(Level.SEVERE, e.getMessage(), e);
            throw new RuntimeException("Failed to start Kramerius", e);
        } finally {
            if (k7dbConnection != null) {
                DatabaseUtils.tryClose(k7dbConnection);
            }

            if (usersConnection != null) {
                DatabaseUtils.tryClose(usersConnection);
            }
            if (cdkCacheConnection != null) {
                DatabaseUtils.tryClose(cdkCacheConnection);
            }
        }
    }

    private void verifySolrSchemas() throws ServletException {
        KConfiguration configuration = KConfiguration.getInstance();
        String configuredCores = configuration.getProperty("solr.schema.check.cores", "logs,search,processing");
        String logsUrl = configuration.getConfiguration().containsKey("k7.log.solr.point")
                ? configuration.getProperty("k7.log.solr.point", "http://localhost:8983/solr/logs")
                : configuration.getProperty("api.log.point", "http://localhost:8983/solr/logs");

        Map<String, String> coreUrls = new LinkedHashMap<>();
        coreUrls.put("logs", logsUrl);
        coreUrls.put("search", configuration.getSolrSearchHost());
        coreUrls.put("processing", configuration.getSolrProcessingHost());

        Client client = Client.create();
        int timeout = Integer.parseInt(configuration.getProperty("http.timeout", "10000"));
        client.setConnectTimeout(timeout);
        client.setReadTimeout(timeout);
        List<String> problems = new ArrayList<>();
        try {
            for (String configuredCore : configuredCores.split(",")) {
                String coreName = configuredCore.trim();
                if (coreName.isEmpty()) {
                    continue;
                }
                String coreUrl = coreUrls.get(coreName);
                if (coreUrl == null) {
                    problems.add("Unknown Solr core '" + coreName
                            + "' in solr.schema.check.cores (supported: " + String.join(", ", coreUrls.keySet()) + ")");
                    continue;
                }
                try {
                    SolrSchemaVerifier.SchemaCheckResult result =
                            SolrSchemaVerifier.verifyCore(client, coreName, coreUrl);
                    if (!result.isValid()) {
                        problems.add(coreName + " (" + coreUrl + "): "
                                + String.join("; ", result.getDifferences()));
                    }
                } catch (Exception e) {
                    problems.add(coreName + " (" + coreUrl + "): " + e.getMessage());
                }
            }
        } finally {
            client.destroy();
        }

        if (!problems.isEmpty()) {
            throw new ServletException("Solr required-field check failed; Kramerius will not start:\n - "
                    + String.join("\n - ", problems));
        }
        LOGGER.info("Required fields are present in configured Solr cores: " + configuredCores);
    }

    @Override
    public void init(ServletConfig config) throws ServletException {
        super.init(config);
    }

    @Override
    public void destroy() {
        super.destroy();

        if (this.lifecycleRegistry != null) {
            this.lifecycleRegistry.shutdownNotification();
        }
    }
}
