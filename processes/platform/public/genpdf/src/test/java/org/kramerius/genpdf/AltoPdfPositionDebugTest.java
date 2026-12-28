package org.kramerius.genpdf;

import com.lowagie.text.Rectangle;
import com.lowagie.text.pdf.PdfWriter;
import cz.incad.kramerius.pdf.impl.AbstractPDFRenderSupport;
import cz.knav.pdf.PdfTextUnderImage;
import cz.knav.pdf.alto.AltoTextLayer;
import cz.knav.pdf.alto.AltoTextLayerServiceImpl;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.Assert;
import org.junit.Ignore;
import org.junit.Test;
import org.w3c.dom.Document;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Local diagnostic test for comparing ALTO word boxes with an existing PDF.
 * Run this test in the debugger and inspect the generated overlay PDF/PNG and CSV.
 */
@Ignore
public class AltoPdfPositionDebugTest {
    private static final Path INPUT_DIR = Path.of("test", "resources");
    private static final String ALTO_FILE = "response_1796296513268.xml";
    private static final String PDF_FILE = "export_6a44ac92e244c4478274042b.pdf";

    @Test
    public void createPositionDebugArtifactsForFirstImagePage() throws Exception {
        Path altoPath = INPUT_DIR.resolve(ALTO_FILE);
        Path pdfPath = INPUT_DIR.resolve(PDF_FILE);
        Path fontDirectory = Path.of("../../../../shared/common/src/main/java/cz/incad/kramerius/pdf/impl/res")
                .toAbsolutePath().normalize();
        Assert.assertTrue("Missing ALTO input: " + altoPath.toAbsolutePath(), Files.isRegularFile(altoPath));
        Assert.assertTrue("Missing PDF input: " + pdfPath.toAbsolutePath(), Files.isRegularFile(pdfPath));
        Assert.assertTrue("Missing ALTO render fonts: " + fontDirectory, Files.isDirectory(fontDirectory));
        PdfTextUnderImage.registerFontDirectories(Collections.singletonList(fontDirectory.toString()));

        Document altoXml;
        try (FileInputStream input = new FileInputStream(altoPath.toFile())) {
            altoXml = new cz.knav.pdf.alto.AltoTextLayerParser().parseXml(input);
        }
        Assert.assertNotNull("ALTO page has no text runs", altoXml);
        AltoTextLayer layer = new AltoTextLayerServiceImpl().parse(altoXml);

        int pageNumber = Integer.getInteger("alto.debug.page", 2); // one-based; page 1 is the generated legal cover
        String outputName = pdfPath.getFileName().toString().replace(".pdf", "-alto-boxfit-debug");
        Path outputDir = Path.of("build", "alto-debug");
        Files.createDirectories(outputDir);
        Path overlayPdf = outputDir.resolve(outputName + ".pdf");
        Path overlayPng = outputDir.resolve(outputName + ".png");
        Path csv = outputDir.resolve(outputName + ".csv");
        Path textPreviewPdf = outputDir.resolve(outputName + "-visible-text-layer.pdf");
        Path textPreviewPng = outputDir.resolve(outputName + "-visible-text-layer.png");

        List<TextPosition> pdfText = new ArrayList<TextPosition>();
        try (PDDocument pdf = PDDocument.load(pdfPath.toFile())) {
            Assert.assertTrue("PDF has only " + pdf.getNumberOfPages() + " pages", pageNumber > 0 && pageNumber <= pdf.getNumberOfPages());
            PDPage page = pdf.getPage(pageNumber - 1);
            PDRectangle pageBox = page.getCropBox();
            BufferedImage sourcePageImage = new PDFRenderer(pdf).renderImageWithDPI(pageNumber - 1, 150);

            PositionCapture stripper = new PositionCapture(pageNumber);
            stripper.getText(pdf);
            pdfText.addAll(stripper.positions);

            float scale = Math.min(pageBox.getWidth() / layer.getWidth(), pageBox.getHeight() / layer.getHeight());
            float imageWidth = layer.getWidth() * scale;
            float imageHeight = layer.getHeight() * scale;
            float offsetX = (pageBox.getWidth() - imageWidth) / 2f;
            float offsetY = (pageBox.getHeight() - imageHeight) / 2f;

            System.out.printf(Locale.ROOT, "ALTO page %.0f x %.0f; PDF page %d %.2f x %.2f pt; runs=%d; PDF extracted chars=%d%n",
                    layer.getWidth(), layer.getHeight(), pageNumber,
                    pageBox.getWidth(), pageBox.getHeight(), layer.getRuns().size(), pdfText.size());
            System.out.printf(Locale.ROOT, "Scale %.6f pt/ALTO-unit; image offsets %.2f, %.2f pt%n", scale, offsetX, offsetY);

            try (PrintWriter report = new PrintWriter(Files.newBufferedWriter(csv, StandardCharsets.UTF_8));
                 PDPageContentStream canvas = new PDPageContentStream(pdf, page,
                         PDPageContentStream.AppendMode.APPEND, true, true)) {
                report.println("index,text,altoX,altoY,altoWidth,altoHeight,pdfX,pdfY,pdfWidth,pdfHeight,nearestPdfChar,pdfCharX,pdfCharY,deltaX,deltaY,altoFontSizePt,altoFontFamily");
                canvas.setStrokingColor(Color.MAGENTA);
                canvas.setLineWidth(0.35f);
                int index = 0;
                for (AltoTextLayer.TextRun run : layer.getRuns()) {
                    float x = offsetX + run.getX() * scale;
                    float y = pageBox.getHeight() - offsetY - (run.getY() + run.getHeight()) * scale;
                    float width = run.getWidth() * scale;
                    float height = run.getHeight() * scale;
                    canvas.addRect(x, y, width, height);
                    canvas.stroke();

                    TextPosition nearest = nearestFirstChar(pdfText, run.getText(), x, pageBox.getHeight() - y);
                    String nearestChar = nearest == null ? "" : nearest.getUnicode();
                    float pdfX = nearest == null ? Float.NaN : nearest.getXDirAdj();
                    float pdfY = nearest == null ? Float.NaN : nearest.getYDirAdj();
                    report.printf(Locale.ROOT, "%d,\"%s\",%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,\"%s\",%.2f,%.2f,%.2f,%.2f,%.2f,\"%s\"%n",
                            index++, csv(run.getText()), run.getX(), run.getY(), run.getWidth(), run.getHeight(),
                            x, y, width, height, csv(nearestChar), pdfX, pdfY,
                            nearest == null ? Float.NaN : pdfX - x,
                            nearest == null ? Float.NaN : pdfY - (pageBox.getHeight() - y),
                            run.getFontSize(), csv(run.getFontFamily()));
                }
            }
            pdf.save(overlayPdf.toFile());

            BufferedImage rendered = new PDFRenderer(pdf).renderImageWithDPI(pageNumber - 1, 120);
            ImageIO.write(rendered, "png", overlayPng.toFile());

            createVisibleTextLayerPreview(sourcePageImage, pageBox, layer, textPreviewPdf);
        }
        try (PDDocument preview = PDDocument.load(textPreviewPdf.toFile())) {
            BufferedImage rendered = new PDFRenderer(preview).renderImageWithDPI(0, 120);
            ImageIO.write(rendered, "png", textPreviewPng.toFile());
        }
        System.out.println("ALTO debug overlay PDF: " + overlayPdf.toAbsolutePath());
        System.out.println("ALTO debug overlay PNG: " + overlayPng.toAbsolutePath());
        System.out.println("ALTO visible text-layer PDF: " + textPreviewPdf.toAbsolutePath());
        System.out.println("ALTO visible text-layer PNG: " + textPreviewPng.toAbsolutePath());
        System.out.println("ALTO/PDF coordinate report: " + csv.toAbsolutePath());
    }

