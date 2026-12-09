package org.kramerius.importmets;

import cz.incad.kramerius.utils.conf.KConfiguration;
import org.apache.commons.io.FileUtils;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.kramerius.importer.inventory.ScheduleStrategy;
import org.kramerius.importmets.convertor.MetsCollectionUnitConvertor;
import org.kramerius.importmets.convertor.MetsElectronicConvertor;
import org.kramerius.importmets.convertor.MetsMonographConvertor;
import org.kramerius.importmets.convertor.MetsPeriodicalConvertor;
import org.kramerius.importmets.convertor.MetsSoundConvertor;
import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.ServiceException;
import org.kramerius.mets.DivType;
import org.kramerius.mets.MdSecType;
import org.kramerius.mets.Mets;
import org.kramerius.mets.StructMapType;

import javax.xml.bind.JAXBContext;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import static org.junit.Assert.*;

public class MetsStructureTest {
    private static final String FOXML = "info:fedora/fedora-system:def/foxml#";
    private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    private static final String KRAMERIUS_RELATIONS = "http://www.nsdl.org/ontologies/relationships#";
    private static final String FEDORA = "info:fedora/";
    private static final Path RESOURCES = Path.of("src/test/resources");

    @Test
    public void routesRecognizedPackagesAndRejectsMixedMaps() throws Exception {
        var unmarshaller = JAXBContext.newInstance(Mets.class).createUnmarshaller();
        Map<String, Class<?>> routes = Map.of(
                "monografie", MetsMonographConvertor.class,
                "vicesvazek", MetsMonographConvertor.class,
                "periodika", MetsPeriodicalConvertor.class,
                "image-server-monograph", MetsMonographConvertor.class,
                "e-monografie", MetsElectronicConvertor.class,
                "e-periodika", MetsElectronicConvertor.class,
                "gramodesky", MetsSoundConvertor.class,
                "fonograficke_valecky", MetsSoundConvertor.class,
                "mets", MetsPeriodicalConvertor.class,
                "vystrizky", MetsCollectionUnitConvertor.class);
        for (var entry : routes.entrySet()) {
            Mets mets;
            try (var files = Files.list(RESOURCES.resolve(entry.getKey()))) {
                Path metsFile = files.filter(path -> {
                    String name = path.getFileName().toString();
                    return (name.startsWith("mets") || name.startsWith("main_mets")) && name.endsWith(".xml");
                }).findFirst().orElseThrow();
                mets = (Mets) unmarshaller.unmarshal(metsFile.toFile());
            }
            assertEquals(entry.getKey(), entry.getValue(),
                    MetsConvertor.selectConvertor(mets, new ConvertorConfig(), unmarshaller).getClass());

            mets.getStructMap().add(new StructMapType());
            assertUnsupported(mets, "untyped");
        }
    }

    @Test
    public void rejectsUnknownLogicalRoot() {
        Mets mets = new Mets();
        StructMapType map = new StructMapType();
        map.setTYPE("LOGICAL");
        DivType root = new DivType();
        root.setTYPE("UNSUPPORTED_ROOT");
        map.setDiv(root);
        mets.getStructMap().add(map);
        assertUnsupported(mets, "UNSUPPORTED_ROOT");
    }

    @Test
    public void routesStandaloneLegacyRoots() {
        Map<String, Class<?>> routes = Map.of(
                "VOLUME", MetsMonographConvertor.class,
                "CHAPTER", MetsMonographConvertor.class,
                "PERIODICAL_VOLUME", MetsPeriodicalConvertor.class,
                "ISSUE", MetsPeriodicalConvertor.class,
                "SOUNDRECORDING", MetsSoundConvertor.class,
                "SOUNDPART", MetsSoundConvertor.class);
        for (var entry : routes.entrySet()) {
            DivType root = new DivType();
            root.setTYPE(entry.getKey());
            root.getDMDID().add(new MdSecType());
            Mets mets = new Mets();
            StructMapType map = new StructMapType();
            map.setTYPE("LOGICAL");
            map.setDiv(root);
            mets.getStructMap().add(map);
            assertEquals(entry.getKey(), entry.getValue(), MetsConvertor.selectConvertor(mets, new ConvertorConfig(), null).getClass());
        }
    }

