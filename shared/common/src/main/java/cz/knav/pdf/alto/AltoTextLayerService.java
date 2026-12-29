package cz.knav.pdf.alto;

import com.lowagie.text.Document;
import com.lowagie.text.pdf.PdfWriter;
import cz.incad.kramerius.pdf.impl.AbstractPDFRenderSupport.ScaledImageOptions;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import javax.xml.parsers.ParserConfigurationException;
import org.xml.sax.SAXException;

/** PDF-independent parsing plus a small PDF drawing boundary for ALTO text. */
public interface AltoTextLayerService {
    AltoTextLayer parse(org.w3c.dom.Document alto);

    AltoTextLayer parse(InputStream alto) throws ParserConfigurationException, SAXException, IOException;

    List<AltoTextLayer.TextRun> parseRuns(org.w3c.dom.Document alto);

    void render(Document pdfDocument, PdfWriter writer, org.w3c.dom.Document alto,
                ScaledImageOptions imageOptions, boolean debug);

    void render(Document pdfDocument, PdfWriter writer, AltoTextLayer layer,
                ScaledImageOptions imageOptions, boolean debug);
}
