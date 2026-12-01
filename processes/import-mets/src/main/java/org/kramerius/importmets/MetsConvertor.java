package org.kramerius.importmets;

import com.google.inject.Guice;
import com.google.inject.Injector;
import com.google.inject.Key;
import cz.incad.kramerius.fedora.RepoModule;
import cz.incad.kramerius.service.FOXMLAppendLicenseService;
import cz.incad.kramerius.service.SortingService;
import cz.incad.kramerius.solr.SolrModule;
import cz.incad.kramerius.statistics.NullStatisticsModule;
import cz.incad.kramerius.utils.IOUtils;
import cz.incad.kramerius.utils.XMLUtils;
import cz.incad.kramerius.utils.conf.KConfiguration;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.input.BOMInputStream;
import org.apache.log4j.Logger;
import org.apache.solr.client.solrj.SolrServerException;
import org.ceskaexpedice.akubra.AkubraRepository;
import org.ceskaexpedice.akubra.pid.LexerException;
import org.ceskaexpedice.fedoramodel.DigitalObject;
import org.ceskaexpedice.processplatform.api.context.PluginContext;
import org.ceskaexpedice.processplatform.api.context.PluginContextHolder;
import org.kramerius.Import;
import org.kramerius.ImportModule;
import org.kramerius.importmets.convertor.BaseConvertor;
import org.kramerius.importmets.convertor.MetsCollectionUnitConvertor;
import org.kramerius.importmets.convertor.MetsElectronicConvertor;
import org.kramerius.importmets.convertor.MetsMonographConvertor;
import org.kramerius.importmets.convertor.MetsPeriodicalConvertor;
import org.kramerius.importmets.convertor.MetsSoundConvertor;
import org.kramerius.importmets.valueobj.ConvertorConfig;
import org.kramerius.importmets.valueobj.ServiceException;
import org.kramerius.importer.inventory.ScheduleStrategy;
import org.kramerius.mets.DivType;
import org.kramerius.mets.Mets;
import org.kramerius.mets.StructLinkType.SmLink;
import org.kramerius.mets.StructMapType;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.EntityResolver;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.XMLReader;
import org.xml.sax.helpers.XMLReaderFactory;

import javax.xml.bind.*;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.sax.SAXSource;
import javax.xml.xpath.XPathExpressionException;

import java.io.*;
import java.util.Arrays;


/**
 * Nástroj pro konverzi balíku ve formátu NKD METS do formátu Fedora Object XML.
 * Po konverzi vždy následuje import do repozitáře. A volitelně i indexace (pokud je spuštěno jako proces).
 *
 * @author vlahoda
 */
public class MetsConvertor {

    //private static final String NONE_LICENSE = "-none-";

    private static final Logger log = Logger.getLogger(MetsConvertor.class);
    public static boolean CONVERT_ONLY = false;

    private final Marshaller marshaller;
    private final Unmarshaller unmarshaller;
    private boolean foundvalidPSP = false;

