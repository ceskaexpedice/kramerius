package cz.knav.pdf.alto;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Converts ALTO XML into positioned runs without depending on PDF classes. */
public class AltoTextLayerParser {
    private static final String DEFAULT_FONT = "Arial";
    private static final float DEFAULT_FONT_SIZE = 10f;

    public Document parseXml(InputStream input) throws ParserConfigurationException, SAXException, IOException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        return factory.newDocumentBuilder().parse(input);
    }

    public AltoTextLayer parse(Document alto) {
        Element page = first(alto.getDocumentElement(), "Page");
        float pageWidth = number(page, "WIDTH", Float.NaN);
        float pageHeight = number(page, "HEIGHT", Float.NaN);
        if (!(pageWidth > 0) || !(pageHeight > 0)) {
            throw new IllegalArgumentException("ALTO Page must define positive WIDTH and HEIGHT");
        }

        Map<String, Element> styles = styles(alto);
        List<AltoTextLayer.TextRun> runs = new ArrayList<AltoTextLayer.TextRun>();
        NodeList elements = page.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            String name = localName(element);
            if (!"String".equals(name) && !"SP".equals(name) && !"HYP".equals(name)) continue;

            String text = text(element, name);
            if (text == null || text.isEmpty()) continue;

            Element style = styleFor(element, styles);
            float x = inheritedNumber(element, "HPOS");
            float y = inheritedNumber(element, "VPOS");
            float width = inheritedNumber(element, "WIDTH");
            float height = inheritedNumber(element, "HEIGHT");
            float rotation = inheritedNumber(element, "ROTATION", 0f);
            String fontFamily = style != null && style.hasAttribute("FONTFAMILY")
                    ? style.getAttribute("FONTFAMILY") : DEFAULT_FONT;
            float fontSize = style != null ? number(style, "FONTSIZE", DEFAULT_FONT_SIZE) : DEFAULT_FONT_SIZE;
            String fontStyle = style != null ? style.getAttribute("FONTSTYLE").toLowerCase(Locale.ROOT) : "";
            String directStyle = element.getAttribute("STYLE").toLowerCase(Locale.ROOT);
            runs.add(new AltoTextLayer.TextRun(text, x, y, width, height, rotation,
                    fontFamily, fontSize,
                    fontStyle.contains("bold") || directStyle.contains("bold"),
                    fontStyle.contains("italic") || directStyle.contains("italic"),
                    fontStyle.contains("underlin") || directStyle.contains("underlin")));
        }
        return new AltoTextLayer(pageWidth, pageHeight, runs);
    }

    private static String text(Element element, String name) {
        if ("SP".equals(name)) return " ";
        if (element.hasAttribute("CONTENT")) return element.getAttribute("CONTENT");
        return "HYP".equals(name) ? "\u2010" : "";
    }

    private static Map<String, Element> styles(Document alto) {
        Map<String, Element> styles = new HashMap<String, Element>();
        NodeList elements = alto.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if ("TextStyle".equals(localName(element)) && element.hasAttribute("ID")) {
                styles.put(element.getAttribute("ID"), element);
            }
        }
        return styles;
    }

    private static Element styleFor(Element element, Map<String, Element> styles) {
        for (Node node = element; node instanceof Element; node = node.getParentNode()) {
            Element ancestor = (Element) node;
            if (!ancestor.hasAttribute("STYLEREFS")) continue;
            Element found = null;
            String[] ids = ancestor.getAttribute("STYLEREFS").trim().split("\\s+");
            for (String id : ids) {
                Element candidate = styles.get(id);
                if (candidate != null) found = candidate;
            }
            if (found != null) return found;
        }
        return null;
    }

    private static Element first(Element root, String name) {
        NodeList elements = root.getElementsByTagName("*");
        for (int i = 0; i < elements.getLength(); i++) {
            Element element = (Element) elements.item(i);
            if (name.equals(localName(element))) return element;
        }
        throw new IllegalArgumentException("ALTO document does not contain a Page element");
    }

    private static String localName(Element element) {
        String localName = element.getLocalName();
        if (localName != null) return localName;
        String tagName = element.getTagName();
        int colon = tagName.indexOf(':');
        return colon >= 0 ? tagName.substring(colon + 1) : tagName;
    }

    private static float inheritedNumber(Element element, String attribute) {
        for (Node node = element; node instanceof Element; node = node.getParentNode()) {
            Element ancestor = (Element) node;
            if (ancestor.hasAttribute(attribute)) return Float.parseFloat(ancestor.getAttribute(attribute));
        }
        throw new IllegalArgumentException("Missing ALTO geometry attribute " + attribute);
    }

    private static float inheritedNumber(Element element, String attribute, float defaultValue) {
        for (Node node = element; node instanceof Element; node = node.getParentNode()) {
            Element ancestor = (Element) node;
            if (ancestor.hasAttribute(attribute)) return Float.parseFloat(ancestor.getAttribute(attribute));
        }
        return defaultValue;
    }

    private static float number(Element element, String attribute, float defaultValue) {
        return element.hasAttribute(attribute) ? Float.parseFloat(element.getAttribute(attribute)) : defaultValue;
    }
}
