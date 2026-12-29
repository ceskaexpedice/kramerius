package org.kramerius.genpdf.impl;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.lowagie.text.DocumentException;
import com.lowagie.text.PageSize;
import com.lowagie.text.Rectangle;
import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfWriter;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.document.DocumentService;
import cz.incad.kramerius.document.model.AkubraDocument;
import cz.incad.kramerius.document.model.ImagePage;
import cz.incad.kramerius.document.model.PageDimension;
import cz.incad.kramerius.pdf.FirstPagePDFService;
import cz.incad.kramerius.pdf.GeneratePDFService;
import cz.incad.kramerius.pdf.OutOfRangeException;
import cz.incad.kramerius.pdf.SimplePDFService;
import cz.incad.kramerius.pdf.utils.pdf.FontMap;
import cz.incad.kramerius.service.Mailer;
import cz.incad.kramerius.service.impl.MailerImpl;
import cz.inovatika.dochub.DocumentType;
import cz.inovatika.dochub.PermanentContentSpace;
import cz.inovatika.dochub.PermanentContentSpaceLock;
import cz.inovatika.dochub.UserContentSpace;
import cz.incad.kramerius.utils.conf.KConfiguration;
import org.apache.pdfbox.multipdf.PDFMergerUtility;
import org.ceskaexpedice.processplatform.api.context.PluginContext;
import org.ceskaexpedice.processplatform.api.context.PluginContextHolder;
import org.kramerius.genpdf.GenerateFullPDFService;
import cz.incad.kramerius.pdf.impl.AbstractPDFRenderSupport.ScaledImageOptions;
import cz.knav.pdf.alto.AltoTextLayer;
import cz.knav.pdf.alto.AltoTextLayerService;

import javax.mail.Message;
import javax.mail.MessagingException;
import javax.mail.Transport;
import javax.mail.internet.InternetAddress;
import javax.mail.internet.MimeMessage;
import java.io.*;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Logger;

public class GenerateFullPDFServiceImpl implements GenerateFullPDFService {

    public static final Logger LOGGER = Logger.getLogger(GenerateFullPDFServiceImpl.class.getName());


    @Inject
    @Named("USERPROCESS")
    FirstPagePDFService textFirstPage;


    @Inject
    @Named("new-index")
    SolrAccess solrAccess;

    @Inject
    DocumentService documentService;

    @Inject
    GeneratePDFService deprectedService;

    @Inject
    SimplePDFService simplePdfService;

    @Inject
    AltoTextLayerService altoTextLayerService;

    @Inject
    PermanentContentSpace permanentContentSpace;

    @Inject
    UserContentSpace userContentSpace;