    /**
     * args[0] - authToken
     * args[1] - policy (PUBLIC/PRIVATE)
     * args[2] - import dir, optional
     * args[3] - export dir, optional
     * args[4] - start indexer, optional
     * args[5] - use image server, optional
     * 
     */
    public static void main(String[] args) throws InterruptedException, JAXBException, IOException, SAXException, ServiceException, SolrServerException {
        /*for (int i = 0; i < args.length; i++) {
            System.out.println("arg " + i + ": " + args[i]);
        }*/

        log.info(String.format("Arguments :%s", Arrays.asList(args).toString()));
        PluginContext pluginContext = PluginContextHolder.getContext();

        if (args.length < 2 || args[0].equalsIgnoreCase("true") || args[0].equalsIgnoreCase("false")) { //through CLI with 0-3 args
            System.out.println("ANL METS to FOXML conversion tool.\n");
            System.out.println("Usage: conversion-tool policyPublic <input-folder> <output-folder>");
            if (args.length == 0) {
                throw new RuntimeException("bad usage: missing at least 'policyPublic'");
            }
            int argsIndex = 0;
            boolean policyPublic = Boolean.parseBoolean(args[argsIndex++]);
            String importRoot = args.length > argsIndex ? args[argsIndex++] : KConfiguration.getInstance().getConfiguration().getString("convert.directory");
            
            log.info(String.format("Import directory %s", importRoot));

            String exportRoot = args.length > argsIndex ? args[argsIndex++] : KConfiguration.getInstance().getConfiguration().getString("convert.target.directory");
            new MetsConvertor().run(importRoot, exportRoot, policyPublic, false, null, null, null, ScheduleStrategy.indexRoots);
        } else { // as a process
            if (args.length < 2) {
                throw new RuntimeException("Not enough arguments.");
            }
            
            int argsIndex = 0;
            //token for keeping possible following processes in same batch
            String authToken = args[argsIndex++]; //auth token always second, but still suboptimal solution, best would be if it was outside the scope of this as if ProcessHelper.scheduleProcess() similarly to changing name (ProcessStarter)

            
            //process params
            String policy = args[argsIndex++];
            boolean policyPublic = "PUBLIC".equals(policy);
            String importRoot = args.length > argsIndex ? args[argsIndex++] : KConfiguration.getInstance().getConfiguration().getString("convert.directory");
            log.info(String.format("Import directory %s", importRoot));

            String exportRoot = args.length > argsIndex ? args[argsIndex++] : KConfiguration.getInstance().getConfiguration().getString("convert.target.directory");
            boolean startIndexer = Boolean.valueOf(args.length > argsIndex ? args[argsIndex++] : KConfiguration.getInstance().getConfiguration().getString("ingest.startIndexer", "true"));
            
            if (args.length > argsIndex) {
                String arg = args[argsIndex++] ;

                System.setProperty("convert.useImageServer", arg );
                log.info(String.format("convert.useImageServer %s", arg));
            }
            
            String license = null;
            license = args.length > argsIndex ? args[argsIndex++] : null; 

            String addToCollections = null;
            addToCollections = args.length > argsIndex ? args[argsIndex++] : null; 

            ScheduleStrategy strategy = ScheduleStrategy.indexRoots;
            strategy = args.length > argsIndex ? ScheduleStrategy.fromArg(args[argsIndex++]) : ScheduleStrategy.indexRoots;

            try {
                pluginContext.updateProcessName(String.format("Import NDK METS z %s ", importRoot));
            } catch (Exception e) {
                log.error(e.getMessage());
            }

            new MetsConvertor().run(importRoot, exportRoot, policyPublic, startIndexer, authToken, license,addToCollections, strategy);
        }
    }

    public MetsConvertor() {
        try { //init marshallers
            log.info(" -- Creating MetsConvertor -- ");
            JAXBContext jaxbContext = JAXBContext.newInstance(Mets.class, DigitalObject.class);
            marshaller = jaxbContext.createMarshaller();
            marshaller.setProperty(Marshaller.JAXB_ENCODING, "utf-8");
            marshaller.setProperty(Marshaller.JAXB_FORMATTED_OUTPUT, true);
            try {
                marshaller.setProperty("com.sun.xml.internal.bind.namespacePrefixMapper", new NamespacePrefixMapperImpl());
            } catch (PropertyException ex) {
                marshaller.setProperty("com.sun.xml.bind.namespacePrefixMapper", new NamespacePrefixMapperImpl());
            }
            marshaller.setProperty(Marshaller.JAXB_SCHEMA_LOCATION, "info:fedora/fedora-system:def/foxml# http://www.fedora.info/definitions/1/0/foxml1-1.xsd");
            unmarshaller = jaxbContext.createUnmarshaller();
        } catch (Exception e) {
            log.error("Cannot init JAXB", e);
            throw new RuntimeException(e);
        }
    }