    @Test
    public void routesElectronicDocumentWrapperAndRejectsMultipleChildren() {
        DivType wrapper = new DivType();
        wrapper.setTYPE("DOCUMENT");
        DivType volume = new DivType();
        volume.setTYPE("VOLUME");
        volume.getDMDID().add(new MdSecType());
        wrapper.getDiv().add(volume);
        DivType document = new DivType();
        document.setTYPE("DOCUMENT");
        volume.getDiv().add(document);
        DivType file = new DivType();
        file.setTYPE("FILE");
        document.getDiv().add(file);
        Mets mets = new Mets();
        StructMapType map = new StructMapType();
        map.setDiv(wrapper);
        mets.getStructMap().add(map);
        assertEquals(MetsElectronicConvertor.class, MetsConvertor.selectConvertor(mets, new ConvertorConfig(), null).getClass());

        DivType secondFile = new DivType();
        secondFile.setTYPE("FILE");
        document.getDiv().add(secondFile);
        assertUnsupported(mets, "one FILE child per DOCUMENT");
    }

    private static void assertUnsupported(Mets mets, String detail) {
        try {
            MetsConvertor.selectConvertor(mets, new ConvertorConfig(), null);
            fail("Expected an unsupported METS structure error");
        } catch (ServiceException e) {
            assertTrue(e.getMessage(), e.getMessage().startsWith("Unsupported METS structure"));
            assertTrue(e.getMessage(), e.getMessage().contains(detail));
        }
    }

    @Test
    public void scannedMonograph() throws Exception {
        assertStructure("monografie", "scanned-monograph");
    }

    @Test
    public void scannedPeriodical() throws Exception {
        assertStructure("periodika", "scanned-periodical");
    }

    @Test
    public void multivolumeMonograph() throws Exception {
        assertStructure("vicesvazek", "multivolume-monograph");
    }

    @Test
    public void multivolumeMap() throws Exception {
        assertStructure("multivolume-map", "multivolume-map");
    }

    @Test
    public void multivolumeSheetMusic() throws Exception {
        assertStructure("multivolume-sheetmusic", "multivolume-sheetmusic");
    }

    @Test
    public void multivolumeGraphic() throws Exception {
        assertStructure("multivolume-graphic", "multivolume-graphic");
    }

    @Test
    public void electronicMonograph() throws Exception {
        assertStructure("e-monografie", "electronic-monograph");
    }

    @Test
    public void electronicPeriodical() throws Exception {
        assertStructure("e-periodika", "electronic-periodical");
    }

    @Test
    public void electronicPeriodicalWithPdfSupplements() throws Exception {
        assertStructure("electronic-periodical-supplements", "electronic-periodical-supplements");
    }

    @Test
    public void electronicPeriodicalKeepsVolumeWhenIssuePdfIsMissing() throws Exception {
        assertStructure("electronic-periodical-supplements", "electronic-periodical-supplements-missing-pdf", "original/oc_hka001-00158c_issue_0001.pdf");
    }

    @Test
    public void gramophoneRecords() throws Exception {
        assertStructure("gramodesky", "gramophone-records");
    }

    @Test
    public void phonographCylinders() throws Exception {
        assertStructure("fonograficke_valecky", "phonograph-cylinders");
    }

    @Test
    public void representativePageAndSupplement() throws Exception {
        assertStructure("representative-page", "representative-page");
    }

    @Test
    public void soundPackageAbe370_0000cd() throws Exception {
        assertStructure("sound-abe370-0000cd", "sound-abe370-0000cd");
    }

    @Test
    public void soundPackageAbe370_0000bu() throws Exception {
        assertStructure("sound-abe370-0000bu", "sound-abe370-0000bu");
    }

    @Test
    public void soundPackageAbe370_00034fWithSupplement() throws Exception {
        assertStructure("sound-abe370-00034f", "sound-abe370-00034f");
    }

    @Test
    public void rejectsPhysicalOnlyPackage() throws Exception {
        var unmarshaller = JAXBContext.newInstance(Mets.class).createUnmarshaller();
        Mets mets = (Mets) unmarshaller.unmarshal(RESOURCES.resolve("mets/metsDoc.xml").toFile());
        mets.getStructMap().removeIf(map -> "LOGICAL".equals(map.getTYPE()));
        mets.setStructLink(null);
        assertUnsupported(mets, "missing LOGICAL map");
    }