    @Override
    public String generateAltoTextOnly(String pid, String user) throws DocumentException, IOException, OutOfRangeException {
        this.documentService.setUseAlto(true);
        ObjectPidsPath[] paths = solrAccess.getPidPaths(pid);
        ObjectPidsPath path = paths.length > 0 ? paths[0] : new ObjectPidsPath(pid);
        AkubraDocument source = documentService.buildDocumentAsFlat(path, pid, 1000,
                new float[]{PageSize.A4.getWidth(), PageSize.A4.getHeight()});
        if (source.getPages().isEmpty()) throw new IOException("No viewable image pages found for " + pid);

        File generated = File.createTempFile("alto-text-", ".pdf");
        try {
            boolean hasAltoText = false;
            Rectangle firstSize = pageSize((ImagePage) source.getPages().get(0));
            Document pdf = new Document(firstSize, 0, 0, 0, 0);
            try (OutputStream output = new FileOutputStream(generated)) {
                PdfWriter writer = PdfWriter.getInstance(pdf, output);
                pdf.open();
                for (int i = 0; i < source.getPages().size(); i++) {
                    ImagePage page = (ImagePage) source.getPages().get(i);
                    Rectangle size = pageSize(page);
                    if (i > 0) {
                        pdf.setPageSize(size);
                        pdf.newPage();
                    }
                    if (page.getAltoXML() == null) {
                        LOGGER.warning("No ALTO datastream for " + page.getUuid() + "; creating an empty page");
                        continue;
                    }
                    AltoTextLayer layer;
                    try {
                        layer = altoTextLayerService.parse(page.getAltoXML());
                    } catch (RuntimeException e) {
                        LOGGER.warning("Unable to parse ALTO for " + page.getUuid() + ": " + e.getMessage());
                        continue;
                    }
                    if (layer.getWidth() <= 0 || layer.getHeight() <= 0) {
                        LOGGER.warning("Invalid ALTO page dimensions for " + page.getUuid());
                        continue;
                    }
                    if (!layer.getRuns().isEmpty()) hasAltoText = true;
                    ScaledImageOptions options = new ScaledImageOptions();
                    options.setXoffset(0);
                    options.setYoffset(0);
                    options.setSourceWidth(Math.max(1, Math.round(layer.getWidth())));
                    options.setSourceHeight(Math.max(1, Math.round(layer.getHeight())));
                    options.setScaleFactor(size.getWidth() / options.getSourceWidth());
                    options.setScaleFactorY(size.getHeight() / options.getSourceHeight());
                    options.setWidth(Math.round(size.getWidth()));
                    options.setHeight(Math.round(size.getHeight()));
                    altoTextLayerService.render(pdf, writer, layer, options, false);
                }
                pdf.close();
            }
            if (!hasAltoText) throw new IOException("No positioned ALTO text found for " + pid);
            String token = userContentSpace.getToken(pid, user);
            if (userContentSpace.exists(token, DocumentType.PDF)) {
                userContentSpace.deleteBundle(token, DocumentType.PDF);
            }
            try (InputStream input = new FileInputStream(generated)) {
                userContentSpace.storeBundle(input, user, pid, DocumentType.PDF, "{audit}");
            }
            return userContentSpace.getToken(pid, user);
        } finally {
            deleteTemporaryFile(generated);
        }
    }

    private static Rectangle pageSize(ImagePage page) {
        PageDimension dimension = page.getPageDimension();
        if (dimension != null && dimension.width() > 0 && dimension.height() > 0) {
            return new Rectangle(dimension.width(), dimension.height());
        }
        if (page.getWidth() > 0 && page.getHeight() > 0) {
            return new Rectangle((float) (page.getWidth() * 72d / 300d), (float) (page.getHeight() * 72d / 300d));
        }
        return PageSize.A4;
    }


    public String generate(String pid, String user, String providedByLicense) throws DocumentException, IOException, OutOfRangeException {
        Path permanentRoot = permanentContentSpace.getRootPath();
        long reserveBytes = permanentCacheReserveBytes();
        try (PermanentContentSpaceLock ignored = PermanentContentSpaceLock.acquire(permanentRoot)) {
            new PermanentPdfCacheMaintenance().ensureFreeSpace(
                    permanentRoot,
                    reserveBytes,
                    permanentContentSpace.getConfiguredMaxAge()
            );
            return generateWithCacheLock(pid, user, providedByLicense);
        }
    }

    private long permanentCacheReserveBytes() {
        double reserveGb = KConfiguration.getInstance().getConfiguration()
                .getDouble("dochub.permanent.min.free.gb", 1.0);
        if (Double.isNaN(reserveGb) || Double.isInfinite(reserveGb) || reserveGb < 0) {
            throw new IllegalArgumentException("dochub.permanent.min.free.gb must be a non-negative number");
        }
        double reserveBytes = reserveGb * 1024d * 1024d * 1024d;
        if (reserveBytes > Long.MAX_VALUE) {
            throw new IllegalArgumentException("dochub.permanent.min.free.gb is too large");
        }
        return (long) Math.ceil(reserveBytes);
    }