    public void run(String importRoot, String exportRoot, boolean policyPublic, boolean startIndexer, String authToken, String license, String addToCollections, ScheduleStrategy strategy) throws JAXBException, IOException, InterruptedException, SAXException, SolrServerException {
        checkAndConvertDirectory(importRoot, exportRoot, policyPublic);
        if (!foundvalidPSP) {
            throw new RuntimeException("No valid PSP found.");
        }
        if(CONVERT_ONLY){
            return;
        }
        Injector injector = Guice.createInjector(new SolrModule(), new RepoModule(), new NullStatisticsModule(), new ImportModule());
        AkubraRepository akubraRepository = injector.getInstance(Key.get(AkubraRepository.class));
        //SortingService sortingServiceLocal = injector.getInstance(SortingService.class);
        SortingService sortingServiceLocal = null;
        FOXMLAppendLicenseService foxmlService = injector.getInstance(FOXMLAppendLicenseService.class);

        
        if (license != null && !license.equals(Import.NON_KEYWORD)) {
            log.info(String.format("Applying license to %s", license));
            try {
                foxmlService.appendLicense(exportRoot, license);
            } catch (XPathExpressionException | ParserConfigurationException | SAXException | IOException
                     | LexerException e) {
                log.error(e.getMessage(), e);
            }
        }



        try {
            Import.run(akubraRepository, akubraRepository.pi(),sortingServiceLocal,
                    KConfiguration.getInstance().getProperty("ingest.url"),
                    KConfiguration.getInstance().getProperty("ingest.user"),
                    KConfiguration.getInstance().getProperty("ingest.password"),
                    exportRoot, startIndexer, addToCollections, strategy);
            if (deleteContractSubfolder()) {
                File exportFolder = new File(exportRoot);
                FileUtils.deleteDirectory(exportFolder);
            }
        }finally {
            akubraRepository.shutdown();
        }

    }

    private void checkAndConvertDirectory(String importRoot, String exportRoot, boolean policyPublic) throws InterruptedException, JAXBException, FileNotFoundException, SAXException, ServiceException {
        log.info(String.format("Checking import directory %s", importRoot));
        File importFolder = new File(importRoot);

        if (!importFolder.exists()) {
            log.error("Import root folder doesn't exist: " + importFolder.getAbsolutePath());
            throw new RuntimeException("Import root folder doesn't exist: " + importFolder.getAbsolutePath());
        }
        File exportFolderFile = IOUtils.checkDirectory(exportRoot);
        if (!useContractSubfolders()) {
            IOUtils.cleanDirectory(exportFolderFile);
        }

        File infoFile = findInfoFile(importFolder);
        if (!infoFile.exists()) {
            for (File child : importFolder.listFiles()) {
                if (child.isDirectory()) {
                    String subFolder = System.getProperty("file.separator") + child.getName();
                    log.info(String.format("Going to subfolder %s", subFolder));
                    checkAndConvertDirectory(importRoot + subFolder, exportRoot + subFolder, policyPublic);
                }
            }
        } else {
            log.info(String.format("Converting directory %s", importRoot));
            convert(importRoot, exportRoot, policyPublic);
        }
    }

    private File findInfoFile(File importFolder) {
        File infoFile = null;
        File[] lfiles = importFolder.listFiles(new FileFilter() {

            @Override
            public boolean accept(File p) {
                String fname = p.getName().toLowerCase();
                if (fname.startsWith("info") && fname.endsWith(".xml")) {
                    return true;
                } else return false;
            }
        });
        infoFile = (lfiles != null && lfiles.length > 0) ? lfiles[0] : new File(importFolder, "info.xml");
        return infoFile;
    }

