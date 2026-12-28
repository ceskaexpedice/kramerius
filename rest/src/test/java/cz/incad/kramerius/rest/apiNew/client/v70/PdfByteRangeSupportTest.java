package cz.incad.kramerius.rest.apiNew.client.v70;

import org.ceskaexpedice.akubra.DatastreamRange;
import org.apache.commons.io.IOUtils;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;

import javax.ws.rs.core.Response;
import javax.ws.rs.core.StreamingOutput;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public class PdfByteRangeSupportTest {
    private static byte[] linearizedPdf;

    @BeforeClass
    public static void loadLinearizedPdf() throws IOException {
        try (InputStream input = PdfByteRangeSupportTest.class.getResourceAsStream("linearized.pdf")) {
            Assert.assertNotNull("PDFium test fixture is missing", input);
            linearizedPdf = IOUtils.toByteArray(input);
        }
        String header = new String(linearizedPdf, 0, Math.min(linearizedPdf.length, 1024), StandardCharsets.ISO_8859_1);
        Assert.assertTrue("Fixture should have a linearization dictionary", header.contains("/Linearized"));
    }

    @Test
    public void servesRequestedPdfBytesAndReportsContentRange() throws Exception {
        int firstLength = 1024;
        Response response = PdfByteRangeSupport.response("bytes=0-1023", "application/pdf", this::readRange);

        Assert.assertNotNull(response);
        Assert.assertEquals(206, response.getStatus());
        Assert.assertEquals("bytes", response.getHeaderString("Accept-Ranges"));
        Assert.assertEquals("true", response.getHeaderString("X-PDF-Linearized"));
        Assert.assertEquals("bytes 0-1023/" + linearizedPdf.length, response.getHeaderString("Content-Range"));
        Assert.assertEquals(String.valueOf(firstLength), response.getHeaderString("Content-Length"));
        Assert.assertArrayEquals(slice(0, firstLength), body(response));
    }

    @Test
    public void servesSuffixRangeAndClipsAtEndOfPdf() throws Exception {
        int suffixLength = 64;
        Response response = PdfByteRangeSupport.response("bytes=-64", "application/pdf", this::readRange);
        int offset = linearizedPdf.length - suffixLength;

        Assert.assertNotNull(response);
        Assert.assertEquals(206, response.getStatus());
        Assert.assertEquals(String.format("bytes %d-%d/%d", offset, linearizedPdf.length - 1, linearizedPdf.length),
                response.getHeaderString("Content-Range"));
        Assert.assertArrayEquals(slice(offset, suffixLength), body(response));
    }

    @Test
    public void unsupportedDatastreamFallsBackToExistingFullResponse() {
        Response response = PdfByteRangeSupport.response("bytes=0-10", "application/pdf", (offset, length) -> {
            throw new UnsupportedOperationException("No random access for this datastream");
        });
        Assert.assertNull(response);
    }

    @Test
    public void reportsUnsatisfiableRangeWithTotalSize() {
        Response response = PdfByteRangeSupport.response("bytes=999999-", "application/pdf", this::readRange);
        Assert.assertEquals(416, response.getStatus());
        Assert.assertEquals("bytes */" + linearizedPdf.length, response.getHeaderString("Content-Range"));
    }

    private DatastreamRange readRange(long offset, long length) {
        if (offset > linearizedPdf.length) {
            throw new IllegalArgumentException("Range offset is past end of fixture");
        }
        long actualLength = Math.min(length, linearizedPdf.length - offset);
        return new DatastreamRange(linearizedPdf.length, offset, actualLength,
                new ByteArrayInputStream(linearizedPdf, (int) offset, (int) actualLength));
    }

    private static byte[] body(Response response) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ((StreamingOutput) response.getEntity()).write(output);
        response.close();
        return output.toByteArray();
    }

    private static byte[] slice(int offset, int length) {
        byte[] result = new byte[length];
        System.arraycopy(linearizedPdf, offset, result, 0, length);
        return result;
    }
}
