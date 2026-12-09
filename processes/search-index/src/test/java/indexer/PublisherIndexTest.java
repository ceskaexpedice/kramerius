package indexer;

import cz.kramerius.searchIndex.indexer.conversions.SolrInputBuilder;
import cz.kramerius.searchIndex.indexer.nodes.RepositoryNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PublisherIndexTest {

    @Test
    void indexesLegacyPublishers() throws Exception {
        assertPublishers("monograph", """
                <originInfo><publisher>legacy press</publisher></originInfo>
                """, List.of("legacy press"), List.of("Legacy press"));
    }

    @Test
    void indexesAgentsWithPublisherRole() throws Exception {
        assertPublishers("periodical", """
                <originInfo>
                    <agent>
                        <namePart>first press</namePart>
                        <role><roleTerm>publisher</roleTerm></role>
                    </agent>
                    <agent>
                        <namePart>printing works</namePart>
                        <role><roleTerm>manufacturer</roleTerm></role>
                    </agent>
                    <agent><namePart>unknown role</namePart></agent>
                </originInfo>
                <originInfo>
                    <agent>
                        <namePart>second press</namePart>
                        <role><roleTerm> publisher </roleTerm></role>
                    </agent>
                </originInfo>
                """, List.of("first press", "second press"), List.of("First press", "Second press"));
    }

    @Test
    void combinesBothFormsWithoutDuplicates() throws Exception {
        assertPublishers("monograph", """
                <originInfo>
                    <publisher>legacy press</publisher>
                    <agent>
                        <namePart>legacy press</namePart>
                        <role><roleTerm>publisher</roleTerm></role>
                    </agent>
                    <agent>
                        <namePart>another press</namePart>
                        <role><roleTerm>publisher</roleTerm></role>
                    </agent>
                </originInfo>
                """, List.of("legacy press", "another press"), List.of("Legacy press", "Another press"));
    }

    private void assertPublishers(String model, String originInfo, List<String> search, List<String> facet) throws Exception {
        String pid = "uuid:test-publisher";
        var foxml = new FoxmlBuilder().withPid(pid).withMods("<modsCollection><mods>" + originInfo + "</mods></modsCollection>").build();
        var node = new RepositoryNode(
                pid, model, null,
                pid, model, List.of(pid),
                pid, model, null,
                null, null, null, null,
                null, null, null,
                null, null,
                null, null, null, null,
                null, null, null, null
        );

        var fields = new SolrInputBuilder().processObjectFromRepository(null, foxml, null, node, null, null, null, false).getFieldsCopy();

        assertEquals(search, fields.get("publishers.search"));
        assertEquals(facet, fields.get("publishers.facet"));
    }
}
