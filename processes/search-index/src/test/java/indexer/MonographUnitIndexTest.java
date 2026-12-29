package indexer;

import cz.kramerius.searchIndex.indexer.conversions.SolrInputBuilder;
import cz.kramerius.searchIndex.indexer.nodes.RepositoryNode;
import org.dom4j.Document;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MonographUnitIndexTest {

    @Test
    void indexesVolumeNumbersForAllMonographFamilies() throws Exception {
        String pid = "uuid:test-volume";
        Document foxml = new FoxmlBuilder()
                .withPid(pid)
                .withMods("<modsCollection><mods><titleInfo><title>Test</title><partNumber>12a</partNumber></titleInfo></mods></modsCollection>")
                .withRelsExt("<RDF><Description about=\"info:fedora/" + pid + "\"/></RDF>")
                .build();
        var builder = new SolrInputBuilder();
        for (String model : List.of("monographunit", "mapunit", "sheetmusicunit", "graphicunit")) {
            RepositoryNode node = new RepositoryNode(
                    pid, model, null,
                    pid, model, List.of(pid),
                    pid, model, null,
                    null, null, null, null,
                    null, null, null,
                    null, null,
                    null, null, null, null,
                    null, null, null, null
            );
            var fields = builder.processObjectFromRepository(null, foxml, null, node, null, null, null, false).getFieldsCopy();
            assertEquals(List.of(model), fields.get("model"), model);
            assertEquals(List.of("12a"), fields.get("part.number.str"), model);
            assertEquals(List.of("12"), fields.get("part.number.sort"), model);
        }
    }
}
