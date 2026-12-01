package org.kramerius.importmets;

import cz.incad.kramerius.utils.conf.KConfiguration;
import org.apache.commons.io.FileUtils;
import org.junit.Test;
import org.kramerius.importer.inventory.ScheduleStrategy;
import org.w3c.dom.Element;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class MetsFoxmlSerializationTest {
    private static final Path INPUT = Path.of("src/test/resources/image-server-monograph").toAbsolutePath();
    private static final String FOXML = "info:fedora/fedora-system:def/foxml#";
    private static final String RELATIONS = "http://www.nsdl.org/ontologies/relationships#";
    private static final String RDF = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    private static final String ROOT_ID = "75faba8d-c629-11f0-8950-12e8557df20e";
    private static final String PAGE_ID = "02db9be9-7074-11f1-b41e-d6a2fa380025";
    private static final String IMAGE_PATH = "/image-server-test/page.jpg";
    private static final String IMAGES_URL = "https://images.example.invalid/images";
    private static final String TILES_URL = "https://images.example.invalid/tiles";
    private static final String FULL_SUFFIX = "?WID=999999&CVT=jpeg";
    private static final String THUMB_SUFFIX = "?HEI=128&CVT=jpeg";
    private static final String PREVIEW_SUFFIX = "?HEI=700&CVT=jpeg";

    @Test
    public void serializesMonographAndPageWithExternalImageStreams() throws Exception {
        Path work = Files.createTempDirectory("mets-foxml-");
        Path imageServer = work.resolve("image-server");
        var config = KConfiguration.getInstance().getConfiguration();
        var overrides = Map.of(
                "convert.imageServerDirectory", imageServer.toString(),
                "convert.imageServerImagesURLPrefix", IMAGES_URL,
                "convert.imageServerTilesURLPrefix", TILES_URL,
                "convert.imageServerSuffix.big", FULL_SUFFIX,
                "convert.imageServerSuffix.thumb", THUMB_SUFFIX,
                "convert.imageServerSuffix.preview", PREVIEW_SUFFIX,
                "convert.imageServerSuffix.tiles", "?format=zoomify",
                "convert.imageServerDirectorySubfolders", "false",
                "convert.generatePreview", "true",
                "convert.ignoreMissingFiles", "false");
        Map<String, Object> originalSettings = new HashMap<>();
        boolean originalConvertOnly = MetsConvertor.CONVERT_ONLY;
        String originalImageServer = System.getProperty("convert.useImageServer");
        try {
            overrides.forEach((key, value) -> {
                originalSettings.put(key, config.getProperty(key));
                config.setProperty(key, value);
            });
            System.setProperty("convert.useImageServer", "true");
            MetsConvertor.CONVERT_ONLY = true;
            Path output = Files.createDirectory(work.resolve("foxml"));
            new MetsConvertor().run(INPUT.toString(), output.toString(), true, false, null, null, null, ScheduleStrategy.indexRoots);

            try (var files = Files.list(output)) {
                assertEquals(Set.of(ROOT_ID + ".xml", PAGE_ID + ".xml"),
                        files.map(path -> path.getFileName().toString()).collect(Collectors.toSet()));
            }
            Element root = assertFoxml(output, ROOT_ID);
            assertEquals("info:fedora/uuid:" + PAGE_ID,
                    onlyChild(datastream(root, "RELS-EXT"), RELATIONS, "hasPage").getAttributeNS(RDF, "resource"));
            assertFoxml(output, PAGE_ID);

            Path copiedImage = imageServer.resolve("image-server-test/page.jpg");
            assertEquals("Image-server copy differs from the original", -1L, Files.mismatch(INPUT.resolve("usercopy/page.jpg"), copiedImage));
        } finally {
            MetsConvertor.CONVERT_ONLY = originalConvertOnly;
            if (originalImageServer == null) {
                System.clearProperty("convert.useImageServer");
            } else {
                System.setProperty("convert.useImageServer", originalImageServer);
            }
            originalSettings.forEach((key, value) -> {
                if (value == null) {
                    config.clearProperty(key);
                } else {
                    config.setProperty(key, value);
                }
            });
            FileUtils.deleteDirectory(work.toFile());
        }
    }

    private static Element assertFoxml(Path output, String uuid) throws Exception {
        var factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Element object = factory.newDocumentBuilder().parse(output.resolve(uuid + ".xml").toFile()).getDocumentElement();
        assertEquals(FOXML, object.getNamespaceURI());
        assertEquals("digitalObject", object.getLocalName());
        assertEquals("uuid:" + uuid, object.getAttribute("PID"));
        assertEquals(0, object.getElementsByTagNameNS(FOXML, "binaryContent").getLength());

        onlyChild(datastream(object, "DC"), FOXML, "xmlContent");
        onlyChild(datastream(object, "BIBLIO_MODS"), FOXML, "xmlContent");
        Element relsExt = datastream(object, "RELS-EXT");
        assertEquals("info:fedora/uuid:" + uuid, onlyChild(relsExt, RDF, "Description").getAttributeNS(RDF, "about"));
        assertEquals(TILES_URL + IMAGE_PATH + "?format=zoomify", onlyChild(relsExt, RELATIONS, "tiles-url").getTextContent());

        assertExternalImage(object, "IMG_FULL", IMAGE_PATH + FULL_SUFFIX);
        assertExternalImage(object, "IMG_THUMB", IMAGE_PATH + THUMB_SUFFIX);
        assertExternalImage(object, "IMG_PREVIEW", IMAGE_PATH + PREVIEW_SUFFIX);
        return object;
    }

    private static void assertExternalImage(Element object, String id, String path) {
        Element stream = datastream(object, id);
        assertEquals(id, "E", stream.getAttribute("CONTROL_GROUP"));
        assertEquals(id, "image/jpeg", onlyChild(stream, FOXML, "datastreamVersion").getAttribute("MIMETYPE"));
        Element location = onlyChild(stream, FOXML, "contentLocation");
        assertEquals(id, "URL", location.getAttribute("TYPE"));
        assertEquals(id, IMAGES_URL + path, location.getAttribute("REF"));
    }

    private static Element datastream(Element object, String id) {
        var streams = object.getElementsByTagNameNS(FOXML, "datastream");
        for (int i = 0; i < streams.getLength(); i++) {
            Element stream = (Element) streams.item(i);
            if (id.equals(stream.getAttribute("ID"))) {
                return stream;
            }
        }
        throw new AssertionError("Missing datastream " + id + " for " + object.getAttribute("PID"));
    }

    private static Element onlyChild(Element parent, String namespace, String name) {
        var elements = parent.getElementsByTagNameNS(namespace, name);
        assertEquals(name, 1, elements.getLength());
        return (Element) elements.item(0);
    }
}