    private String convert(String importRoot, String exportRoot, boolean policyPublic) throws InterruptedException, JAXBException, FileNotFoundException, SAXException, ServiceException {
        System.setProperty("java.awt.headless", "true");
        StringBuffer convertedURI = new StringBuffer();

        File importFolder = new File(importRoot);
        File infoFile = findInfoFile(importFolder);
        String packageid = getPackageid(infoFile);
        String metsFilename = getMetsFilename(infoFile);

        File importFile = null;
        if (metsFilename != null) {
            importFile = new File(importFolder, metsFilename);
        } else {
            importFile = findMetsFile(importFolder);
        }

        if (importFile != null && importFile.exists()) {
            foundvalidPSP = true;
        } else {
            foundvalidPSP = false;
        }

        ConvertorConfig config = new ConvertorConfig();
        config.setMarshaller(marshaller);
        config.setExportFolder(exportRoot);
        config.setImportFolder(importRoot);
        config.setPolicyPublic(policyPublic);
        config.setContract(packageid);

        if (KConfiguration.getInstance().getConfiguration().getBoolean("convert.imageServerDirectorySubfolders", false)) {
            config.setImgTree();
        }

        int l = 5;
        try {
            l = KConfiguration.getInstance().getConfiguration().getInt("contractNo.length");
        } catch (NumberFormatException ex) {
            log.error("Cannot parse property contractNo.length", ex);
        }
        config.setContractLength(l);
        convertOneDirectory(unmarshaller, importFile, config, convertedURI);
        return convertedURI.toString();
    }

    private File findMetsFile(File importFolder) {
        File[] fileList = importFolder.listFiles(new FileFilter() {
            @Override
            public boolean accept(File pathname) {
                return pathname.isFile() && pathname.getName().toLowerCase().endsWith(".xml") && pathname.getName().toLowerCase().startsWith("mets");
            }
        });
        if (fileList.length != 1) {
            log.error("Invalid PSP package. Cannot find single main METS file");
            throw new RuntimeException("Invalid PSP package. Cannot find single main METS file");
        }
        return fileList[0];
    }

    private String getPackageid(File infoFile) {
        try (FileInputStream is = new FileInputStream(infoFile)) {
            Document doc = XMLUtils.parseDocument(new BOMInputStream(is));
            Element elem = XMLUtils.findElement(doc.getDocumentElement(), "packageid");
            if (elem != null) {
                return elem.getTextContent();
            }
        } catch (Exception e) {
            log.error("Invalid import descriptor: " + infoFile.getAbsolutePath());
            throw new RuntimeException("Invalid import descriptor: " + infoFile.getAbsolutePath());
        }
        return null;
    }

    private String getMetsFilename(File infoFile) {
        try (FileInputStream is = new FileInputStream(infoFile)) {
            Document doc = XMLUtils.parseDocument(new BOMInputStream(is));
            Element elem = XMLUtils.findElement(doc.getDocumentElement(), "mainmets");
            if (elem != null) {
                return elem.getTextContent();
            }
        } catch (Exception e) {
            log.error("Invalid import descriptor: " + infoFile.getAbsolutePath());
            throw new RuntimeException("Invalid import descriptor: " + infoFile.getAbsolutePath());
        }
        return null;
    }

