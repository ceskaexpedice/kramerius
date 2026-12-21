package cz.knav.pdf.alto;

import com.lowagie.text.Document;
import com.lowagie.text.Chunk;
import com.lowagie.text.Font;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.ColumnText;
import com.lowagie.text.pdf.PdfContentByte;
import com.lowagie.text.pdf.PdfWriter;
import cz.incad.kramerius.pdf.impl.AbstractPDFRenderSupport.ScaledImageOptions;
import cz.knav.pdf.PdfTextUnderImage;
import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.xml.parsers.ParserConfigurationException;
import org.xml.sax.SAXException;

/** Default PDF painter for the PDF-independent ALTO text-layer model. */
public class AltoTextLayerServiceImpl implements AltoTextLayerService {
    private static final Map<String, String> FONT_REMAP = new HashMap<String, String>();

    static {
        FONT_REMAP.put("arial", "arial ce");
        FONT_REMAP.put("times new roman", "gentium plus");
    }

    private final AltoTextLayerParser parser;

    public AltoTextLayerServiceImpl() {
        this(new AltoTextLayerParser());
    }

    public AltoTextLayerServiceImpl(AltoTextLayerParser parser) {
        this.parser = parser;
    }

    @Override
    public AltoTextLayer parse(org.w3c.dom.Document alto) {
        return parser.parse(alto);
    }

    @Override
    public AltoTextLayer parse(InputStream alto) throws ParserConfigurationException, SAXException, IOException {
        return parser.parse(parser.parseXml(alto));
    }

    @Override
    public List<AltoTextLayer.TextRun> parseRuns(org.w3c.dom.Document alto) {
        return parse(alto).getRuns();
    }

    @Override
    public void render(Document pdfDocument, PdfWriter writer, org.w3c.dom.Document alto,
                       ScaledImageOptions imageOptions, boolean debug) {
        render(pdfDocument, writer, parse(alto), imageOptions, debug);
    }

    @Override
    public void render(Document pdfDocument, PdfWriter writer, AltoTextLayer layer,
                       ScaledImageOptions imageOptions, boolean debug) {
        PdfContentByte canvas = debug ? writer.getDirectContent() : writer.getDirectContentUnder();
        Color color = debug ? Color.YELLOW : Color.BLACK;

        float scaleX = imageOptions.getScaleFactor()
                * imageOptions.getSourceWidth() / layer.getWidth();
        float scaleY = imageOptions.getScaleFactorY()
                * imageOptions.getSourceHeight() / layer.getHeight();
        for (AltoTextLayer.TextRun run : layer.getRuns()) {
            int style = Font.NORMAL;
            if (run.isBold()) style |= Font.BOLD;
            if (run.isItalic()) style |= Font.ITALIC;
            if (run.isUnderline()) style |= Font.UNDERLINE;

            String family = resolveFontFamily(run.getFontFamily());
            // ALTO FONTSIZE is in points; fit the actual glyph metrics to the
            // per-word box instead of applying a document-wide font scale.
            float fontSize = run.getFontSize();
            Font font = PdfTextUnderImage.getFont(family, BaseFont.IDENTITY_H, BaseFont.EMBEDDED,
                    fontSize, style, color);
            Chunk chunk = new Chunk(run.getText(), font);
            BaseFont baseFont = font.getCalculatedBaseFont(true);
            float naturalWidth = baseFont.getWidthPoint(run.getText(), fontSize);
            float targetWidth = run.getWidth() * scaleX;
            float horizontalScale = 1f;
            if (naturalWidth > 0 && targetWidth > 0) {
                horizontalScale = targetWidth / naturalWidth;
                chunk.setHorizontalScaling(horizontalScale);
            }
            Phrase phrase = new Phrase(chunk);

            float boxLeft = run.getX() * scaleX + imageOptions.getXoffset();
            float boxBottom = pdfDocument.getPageSize().getHeight()
                    - (run.getY() + run.getHeight()) * scaleY - imageOptions.getYoffset();
            float targetHeight = run.getHeight() * scaleY;
            float ascent = baseFont.getAscentPoint(run.getText(), fontSize);
            float descent = baseFont.getDescentPoint(run.getText(), fontSize);
            float naturalHeight = ascent - descent;
            float verticalScale = naturalHeight > 0 && targetHeight > 0
                    ? targetHeight / naturalHeight : 1f;
            float baselineY = boxBottom - descent * verticalScale;

            canvas.saveState();
            applyVerticalScale(canvas, verticalScale, run.getRotation(), boxLeft, baselineY);
            ColumnText.showTextAligned(canvas, com.lowagie.text.Element.ALIGN_LEFT,
                    phrase, boxLeft, baselineY, run.getRotation());
            canvas.restoreState();
        }
    }

    private static String resolveFontFamily(String altoFamily) {
        String family = altoFamily != null && !altoFamily.trim().isEmpty()
                ? altoFamily.trim() : "Arial";
        if (PdfTextUnderImage.isFontRegistered(family)) return family;

        String replacement = FONT_REMAP.get(family.toLowerCase(Locale.ROOT));
        if (replacement != null && PdfTextUnderImage.isFontRegistered(replacement)) return replacement;
        if (PdfTextUnderImage.isFontRegistered("Gentium Plus")) return "Gentium Plus";
        if (PdfTextUnderImage.isFontRegistered("Arial")) return "Arial";
        return family;
    }

    /** Scales glyph height in the text's local axes while keeping its baseline fixed. */
    private static void applyVerticalScale(PdfContentByte canvas, float scaleY,
                                          float rotationDegrees, float x, float y) {
        if (Math.abs(scaleY - 1f) < 0.0001f) return;

        double radians = Math.toRadians(rotationDegrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        float a = (float) (cos * cos + scaleY * sin * sin);
        float b = (float) ((1f - scaleY) * sin * cos);
        float c = b;
        float d = (float) (sin * sin + scaleY * cos * cos);
        float e = x - a * x - c * y;
        float f = y - b * x - d * y;
        canvas.concatCTM(a, b, c, d, e, f);
    }
}
