package org.kramerius.plugin;

import cz.inovatika.kramerius.services.SolrIndexCopyService;
import org.ceskaexpedice.processplatform.api.annotations.IsRequired;
import org.ceskaexpedice.processplatform.api.annotations.ParameterName;
import org.ceskaexpedice.processplatform.api.annotations.ProcessMethod;
import org.ceskaexpedice.processplatform.api.context.PluginContext;
import org.ceskaexpedice.processplatform.api.context.PluginContextHolder;

import java.io.IOException;

public class SolrProcessingIndexCopyStarter {
    @ProcessMethod
    public static void copyProcessingIndex(@ParameterName("destinationUrl") @IsRequired String destinationUrl,
                                           @ParameterName("batchSize") Integer batchSize,
                                           @ParameterName("verifyAfterCopy") Boolean verifyAfterCopy) throws IOException {
        PluginContext context = PluginContextHolder.getContext();
        if (context != null) {
            context.updateProcessName("Copy Solr processing index to " + destinationUrl);
        }
        SolrIndexCopyService.copyProcessingIndex(destinationUrl, batchSize, verifyAfterCopy);
    }
}
