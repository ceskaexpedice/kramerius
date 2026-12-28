package org.kramerius.genpdf.alto;

import org.ceskaexpedice.processplatform.api.AbstractPluginSpi;

import java.util.Set;

public class AltoTextOnlySPI extends AbstractPluginSpi {
    @Override
    public String getMainClass() {
        return GenerateAltoTextOnlyProcess.class.getName();
    }

    @Override
    public Set<String> getScheduledProfiles() {
        return Set.of();
    }
}
