package cz.inovatika.kramerius.services.workers.copy.simple;

import cz.inovatika.kramerius.services.config.MigrationConfig;
import cz.inovatika.kramerius.services.utils.SolrUtils;
import cz.inovatika.kramerius.services.workers.MigrationIndexFeederFinisher;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;

import java.util.logging.Level;
import java.util.logging.Logger;

public class SimpleCopySolrFinisher extends MigrationIndexFeederFinisher {

    public static final Logger LOGGER = Logger.getLogger(SimpleCopySolrFinisher.class.getName());
    private volatile Exception crawlFailure;

    public SimpleCopySolrFinisher(MigrationConfig config, CloseableHttpClient client) {
        super(config, client);
    }

    @Override
    public void exceptionDuringCrawl(Exception ex) {
        if (crawlFailure == null) {
            crawlFailure = ex;
        }
    }

    @Override
    public void finish() {
        if (crawlFailure != null) {
            LOGGER.log(Level.WARNING, "Skipping Solr commit because copy failed", crawlFailure);
            return;
        }
        LOGGER.info("Copy finished");
        SolrUtils.commitApache(this.client, this.migrationConfig.getFeederConfig().getDestinationConfig().getDestinationUrl());
    }
}