    private String generateWithCacheLock(String pid, String user, String providedByLicense)
            throws DocumentException, IOException, OutOfRangeException {
        this.documentService.setUseAlto(true); // include searchable text from ALTO in generated PDFs

        FontMap fmap = new FontMap(deprectedService.fontsFolder());

        ObjectPidsPath[] paths = solrAccess.getPidPaths(pid);
        final ObjectPidsPath path = paths.length > 0 ? paths[0] : new ObjectPidsPath(pid);
        // NOT page size
        Rectangle rect = PageSize.A4;

        File firstPageFile = null;
        File generatedPDF = null;
        try {
            AkubraDocument rdoc = null;
            String token = userContentSpace.getToken(pid, user);
            if (userContentSpace.exists(token, DocumentType.PDF)) {
                userContentSpace.deleteBundle(token, DocumentType.PDF);
            }
            if (permanentContentSpace.exists(pid, DocumentType.PDF)) {
                rdoc = this.documentService.buildDocumentAsFlat(path, pid, 1, new float[]{rect.getWidth(), rect.getHeight()});
                rdoc.pageDimensionFromFirstPage();
                LOGGER.info("Found existing pdf content for pid " + pid);
            } else {
                rdoc = this.documentService.buildDocumentAsFlat(path, pid, 1000, new float[]{rect.getWidth(), rect.getHeight()});
                rdoc.pageDimensionFromFirstPage();

                try (OutputStream os = permanentContentSpace.createOutputStream(pid, DocumentType.PDF)) {
                    this.simplePdfService.pdf(rdoc, os, fmap);
                }
            }

            firstPageFile = File.createTempFile("head", ".pdf");
            try (OutputStream fpageFos = new FileOutputStream(firstPageFile)) {
                this.textFirstPage.parent(rdoc, fpageFos, path, fmap, providedByLicense);
            }

            generatedPDF = File.createTempFile("rendered", ".pdf");

            if (!permanentContentSpace.exists(pid, DocumentType.PDF)) {
                throw new RuntimeException("Persistent store doesn't contain data for pid '" + pid + "'");
            }
            try (InputStream bodyStream = permanentContentSpace.getContent(pid, DocumentType.PDF);
                 OutputStream fos = new FileOutputStream(generatedPDF)) {
                mergeToOutput(fos, bodyStream, firstPageFile);
            }
            try (InputStream generatedStream = new FileInputStream(generatedPDF)) {
                userContentSpace.storeBundle(generatedStream, user, pid, DocumentType.PDF, "{audit}");
            }
            return userContentSpace.getToken(pid, user);
        } catch (OutOfRangeException e) {
            throw new RuntimeException(e);
        } finally {
            deleteTemporaryFile(generatedPDF);
            deleteTemporaryFile(firstPageFile);
        }
    }

    private static void deleteTemporaryFile(File file) {
        if (file == null) return;
        try {
            Files.deleteIfExists(file.toPath());
        } catch (IOException e) {
            LOGGER.warning("Unable to delete temporary PDF " + file + ": " + e.getMessage());
        }
    }

    static void mergeToOutput(OutputStream fos, InputStream bodyStream, File firstPageFile) throws IOException {
        PDFMergerUtility utility = new PDFMergerUtility();
        utility.addSource(firstPageFile);
        utility.addSource(bodyStream);
        utility.setDestinationStream(fos);
        utility.mergeDocuments();
    }


    public void sendEmailNotification(String emailFrom, List<Object> recipients, String subject, String text) throws MessagingException {
        Mailer mailer = new MailerImpl();
        javax.mail.Session sess = mailer.getSession(null, null);
        MimeMessage msg = new MimeMessage(sess);

        msg.setHeader("Content-Type", "text/plain; charset=UTF-8");
        msg.setFrom(new InternetAddress(emailFrom));
        for (Object recp : recipients) {
            msg.addRecipient(Message.RecipientType.TO, new InternetAddress(recp.toString()));
        }
        msg.setSubject(subject, "UTF-8");
        msg.setText(text, "UTF-8");
        Transport.send(msg);
    }

}
