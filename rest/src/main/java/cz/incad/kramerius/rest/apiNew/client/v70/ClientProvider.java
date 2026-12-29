package cz.incad.kramerius.rest.apiNew.client.v70;

import jakarta.inject.Provider;
import jakarta.ws.rs.client.Client;
import jakarta.ws.rs.client.ClientBuilder;

public class ClientProvider implements Provider<Client> {

    private Client client;

    @Override
    public Client get() {
        if (client == null) {
            synchronized (this) {
                if (client == null) {
                    DefaultClientConfig config = new DefaultClientConfig();
                    config.getProperties().put(ClientConfig.PROPERTY_FOLLOW_REDIRECTS, true);
                    client = Client.create(config);
                }
            }
        }
        return client;
    }

    public void destroy() {
        synchronized (this) {
            if (client != null) {
                client.destroy();
                client = null;
            }
        }
    }
}