    @Test
    public void clippings() throws Exception {
        assertStructure("vystrizky", "clippings");
    }

    @Test
    public void clippingsWithDirectory() throws Exception {
        assertStructure("vystrizky-directory", "clippings-with-directory");
    }

    private static void assertStructure(String fixture, String baseline) throws Exception {
        assertStructure(fixture, baseline, null);
    }

    private static void assertStructure(String fixture, String baseline, String missingFile) throws Exception {
        String actual = convertFixture(fixture, missingFile);
        String filename = baseline + ".txt";
        String capture = System.getProperty("mets.baseline.output");
        if (capture != null) {
            Files.writeString(Files.createDirectories(Path.of(capture)).resolve(filename), actual);
        } else {
            Path expected = RESOURCES.resolve("structure-baselines").resolve(filename);
            assertTrue("Missing baseline " + expected, Files.isRegularFile(expected));
            assertEquals(baseline, String.join("\n", Files.readAllLines(expected)) + "\n", actual);
        }
    }

    private static String convertFixture(String fixture, String missingFile) throws Exception {
        Path work = Files.createTempDirectory("mets-" + fixture + "-");
        var config = KConfiguration.getInstance().getConfiguration();
        boolean originalIgnoreMissing = config.getBoolean("convert.ignoreMissingFiles", false);
        boolean originalConvertOnly = MetsConvertor.CONVERT_ONLY;
        try {
            Path input = Files.createDirectory(work.resolve("input"));
            try (var files = Files.list(RESOURCES.resolve(fixture))) {
                for (Path xml : files.filter(path -> path.getFileName().toString().endsWith(".xml")).toList()) {
                    Files.copy(xml, input.resolve(xml.getFileName()));
                }
            }
            Path output = Files.createDirectory(work.resolve("output"));
            config.setProperty("convert.ignoreMissingFiles", missingFile == null);
            MetsConvertor.CONVERT_ONLY = true;
            try {
                new MetsConvertor().run(input.toString(), output.toString(), true, false, null, null, null, ScheduleStrategy.indexRoots);
                assertNull("Expected conversion to fail for missing file", missingFile);
            } catch (ServiceException e) {
                if (missingFile == null || !e.getMessage().contains("Referenced file not found: " + missingFile)) {
                    throw e;
                }
            }
            return snapshot(readObjects(output));
        } finally {
            MetsConvertor.CONVERT_ONLY = originalConvertOnly;
            config.setProperty("convert.ignoreMissingFiles", originalIgnoreMissing);
            FileUtils.deleteDirectory(work.toFile());
        }
    }