    private static void createVisibleTextLayerPreview(BufferedImage pageImage, PDRectangle pageBox,
                                                       AltoTextLayer layer, Path outputPdf) throws Exception {
        com.lowagie.text.Document document = new com.lowagie.text.Document(
                new Rectangle(pageBox.getWidth(), pageBox.getHeight()), 0, 0, 0, 0);
        try (OutputStream output = Files.newOutputStream(outputPdf)) {
            PdfWriter writer = PdfWriter.getInstance(document, output);
            document.open();
            AbstractPDFRenderSupport.ScaledImageOptions imageOptions =
                    AbstractPDFRenderSupport.insertJavaImage(document, 1f, pageImage);
            // Debug mode paints the OCR layer visibly in yellow over the page scan.
            new AltoTextLayerServiceImpl().render(document, writer, layer, imageOptions, true);
            document.close();
        }
    }

    private static TextPosition nearestFirstChar(List<TextPosition> positions, String text, float expectedX, float expectedYFromTop) {
        if (text == null || text.isEmpty()) return null;
        String first = text.substring(0, 1);
        return positions.stream()
                .filter(position -> first.equals(position.getUnicode()))
                .min(Comparator.comparingDouble(position -> {
                    double dx = position.getXDirAdj() - expectedX;
                    double dy = position.getYDirAdj() - expectedYFromTop;
                    return dx * dx + dy * dy;
                }))
                .orElse(null);
    }

    private static String csv(String value) {
        return value == null ? "" : value.replace("\"", "\"\"").replace('\n', ' ').replace('\r', ' ');
    }

    private static final class PositionCapture extends PDFTextStripper {
        private final List<TextPosition> positions = new ArrayList<TextPosition>();

        private PositionCapture(int pageNumber) throws java.io.IOException {
            setStartPage(pageNumber);
            setEndPage(pageNumber);
        }

        @Override
        protected void writeString(String text, List<TextPosition> textPositions) {
            positions.addAll(textPositions);
        }
    }
}
