package cz.knav.pdf;

import com.lowagie.text.Document;
import com.lowagie.text.FontFactory;
import com.lowagie.text.pdf.PdfWriter;
import cz.incad.kramerius.pdf.impl.AbstractPDFRenderSupport.ScaledImageOptions;
import cz.knav.pdf.alto.AltoTextLayerService;
import cz.knav.pdf.alto.AltoTextLayerServiceImpl;

import java.awt.Color;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Compatibility facade for the ALTO text-layer service. */
public class PdfTextUnderImage {
    public static final Logger LOGGER = Logger.getLogger(PdfTextUnderImage.class.getName());
    public static final HashMap<String, String> REMAP_FAMILIES = new HashMap<String, String>();

    static {
        REMAP_FAMILIES.put("arial", "arial ce");
        REMAP_FAMILIES.put("times new roman", "gentium plus");
    }

    private final AltoTextLayerService service;
    private boolean debug;

    public PdfTextUnderImage() {
        this(new AltoTextLayerServiceImpl());
    }

    public PdfTextUnderImage(AltoTextLayerService service) {
        this.service = service;
    }

    public static void registerFontDirectories(List<String> fontDirectories) {
        FontFactory.registerDirectories();
        if (fontDirectories != null) {
            for (Iterator<String> iterator = fontDirectories.iterator(); iterator.hasNext();) {
                String directory = iterator.next();
                int registered = FontFactory.registerDirectory(directory);
                LOGGER.log(Level.INFO, "registered fonts " + registered);
            }
        }
    }

    public boolean isDebug() { return debug; }
    public void setDebug(boolean debug) { this.debug = debug; }

    public void imageWithAlto(Document document, PdfWriter writer,
                              org.w3c.dom.Document alto, ScaledImageOptions options) {
        service.render(document, writer, alto, options, debug);
    }
}
