package indexer;

import cz.kramerius.searchIndex.indexer.conversions.SolrInputBuilder;
import cz.kramerius.searchIndex.indexer.nodes.RepositoryNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ClippingsIndexTest {

    @Test
    void collectionAndDirectoryLinksDoNotCountAsMonographVolumes() throws Exception {
        var collection = index("unitcollection", "unitcollection", "<hasUnit resource=\"info:fedora/uuid:unit\"/>");
        assertEquals(List.of("unitcollection"), collection.get("model"));
        assertFalse(collection.containsKey("count_monograph_unit"));

        var collectionWithDirectory = index("unitcollection", "unitcollection", "<hasUnit resource=\"info:fedora/uuid:directory\"/>");
        assertFalse(collectionWithDirectory.containsKey("count_monograph_unit"));

        var directory = index("directory", "unitcollection/directory", "<hasUnit resource=\"info:fedora/uuid:unit\"/>");
        assertEquals(List.of("directory"), directory.get("model"));
        assertEquals(List.of("unitcollection/directory"), directory.get("own_model_path"));
        assertFalse(directory.containsKey("count_monograph_unit"));
    }

    @Test
    void clippingUnitKeepsItsModelPathAndPageCount() throws Exception {
        for (String parentPath : List.of("unitcollection", "unitcollection/directory")) {
            String path = parentPath + "/unit";
            var unit = index("unit", path, """
                    <hasPage resource="info:fedora/uuid:page-one"/>
                    <hasPage resource="info:fedora/uuid:page-two"/>
                    """);
            assertEquals(List.of("unit"), unit.get("model"));
            assertEquals(List.of("unitcollection"), unit.get("root.model"));
            assertEquals(List.of(path), unit.get("own_model_path"));
            assertEquals(List.of("2"), unit.get("count_page"));
            assertFalse(unit.containsKey("count_monograph_unit"));
        }
    }

    @Test
    void monographFamiliesStillCountTheirVolumes() throws Exception {
        for (String model : List.of("monograph", "map", "sheetmusic", "graphic")) {
            var title = index(model, model, """
                    <hasUnit resource="info:fedora/uuid:volume-one"/>
                    <hasUnit resource="info:fedora/uuid:volume-two"/>
                    """);
            assertEquals(List.of("2"), title.get("count_monograph_unit"), model);
        }
    }

    private Map<String, List<String>> index(String model, String path, String relations) throws Exception {
        String pid = "uuid:" + model;
        String rootModel = path.split("/")[0];
        String rootPid = "uuid:" + rootModel;
        var foxml = new FoxmlBuilder()
                .withPid(pid)
                .withMods("<modsCollection><mods><titleInfo><title>Test</title></titleInfo></mods></modsCollection>")
                .withRelsExt("<RDF><Description about=\"info:fedora/" + pid + "\">" + relations + "</Description></RDF>")
                .build();
        var node = new RepositoryNode(
                pid, model, null,
                rootPid.equals(pid) ? pid : rootPid + "/" + pid, path, List.of(),
                rootPid, rootModel, null,
                null, null, null, null,
                null, null, null,
                null, null,
                null, null, null, null,
                null, null, null, null
        );
        return new SolrInputBuilder().processObjectFromRepository(null, foxml, null, node, null, null, null, false).getFieldsCopy();
    }
}
