package cz.incad.kramerius.rest.apiNew.client.v70;

import com.google.inject.Inject;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.Instances;
import cz.incad.kramerius.rest.apiNew.client.v70.libs.OneInstance;
import org.json.JSONArray;
import org.json.JSONObject;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.Produces;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

/** Client-visible status of configured CDK sources. */
@Path("/client/v7.0/sources")
public class SourcesResource {

    @Inject
    private Instances instances;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response getSources() {
        JSONArray sources = new JSONArray();
        for (OneInstance instance : instances.allInstances()) {
            JSONObject source = new JSONObject();
            source.put("acronym", instance.getName());
            source.put("enabled", instance.isConnected());
            sources.put(source);
        }

        return Response.ok(new JSONObject().put("sources", sources).toString())
                .type(MediaType.APPLICATION_JSON_TYPE)
                .build();
    }
}
