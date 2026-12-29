package cz.incad.kramerius.rest.apiNew.client.v70;

import org.junit.Assert;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class PdfLinearizationDetectorTest {

    @Test
    public void detectsLinearizationDictionaryInPdfiumFixture() throws Exception {
        try (InputStream input = getClass().getResourceAsStream("linearized.pdf")) {
            Assert.assertNotNull(input);
            Assert.assertTrue(PdfLinearizationDetector.isLinearized(input));
        }
    }

    @Test
    public void doesNotMatchMarkerInsideCommentOrLiteralString() throws Exception {
        String pdf = "%PDF-1.7\n% /Linearized 1\n"
                + "1 0 obj\n<< /Title (/Linearized 1) >>\nendobj\n";
        Assert.assertFalse(PdfLinearizationDetector.isLinearized(
                new ByteArrayInputStream(pdf.getBytes(StandardCharsets.ISO_8859_1))));
    }

    @Test
    public void inspectionPreservesBytesForTheResponseBody() throws Exception {
        byte[] source;
        try (InputStream input = getClass().getResourceAsStream("linearized.pdf")) {
            source = org.apache.commons.io.IOUtils.toByteArray(input);
        }
        PdfLinearizationDetector.Inspection inspection = PdfLinearizationDetector.inspect(new ByteArrayInputStream(source));
        ByteArrayOutputStream replayed = new ByteArrayOutputStream();
        org.apache.commons.io.IOUtils.copy(inspection.getContent(), replayed);

        Assert.assertTrue(inspection.isLinearized());
        Assert.assertArrayEquals(source, replayed.toByteArray());
    }

    @Test
    public void readsOnlyTheConfiguredHeaderLimit() throws Exception {
        byte[] bytes = new byte[PdfLinearizationDetector.MAX_HEADER_BYTES * 2];
        byte[] prefix = "%PDF-1.7\n1 0 obj\n<< /Linearized 1 >>\n".getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(prefix, 0, bytes, 0, prefix.length);
        CountingInputStream input = new CountingInputStream(bytes);

        Assert.assertTrue(PdfLinearizationDetector.isLinearized(input));
        Assert.assertEquals(PdfLinearizationDetector.MAX_HEADER_BYTES, input.getBytesRead());
        Assert.assertFalse(input.isClosed());
    }

    private static final class CountingInputStream extends ByteArrayInputStream {
        private int bytesRead;
        private boolean closed;

        private CountingInputStream(byte[] bytes) {
            super(bytes);
        }

        @Override
        public synchronized int read(byte[] buffer, int offset, int length) {
            int read = super.read(buffer, offset, length);
            if (read > 0) bytesRead += read;
            return read;
        }

        @Override
        public synchronized int read() {
            int read = super.read();
            if (read >= 0) bytesRead++;
            return read;
        }

        @Override
        public void close() throws IOException {
            closed = true;
            super.close();
        }

        private int getBytesRead() {
            return bytesRead;
        }

        private boolean isClosed() {
            return closed;
        }
    }
}
