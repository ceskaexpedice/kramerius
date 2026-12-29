package indexer;

import cz.kramerius.searchIndex.indexer.conversions.SolrInputBuilder;
import cz.kramerius.searchIndex.indexer.nodes.RepositoryNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GenreIndexTest {

    @Test
    void excludesSoundCollectionFromGenreFacet() throws Exception {
        String pid = "uuid:test-sound-collection";
        var foxml = new FoxmlBuilder().withPid(pid).withMods("""
                <modsCollection><mods>
                    <genre>sound collection</genre>
                    <genre authority="czenas">opera</genre>
                </mods></modsCollection>
                """).build();
        var node = new RepositoryNode(
                pid, "soundrecording", null,
                pid, "soundrecording", List.of(pid),
                pid, "soundrecording", null,
                null, null, null, null,
                null, null, null,
                null, null,
                null, null, null, null,
                null, null, null, null
        );

        var fields = new SolrInputBuilder().processObjectFromRepository(null, foxml, null, node, null, null, null, false).getFieldsCopy();

        assertEquals(List.of("Opera"), fields.get("genres.facet"));
        assertEquals(List.of("opera"), fields.get("genres.search"));
    }
}
