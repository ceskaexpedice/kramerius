package org.kramerius.plugin;

import com.google.inject.Guice;
import com.google.inject.Injector;
import cz.incad.kramerius.fedora.RepoModule;
import cz.incad.kramerius.fedora.RepoSecureModule;
import cz.incad.kramerius.security.SecuredAkubraRepository;
import cz.incad.kramerius.solr.SolrModule;
import cz.incad.kramerius.statistics.NullStatisticsModule;
import cz.incad.kramerius.utils.conf.KConfiguration;
import org.ceskaexpedice.akubra.AkubraRepository;
import org.ceskaexpedice.akubra.processingindex.OwnedAndFosteredChildren;
import org.ceskaexpedice.akubra.processingindex.OwnedAndFosteredParents;
import org.ceskaexpedice.akubra.processingindex.ProcessingIndexItem;
import org.ceskaexpedice.akubra.RepositoryNamespaces;
import org.ceskaexpedice.processplatform.api.annotations.IsRequired;
import org.ceskaexpedice.processplatform.api.annotations.ParameterName;
import org.ceskaexpedice.processplatform.api.annotations.ProcessMethod;
import org.ceskaexpedice.processplatform.api.context.PluginContext;
import org.ceskaexpedice.processplatform.api.context.PluginContextHolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.transform.TransformerException;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import java.util.logging.Logger;

public class ExportFoxmlStarter {
    private static final Logger LOG = Logger.getLogger(ExportFoxmlStarter.class.getName());
    private static final String FOXML_NS = "info:fedora/fedora-system:def/foxml#";
    private static final String PUBLISHED_EXPORTS_DIRECTORY = "foxml-published";

    @ProcessMethod
    public static void exportMain(@ParameterName("pid") @IsRequired String pid,
                                  @ParameterName("fullParents") Boolean fullParents,
                                  @ParameterName("publishDownload") Boolean publishDownload) throws Exception {
        PluginContext pluginContext = PluginContextHolder.getContext();
        if (pluginContext != null) {
            pluginContext.updateProcessName("Export FOXML pro PID " + pid
                    + (Boolean.TRUE.equals(publishDownload) ? " (včetně ZIPu)" : ""));
        }
        Injector injector = Guice.createInjector(new SolrModule(), new RepoModule(),  new NullStatisticsModule());
        AkubraRepository repository = injector.getInstance(AkubraRepository.class);
        try {
            if (!repository.exists(pid)) {
                throw new IllegalArgumentException("Objekt s PID " + pid + " nebyl nalezen; export FOXML nelze provést.");
            }
            String root = pid;
            while (true) {
                OwnedAndFosteredParents parents = repository.pi().getOwnedAndFosteredParents(root);
                if (parents == null || parents.own() == null) break;
                root = parents.own().source();
            }
            LinkedHashSet<String> descendants = new LinkedHashSet<>();
            collect(repository, pid, descendants);
            LinkedHashSet<String> exportPids = new LinkedHashSet<>(descendants);
            LinkedHashMap<String, String> pathParents = new LinkedHashMap<>();
            String child = pid;
            while (true) {
                OwnedAndFosteredParents parents = repository.pi().getOwnedAndFosteredParents(child);
                if (parents == null || parents.own() == null) break;
                String parent = parents.own().source();
                pathParents.put(parent, child);
                exportPids.add(parent);
                child = parent;
            }
            String dirSetting = KConfiguration.getInstance().getProperty("export.directory");
            if (dirSetting == null || dirSetting.isBlank()) throw new IOException("Missing configuration: export.directory");
            Path directory = Path.of(dirSetting, safe(root));
            boolean outputDirectoryAlreadyExists = Files.exists(directory);
            Files.createDirectories(directory);
            if (outputDirectoryAlreadyExists) {
                LOG.warning("Output directory already existed; existing unrelated files are kept: " + directory.toAbsolutePath());
            }
            for (String objectPid : exportPids) {
                Document foxml = repository.export(objectPid).asDom(true);
                if (!Boolean.TRUE.equals(fullParents) && pathParents.containsKey(objectPid)) {
                    keepOnlyRelationTo(foxml, pathParents.get(objectPid));
                }
                Path file = directory.resolve(safe(objectPid) + ".xml");
                try (OutputStream out = Files.newOutputStream(file)) {
                    cz.incad.kramerius.utils.XMLUtils.print(foxml, out);
                }
                LOG.info("Exported " + objectPid + " to " + file);
            }
            if (Boolean.TRUE.equals(publishDownload)) {
                Path publishedDirectory = Path.of(dirSetting, PUBLISHED_EXPORTS_DIRECTORY);
                Files.createDirectories(publishedDirectory);
                String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
                Path archive = publishedDirectory.resolve("foxml-" + safe(root) + "-" + timestamp + "-" + UUID.randomUUID() + ".zip");
                createZip(directory, archive, exportPids);
                LOG.info("FOXML export directory: " + directory.toAbsolutePath());
                LOG.info("Published FOXML ZIP: " + archive.toAbsolutePath());
            } else {
                LOG.info("FOXML export directory: " + directory.toAbsolutePath());
            }
        } finally {
            repository.shutdown();
        }
    }