    private static Map<String, List<Relation>> readObjects(Path output) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        var parser = factory.newDocumentBuilder();
        Map<String, List<Relation>> objects = new TreeMap<>();
        try (var paths = Files.walk(output)) {
            for (Path file : paths.filter(Files::isRegularFile).filter(path -> path.toString().endsWith(".xml")).toList()) {
                Element object = parser.parse(file.toFile()).getDocumentElement();
                assertEquals(FOXML, object.getNamespaceURI());
                assertEquals("digitalObject", object.getLocalName());
                String pid = object.getAttribute("PID");
                assertTrue("Missing PID in " + file, !pid.isEmpty());
                assertEquals(pid.substring(pid.lastIndexOf(':') + 1) + ".xml", file.getFileName().toString());

                var streams = object.getElementsByTagNameNS(FOXML, "datastream");
                Element relsExt = null;
                for (int i = 0; i < streams.getLength(); i++) {
                    Element stream = (Element) streams.item(i);
                    if ("RELS-EXT".equals(stream.getAttribute("ID"))) {
                        assertNull("Multiple RELS-EXT streams for " + pid, relsExt);
                        relsExt = stream;
                    }
                }
                assertNotNull("Missing RELS-EXT for " + pid, relsExt);
                var descriptions = relsExt.getElementsByTagNameNS(RDF, "Description");
                assertEquals("RDF description count for " + pid, 1, descriptions.getLength());
                Element description = (Element) descriptions.item(0);
                assertEquals(FEDORA + pid, description.getAttributeNS(RDF, "about"));

                List<Relation> relations = new ArrayList<>();
                for (Node node = description.getFirstChild(); node != null; node = node.getNextSibling()) {
                    if (node instanceof Element element) {
                        if (KRAMERIUS_RELATIONS.equals(element.getNamespaceURI()) && "tiles-url".equals(element.getLocalName())) {
                            continue; // Image-server output is covered by MetsFoxmlSerializationTest.
                        }
                        boolean resource = element.hasAttributeNS(RDF, "resource");
                        String value = resource ? element.getAttributeNS(RDF, "resource") : element.getTextContent();
                        relations.add(new Relation(element.getNamespaceURI(), element.getLocalName(), resource, value));
                    }
                }
                assertNull("Duplicate FOXML PID " + pid, objects.put(pid, relations));
            }
        }
        assertFalse("Conversion produced no FOXML", objects.isEmpty());
        return objects;
    }

    private static String snapshot(Map<String, List<Relation>> objects) {
        String mac = KConfiguration.getInstance().getConfiguration().getString("uuid.mac");
        long generatedNode = Long.parseLong(mac.replace(":", "").replace("-", ""), 16);
        Map<String, String> aliases = new HashMap<>();
        var pending = new ArrayDeque<String>();
        for (String pid : objects.keySet()) {
            if (!isGenerated(pid, generatedNode)) {
                pending.add(pid);
            }
        }

        // Stable PIDs and ordered relations determine aliases independently of UUID creation order.
        while (!pending.isEmpty()) {
            String pid = pending.remove();
            for (Relation relation : objects.get(pid)) {
                String target = relation.target();
                if (target != null && objects.containsKey(target) && !aliases.containsKey(target)
                        && isGenerated(target, generatedNode)) {
                    aliases.put(target, "generated-" + (aliases.size() + 1));
                    pending.add(target);
                }
            }
        }

        // Standalone generated objects have no incoming link to establish their order.
        List<String> unlinked = objects.keySet().stream()
                .filter(pid -> isGenerated(pid, generatedNode) && !aliases.containsKey(pid)).toList();
        Map<String, String> standaloneRows = new HashMap<>();
        for (String pid : unlinked) {
            for (Relation relation : objects.get(pid)) {
                String target = relation.target();
                assertFalse("Generated component needs a stable anchor: " + pid,
                        target != null && !pid.equals(target) && unlinked.contains(target));
            }
            Map<String, String> local = new HashMap<>(aliases);
            local.put(pid, "self");
            standaloneRows.put(pid, row(pid, objects.get(pid), local));
        }
        unlinked.stream().sorted(Comparator.comparing(standaloneRows::get))
                .forEach(pid -> aliases.put(pid, "generated-" + (aliases.size() + 1)));

        return String.join("\n", objects.entrySet().stream()
                .map(entry -> row(entry.getKey(), entry.getValue(), aliases)).sorted().toList()) + "\n";
    }

    private static boolean isGenerated(String pid, long generatedNode) {
        if (!pid.startsWith("uuid:") || pid.length() != 41) {
            return false;
        }
        try {
            UUID uuid = UUID.fromString(pid.substring("uuid:".length()));
            return uuid.version() == 1 && uuid.node() == generatedNode;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static String row(String pid, List<Relation> relations, Map<String, String> aliases) {
        StringBuilder line = new StringBuilder(aliases.getOrDefault(pid, pid));
        for (Relation relation : relations) {
            String value = relation.value();
            String target = relation.target();
            if (target != null && aliases.containsKey(target)) {
                value = FEDORA + aliases.get(target);
            } else if (!relation.resource() && "itemID".equals(relation.name())) {
                value = aliases.getOrDefault(value, value);
            }
            line.append('\t').append(relation.predicate()).append(relation.resource() ? " -> " : " = ").append(value);
        }
        return line.toString();
    }

    private record Relation(String namespace, String name, boolean resource, String value) {
        String target() {
            return resource && value.startsWith(FEDORA) ? value.substring(FEDORA.length()) : null;
        }

        String predicate() {
            return switch (namespace) {
                case "info:fedora/fedora-system:def/model#" -> "model:" + name;
                case "http://www.openarchives.org/OAI/2.0/" -> "oai:" + name;
                case KRAMERIUS_RELATIONS -> "kramerius:" + name;
                default -> "{" + namespace + "}" + name;
            };
        }
    }
}
