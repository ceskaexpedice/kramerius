package org.kramerius.genpdf.impl;

import com.google.inject.Inject;
import com.google.inject.name.Named;
import com.lowagie.text.DocumentException;
import com.lowagie.text.PageSize;
import com.lowagie.text.Rectangle;
import cz.incad.kramerius.ObjectPidsPath;
import cz.incad.kramerius.SolrAccess;
import cz.incad.kramerius.document.DocumentService;
import cz.incad.kramerius.document.model.AkubraDocument;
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
    PermanentContentSpace permanentContentSpace;

    @Inject
    UserContentSpace userContentSpace;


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