    private void visitAllDirsAndFiles(File importFile, String importRoot, String exportRoot, boolean defaultVisibility, StringBuffer convertedURI, String titleId) throws InterruptedException, JAXBException, FileNotFoundException, SAXException, ServiceException {
        if (importFile.isDirectory()) {
            String subFolderName = importFile.getAbsolutePath().substring(importRoot.length());
            String exportFolder = exportRoot + subFolderName;
            File exportFolderFile = IOUtils.checkDirectory(exportFolder);
            if (!useContractSubfolders()) {
                IOUtils.cleanDirectory(exportFolderFile);
            }
            File[] children = importFile.listFiles();
            for (int i = 0; i < children.length; i++) {
                visitAllDirsAndFiles(children[i], importRoot, exportRoot, defaultVisibility, convertedURI, titleId);
            }
        } else {
            if (importFile.getName().endsWith(".xml")) {
                String importFolder = importFile.getParent();
                if (importFolder == null) {
                    importFolder = ".";
                }
                String subFolderName = importFolder.substring(importRoot.length());
                String exportFolder = exportRoot + subFolderName;

                ConvertorConfig config = new ConvertorConfig();
                config.setMarshaller(marshaller);
                config.setExportFolder(exportFolder);
                config.setImportFolder(importFolder);

                config.setPolicyPublic(defaultVisibility);
                int l = 5;
                try {
                    l = KConfiguration.getInstance().getConfiguration().getInt("contractNo.length");
                } catch (NumberFormatException ex) {
                    log.error("Cannot parse property contractNo.length", ex);
                }
                config.setContractLength(l);
                //try {
                convertOneDirectory(unmarshaller, importFile, config, convertedURI);
                /*} catch (InterruptedException e) {
                    log.error("Cannot convert "+importFile, e);
                } catch (JAXBException e) {
                    log.error("Cannot convert "+importFile, e);
                } catch (FileNotFoundException e) {
                    log.error("Cannot convert "+importFile, e);
                } catch (SAXException e) {
                    log.error("Cannot convert "+importFile, e);
                }*/

            }
        }
    }

    private void convertOneDirectory(Unmarshaller unmarshaller, File importFile, ConvertorConfig config, StringBuffer convertedURI) throws InterruptedException, JAXBException, FileNotFoundException, SAXException, ServiceException {
        long timeStart = System.currentTimeMillis();

        XMLReader reader = XMLReaderFactory.createXMLReader();
        reader.setEntityResolver(new EntityResolver() {
            @Override
            public InputSource resolveEntity(String publicId, String systemId) throws SAXException, IOException {
                return new InputSource(new ByteArrayInputStream("<?xml version='1.0' encoding='UTF-8'?>".getBytes()));
            }
        });

        SAXSource saxSource;
        Object source = null;
        try (FileInputStream is = new FileInputStream(importFile)) {
            saxSource = new SAXSource(reader, new InputSource(is));
            source = unmarshaller.unmarshal(saxSource);
        } catch (IOException e) {
            log.error(e.getMessage(), e);
        }

        log.info("File " + importFile + " loaded: " + source);

        /*
        XMLTools reader = new XMLTools();
        reader.loadXmlFromFile(importFile);
        log.info("File "+importFile +" loaded");
        try {
            log.info("TEXT:"+reader.nodeToString(reader.getListOfNodes("/mets/dmdSec/mdWrap/xmlData").item(0)));
        } catch (Throwable e) {
            // TODO Auto-generated catch block
            e.printStackTrace();
        }
*/
        Mets mets = (Mets) source;
        BaseConvertor convertor = selectConvertor(mets, config, unmarshaller);
        convertor.convert(mets);
        int objectCounter = convertor.getObjectCounter();

        long timeFinish = System.currentTimeMillis();
        if (log.isInfoEnabled()) {
            log.info("Elapsed time: " + ((timeFinish - timeStart) / 1000.0) + " seconds. " + objectCounter + " digital objects (files) written.");
        }
    }

