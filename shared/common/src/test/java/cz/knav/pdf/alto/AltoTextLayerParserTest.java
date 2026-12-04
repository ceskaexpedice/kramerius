package cz.knav.pdf.alto;

import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

public class AltoTextLayerParserTest {

    @Test
    public void parsesPrefixedNamespaceAndInheritedStyleAndGeometry() throws Exception {
        String xml = "<a:alto xmlns:a='http://www.loc.gov/standards/alto/ns-v4#'>"
                + "<a:Styles><a:TextStyle ID='body' FONTFAMILY='Arial' FONTSIZE='9' FONTSTYLE='bold'/></a:Styles>"
                + "<a:Layout><a:Page WIDTH='1000' HEIGHT='1400'><a:PrintSpace HPOS='10' VPOS='20' WIDTH='980' HEIGHT='1360'>"
                + "<a:TextBlock STYLEREFS='body'><a:TextLine HPOS='30' VPOS='40' WIDTH='100' HEIGHT='20'>"
                + "<a:String CONTENT='Hello' HPOS='31' VPOS='41' WIDTH='50' HEIGHT='12'/>"
                + "<a:SP HPOS='81' VPOS='41' WIDTH='5' HEIGHT='12'/>"
                + "<a:String CONTENT='world' HPOS='86' VPOS='41' WIDTH='44' HEIGHT='12'/>"
                + "</a:TextLine></a:TextBlock></a:PrintSpace></a:Page></a:Layout></a:alto>";

        AltoTextLayer layer = new AltoTextLayerServiceImpl().parse(
                new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        Assert.assertEquals(1000f, layer.getWidth(), 0f);
        Assert.assertEquals(3, layer.getRuns().size());
        Assert.assertEquals("Hello", layer.getRuns().get(0).getText());
        Assert.assertEquals(31f, layer.getRuns().get(0).getX(), 0f);
        Assert.assertEquals(9f, layer.getRuns().get(0).getFontSize(), 0f);
        Assert.assertTrue(layer.getRuns().get(0).isBold());
        Assert.assertEquals(" ", layer.getRuns().get(1).getText());
        Assert.assertEquals("world", layer.getRuns().get(2).getText());
    }

    @Test
    public void rejectsXmlWithDoctype() {
        String xml = "<!DOCTYPE alto [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]>"
                + "<alto><Layout><Page WIDTH='1' HEIGHT='1'/></Layout></alto>";
        try {
            new AltoTextLayerParser().parseXml(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            Assert.fail("Expected the secure ALTO parser to reject a DOCTYPE");
        } catch (Exception expected) {
            // DOCTYPE declarations are disabled by the parser.
        }
    }
}
