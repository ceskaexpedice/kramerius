package org.kramerius.importmets;

import cz.incad.kramerius.utils.conf.KConfiguration;
import org.apache.commons.io.FileUtils;
import org.junit.Test;
import org.kramerius.importer.inventory.ScheduleStrategy;
import org.w3c.dom.Element;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.Assert.*;

public class MetsFoxmlSerializationTest {
    private static final Path INPUT = Path.of("src/test/resources/image-server-monograph").toAbsolutePath();
    private static final String FOXML = "info:fedora/fedora-system:def/foxml#";
    private static final String MODS = "http://www.loc.gov/mods/v3";
    private static final String XLINK = "http://www.w3.org/1999/xlink";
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
            assertModsRoundTrip(root);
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

    @Test
    public void serializesSourceWavWhenMasterAudioIsOmitted() throws Exception {
        Path work = Files.createTempDirectory("mets-source-wav-");
        var config = KConfiguration.getInstance().getConfiguration();
        var overrides = Map.of("convert.userAudio", false, "convert.useAudioServer", false,
                "convert.ignoreMissingFiles", true, "convert.audio", "encoded");
        Map<String, Object> originalSettings = new HashMap<>();
        boolean originalConvertOnly = MetsConvertor.CONVERT_ONLY;
        try {
            Path input = Files.createDirectory(work.resolve("input"));
            Path fixture = Path.of("src/test/resources/gramodesky");
            for (String filename : Set.of("info_1234567890.xml", "main_mets_1234567890.xml")) {
                Files.copy(fixture.resolve(filename), input.resolve(filename));
            }
            Path sourceWav = Files.createDirectory(input.resolve("source_audio")).resolve("sa_1234567890_0001.wav");
            var format = new AudioFormat(8000, 16, 1, true, false);
            try (var audio = new AudioInputStream(new ByteArrayInputStream(new byte[16]), format, 8)) {
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, sourceWav.toFile());
            }

            overrides.forEach((key, value) -> {
                originalSettings.put(key, config.getProperty(key));
                config.setProperty(key, value);
            });
            MetsConvertor.CONVERT_ONLY = true;
            Path output = Files.createDirectory(work.resolve("foxml"));
            new MetsConvertor().run(input.toString(), output.toString(), true, false, null, null, null, ScheduleStrategy.indexRoots);

            var factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            Path trackFile = output.resolve("620dca09-8eb6-4c89-a591-276c3c7340e3.xml");
            Element track = factory.newDocumentBuilder().parse(trackFile.toFile()).getDocumentElement();
            Element version = onlyChild(datastream(track, "WAV"), FOXML, "datastreamVersion");
            assertEquals("audio/wave", version.getAttribute("MIMETYPE"));
            byte[] embeddedWav = Base64.getMimeDecoder().decode(onlyChild(version, FOXML, "binaryContent").getTextContent());
            assertArrayEquals(Files.readAllBytes(sourceWav), embeddedWav);
        } finally {
            MetsConvertor.CONVERT_ONLY = originalConvertOnly;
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

    private static void assertModsRoundTrip(Element object) {
        Element mods = onlyChild(datastream(object, "BIBLIO_MODS"), MODS, "mods");
        assertEquals("3.8", mods.getAttribute("version"));
        Element origin = onlyChild(mods, MODS, "originInfo");
        Element publisher = onlyChild(origin, MODS, "publisher");
        assertEquals("[Th. Venta]", publisher.getTextContent());
        assertEquals("yes", publisher.getAttribute("supplied"));
        assertEquals("cze", publisher.getAttributeNS(XMLConstants.XML_NS_URI, "lang"));

        Element agent = onlyChild(origin, MODS, "agent");
        assertEquals("Tiskem a nákl. Th. Venty (dříve Jos. Neuberta)", onlyChild(agent, MODS, "namePart").getTextContent());
        assertEquals("publisher", onlyChild(onlyChild(agent, MODS, "role"), MODS, "roleTerm").getTextContent());
        assertEquals("yes", agent.getAttribute("supplied"));

        Element url = onlyChild(onlyChild(mods, MODS, "location"), MODS, "url");
        assertEquals("https://example.invalid/monograph", url.getTextContent());
        assertEquals("primary display", url.getAttribute("usage"));

        Element identifier = onlyChild(mods, MODS, "nameIdentifier");
        assertEquals("czenas", identifier.getAttribute("type"));
        Element name = (Element) identifier.getParentNode();
        assertEquals("personal", name.getAttribute("type"));
        assertEquals("simple", name.getAttributeNS(XLINK, "type"));
        assertEquals("https://example.invalid/author", name.getAttributeNS(XLINK, "href"));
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