    static BaseConvertor selectConvertor(Mets mets, ConvertorConfig config, Unmarshaller unmarshaller) {
        if (mets == null || mets.getStructMap().isEmpty()) {
            throw new ServiceException("Unsupported METS structure: no structure maps");
        }
        if (MetsElectronicConvertor.supports(mets)) {
            return new MetsElectronicConvertor(config, unmarshaller);
        }
        DivType logicalRoot = null;
        DivType physicalRoot = null;
        for (StructMapType map : mets.getStructMap()) {
            if (map.getDiv() == null) {
                throw unsupportedStructure(mets, "each structure map needs a root div");
            }
            if ("LOGICAL".equalsIgnoreCase(map.getTYPE()) && logicalRoot == null) {
                logicalRoot = map.getDiv();
            } else if ("PHYSICAL".equalsIgnoreCase(map.getTYPE()) && physicalRoot == null) {
                physicalRoot = map.getDiv();
            } else {
                throw unsupportedStructure(mets, "expected at most one PHYSICAL and one LOGICAL map, or a single untyped electronic map with one FILE child per DOCUMENT");
            }
        }

        if (logicalRoot == null) {
            throw unsupportedStructure(mets, "missing LOGICAL map");
        }
        boolean soundPages = physicalRoot != null && physicalRoot.getDiv().stream()
                .anyMatch(div -> "SOUND".equalsIgnoreCase(div.getTYPE()) || "SOUNDPART".equalsIgnoreCase(div.getTYPE()));
        var links = mets.getStructLink();
        if (physicalRoot != null && links == null) {
            throw unsupportedStructure(mets, "packages with physical and logical maps need a structLink section");
        }
        if (physicalRoot != null && MetsCollectionUnitConvertor.supports(logicalRoot, physicalRoot)) {
            return new MetsCollectionUnitConvertor(config, unmarshaller);
        }
        if (MetsSoundConvertor.supports(logicalRoot)) {
            return new MetsSoundConvertor(config, unmarshaller);
        }
        if (!soundPages && (links == null || links.getSmLinkOrSmLinkGrp().stream().noneMatch(MetsConvertor::isSoundLink))) {
            if (MetsMonographConvertor.supports(logicalRoot)) {
                return new MetsMonographConvertor(config, unmarshaller);
            }
            if (MetsPeriodicalConvertor.supports(logicalRoot)) {
                return new MetsPeriodicalConvertor(config, unmarshaller);
            }
        }
        throw unsupportedStructure(mets, "no supported profile matches the logical hierarchy");
    }

    private static ServiceException unsupportedStructure(Mets mets, String reason) {
        var maps = mets.getStructMap().stream().map(map -> {
            String type = map.getTYPE() == null ? "untyped" : map.getTYPE();
            String root = map.getDiv() == null ? "missing" : map.getDiv().getTYPE();
            return type + " (root " + root + ")";
        }).toList();
        return new ServiceException("Unsupported METS structure: " + reason + ". Maps: " + String.join(", ", maps));
    }

    private static boolean isSoundLink(Object link) {
        if (!(link instanceof SmLink smLink)) {
            return false;
        }
        String from = smLink.getFrom();
        String to = smLink.getTo();
        return (from != null && (from.startsWith("SOUNDCOLLECTION") || from.startsWith("SOUNDRECORDING") || from.startsWith("SOUNDPART")))
                || (to != null && (to.startsWith("DIV_STOPA") || to.startsWith("DIV_AUDIO")));
    }

    /**
     *
     */

    public static class NamespacePrefixMapperInternalImpl extends com.sun.xml.bind.marshaller.NamespacePrefixMapper {

