package indexer;

import cz.kramerius.searchIndex.indexer.conversions.SolrInputBuilder;
import cz.kramerius.searchIndex.indexer.nodes.RepositoryNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PeriodicalNumberIndexTest {

    private static final String PRIMARY = "<titleInfo><partNumber>18</partNumber></titleInfo>";
    private static final String ALTERNATIVE = "<titleInfo type=\"alternative\"><partNumber>6</partNumber></titleInfo>";

    @Test
    void displaysPrimaryAndAlternativeNumbers() throws Exception {
        assertPeriodicalNumbers(PRIMARY + ALTERNATIVE, "18 (6)", "18");
    }

    @Test
    void prefersUntypedNumberEvenWhenAlternativeComesFirst() throws Exception {
        assertPeriodicalNumbers(ALTERNATIVE + PRIMARY, "18 (6)", "18");
    }

    @Test
    void preservesNumberingAlreadyCombinedInOnePartNumber() throws Exception {
        assertPeriodicalNumbers("<titleInfo><partNumber>6 (18)</partNumber></titleInfo>", "6 (18)", "6");
    }

    @Test
    void retainsLegacyNumberingFallbacks() throws Exception {
        assertPeriodicalNumbers(ALTERNATIVE, "6", "6");
        assertNumber("periodicalitem", "<part type=\"issue\"><detail><number>7</number></detail></part>", "7", "7");
        assertNumber("periodicalvolume", "<part><detail type=\"volume\"><number>49</number></detail></part>", "49", "49");
    }

    private static void assertPeriodicalNumbers(String mods, String display, String sort) throws Exception {
        for (String model : List.of("periodicalitem", "periodicalvolume")) {
            assertNumber(model, mods, display, sort);
        }
    }

    private static void assertNumber(String model, String mods, String display, String sort) throws Exception {
        String pid = "uuid:test-periodical-number";
        var foxml = new FoxmlBuilder().withPid(pid).withMods("<modsCollection><mods>" + mods + "</mods></modsCollection>").build();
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

        assertEquals(List.of(sort), fields.get("part.number.sort"), model);
        assertEquals(List.of(display), fields.get("part.number.str"), model);
    }
}