    private static void createZip(Path sourceDirectory, Path archive, Set<String> objectPids) throws IOException {
        Path temporaryArchive = Files.createTempFile(archive.getParent(), ".foxml-export-", ".zip.part");
        try {
            try (OutputStream fileOutput = Files.newOutputStream(temporaryArchive);
                 ZipOutputStream zipOutput = new ZipOutputStream(fileOutput)) {
                for (String objectPid : objectPids) {
                    Path foxmlFile = sourceDirectory.resolve(safe(objectPid) + ".xml");
                    zipOutput.putNextEntry(new ZipEntry(foxmlFile.getFileName().toString()));
                    Files.copy(foxmlFile, zipOutput);
                    zipOutput.closeEntry();
                }
            }
            try {
                Files.move(temporaryArchive, archive, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(temporaryArchive, archive);
            }
        } finally {
            Files.deleteIfExists(temporaryArchive);
        }
    }

    private static void collect(AkubraRepository repository, String pid, Set<String> result) {
        if (!result.add(pid)) return;
        OwnedAndFosteredChildren children = repository.pi().getOwnedAndFosteredChildren(pid);
        if (children == null) return;
        for (ProcessingIndexItem child : children.own()) collect(repository, child.targetPid(), result);
    }

    private static void keepOnlyRelationTo(Document doc, String childPid) {
        Element root = doc.getDocumentElement();
        Node ds = null;
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element && FOXML_NS.equals(n.getNamespaceURI()) && "datastream".equals(n.getLocalName()) && "RELS-EXT".equals(((Element)n).getAttribute("ID"))) { ds = n; break; }
        if (ds == null) return;
        for (Node version = ds.getFirstChild(); version != null; version = version.getNextSibling()) {
            if (!(version instanceof Element) || !"datastreamVersion".equals(version.getLocalName())) continue;
            for (Node content = version.getFirstChild(); content != null; content = content.getNextSibling()) {
                if (!(content instanceof Element) || !"xmlContent".equals(content.getLocalName())) continue;
                    prune(content, childPid, Arrays.asList(KConfiguration.getInstance().getPropertyList("fedora.treePredicates")));
            }
        }
    }

    private static void prune(Node node, String childPid, List<String> treePredicates) {
        for (Node n = node.getFirstChild(); n != null;) {
            Node next = n.getNextSibling();
            if (n instanceof Element && RepositoryNamespaces.KRAMERIUS_URI.equals(n.getNamespaceURI()) && treePredicates.contains(n.getLocalName())) {
                Element relation = (Element)n;
                String target = relation.getAttributeNS("http://www.w3.org/1999/02/22-rdf-syntax-ns#", "resource");
                if (target.isEmpty() || (!target.endsWith("/" + childPid) && !target.equals("info:fedora/" + childPid))) {
                    node.removeChild(n);
                }
            } else prune(n, childPid, treePredicates);
            n = next;
        }
    }

    private static String safe(String pid) { return pid.replace("uuid:", "").replace(':', '_').replace('/', '_'); }

}