        public String getPreferredPrefix(String namespaceUri, String suggestion, boolean requirePrefix) {
            if ("info:fedora/fedora-system:def/foxml#".equals(namespaceUri)) {
                return "foxml";
            }
            if ("http://www.loc.gov/mods/v3".equals(namespaceUri)) {
                return "mods";
            }
            if ("http://purl.org/dc/elements/1.1/".equals(namespaceUri)){
                return "dc";
            }
            if ("http://www.openarchives.org/OAI/2.0/oai_dc/".equals(namespaceUri)){
                return "oai_dc";
            }
            if ("info:fedora/fedora-system:def/model#".equals(namespaceUri)){
                return "fedora-model";
            }
            if ("http://www.w3.org/1999/02/22-rdf-syntax-ns#".equals(namespaceUri)){
                return "rdf";
            }
            if ("http://www.nsdl.org/ontologies/relationships#".equals(namespaceUri)){
                return "kramerius";
            }
            if ("http://www.w3.org/1999/xlink".equals(namespaceUri)){
                return "xlink";
            }
            if ("http://www.loc.gov/METS/".equals(namespaceUri)){
                return "mets";
            }
            return suggestion;
        }

    }

//    public static class NamespacePrefixMapperInternalImpl extends com.sun.xml.internal.bind.marshaller.NamespacePrefixMapper {
//
//        public String getPreferredPrefix(String namespaceUri, String suggestion, boolean requirePrefix) {
//            if ("info:fedora/fedora-system:def/foxml#".equals(namespaceUri)) {
//                return "foxml";
//            }
//            if ("http://www.loc.gov/mods/v3".equals(namespaceUri)) {
//                return "mods";
//            }
//            if ("http://purl.org/dc/elements/1.1/".equals(namespaceUri)) {
//                return "dc";
//            }
//            if ("http://www.openarchives.org/OAI/2.0/oai_dc/".equals(namespaceUri)) {
//                return "oai_dc";
//            }
//            if ("info:fedora/fedora-system:def/model#".equals(namespaceUri)) {
//                return "fedora-model";
//            }
//            if ("http://www.w3.org/1999/02/22-rdf-syntax-ns#".equals(namespaceUri)) {
//                return "rdf";
//            }
//            if ("http://www.nsdl.org/ontologies/relationships#".equals(namespaceUri)) {
//                return "kramerius";
//            }
//            if ("http://www.w3.org/1999/xlink".equals(namespaceUri)) {
//                return "xlink";
//            }
//            if ("http://www.loc.gov/METS/".equals(namespaceUri)) {
//                return "mets";
//            }
//            return suggestion;
//        }
//
//    }


    public static class NamespacePrefixMapperImpl extends com.sun.xml.bind.marshaller.NamespacePrefixMapper {

        public String getPreferredPrefix(String namespaceUri, String suggestion, boolean requirePrefix) {
            if ("info:fedora/fedora-system:def/foxml#".equals(namespaceUri)) {
                return "foxml";
            }
            if ("http://www.loc.gov/mods/v3".equals(namespaceUri)) {
                return "mods";
            }
            if ("http://purl.org/dc/elements/1.1/".equals(namespaceUri)) {
                return "dc";
            }
            if ("http://www.openarchives.org/OAI/2.0/oai_dc/".equals(namespaceUri)) {
                return "oai_dc";
            }
            if ("info:fedora/fedora-system:def/model#".equals(namespaceUri)) {
                return "fedora-model";
            }
            if ("http://www.w3.org/1999/02/22-rdf-syntax-ns#".equals(namespaceUri)) {
                return "rdf";
            }
            if ("http://www.nsdl.org/ontologies/relationships#".equals(namespaceUri)) {
                return "kramerius";
            }
            if ("http://www.w3.org/1999/xlink".equals(namespaceUri)) {
                return "xlink";
            }
            if ("http://www.loc.gov/METS/".equals(namespaceUri)) {
                return "mets";
            }
            return suggestion;
        }

    }

    public static boolean deleteContractSubfolder() {
        return System.getProperties().containsKey("convert.deleteContractSubfolders") ? Boolean.valueOf(System.getProperty("convert.deleteContractSubfolders")) : KConfiguration.getInstance().getConfiguration().getBoolean("convert.deleteContractSubfolders", true);
    }

    public static boolean useContractSubfolders() {
        return System.getProperties().containsKey("convert.useContractSubfolders") ? Boolean.valueOf(System.getProperty("convert.useContractSubfolders")) : KConfiguration.getInstance().getConfiguration().getBoolean("convert.useContractSubfolders", false);
    }

    public static boolean copyOriginal() {
        return System.getProperties().containsKey("convert.copyOriginal") ? Boolean.valueOf(System.getProperty("convert.copyOriginal")) : KConfiguration.getInstance().getConfiguration().getBoolean("convert.copyOriginal", false);
    }

}
