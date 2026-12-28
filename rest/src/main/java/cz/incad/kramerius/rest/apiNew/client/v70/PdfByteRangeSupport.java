package cz.incad.kramerius.rest.apiNew.client.v70;

import org.apache.commons.io.IOUtils;
import org.ceskaexpedice.akubra.DatastreamRange;

import javax.ws.rs.core.Response;
import javax.ws.rs.core.StreamingOutput;
import java.io.IOException;
import java.io.InputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HTTP byte-range responses for PDF datastreams backed by Akubra range reads. */
final class PdfByteRangeSupport {
    private static final Pattern SINGLE_RANGE = Pattern.compile("bytes=(\\d*)-(\\d*)");

    private PdfByteRangeSupport() {
    }

    static Response response(String rangeHeader, String mimeType, RangeReader rangeReader) {
        return response(rangeHeader, mimeType, rangeReader, isLinearized(rangeReader));
    }

    static Response response(String rangeHeader, String mimeType, RangeReader rangeReader, Boolean linearized) {
        if (rangeHeader != null && "bytes=0-".equals(rangeHeader.trim())) {
            return null;
        }
        Matcher matcher = rangeHeader == null ? null : SINGLE_RANGE.matcher(rangeHeader.trim());
        if (matcher == null || !matcher.matches() || (matcher.group(1).isEmpty() && matcher.group(2).isEmpty())) {
            return null;
        }

        try {
            long offset;
            long requestedLength;
            if (matcher.group(1).isEmpty()) {
                long suffixLength = Long.parseLong(matcher.group(2));
                try (DatastreamRange sizeProbe = rangeReader.read(0, 0)) {
                    if (sizeProbe == null) return null;
                    if (suffixLength == 0 || sizeProbe.getTotalSize() == 0) {
                        return unsatisfiable(sizeProbe.getTotalSize(), linearized);
                    }
                    requestedLength = Math.min(suffixLength, sizeProbe.getTotalSize());
                    offset = sizeProbe.getTotalSize() - requestedLength;
                }
            } else {
                offset = Long.parseLong(matcher.group(1));
                if (matcher.group(2).isEmpty()) {
                    requestedLength = Long.MAX_VALUE;
                } else {
                    long end = Long.parseLong(matcher.group(2));
                    if (end < offset) return unsatisfiable(rangeReader, linearized);
                    requestedLength = end - offset == Long.MAX_VALUE ? Long.MAX_VALUE : end - offset + 1;
                }
            }

            DatastreamRange range = rangeReader.read(offset, requestedLength);
            if (range == null) return null;
            if (offset >= range.getTotalSize()) {
                long totalSize = range.getTotalSize();
                range.close();
                return unsatisfiable(totalSize, linearized);
            }
            long end = offset + range.getLength() - 1;
            StreamingOutput body = output -> {
                try (DatastreamRange closeableRange = range; InputStream input = closeableRange.getInputStream()) {
                    IOUtils.copy(input, output);
                }
            };
            return Response.status(206)
                    .entity(body)
                    .type(mimeType)
                    .header("Accept-Ranges", "bytes")
                    .header("X-PDF-Linearized", headerValue(linearized))
                    .header("Content-Length", range.getLength())
                    .header("Content-Range", String.format("bytes %d-%d/%d", offset, end, range.getTotalSize()))
                    .build();
        } catch (UnsupportedOperationException e) {
            // Embedded FOXML streams and non-managed datastreams keep the existing full-stream behavior.
            return null;
        } catch (IllegalArgumentException e) {
            return unsatisfiable(rangeReader, linearized);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to close PDF byte range", e);
        }
    }

    static Long totalSize(RangeReader rangeReader) {
        try (DatastreamRange probe = rangeReader.read(0, 0)) {
            return probe == null ? null : probe.getTotalSize();
        } catch (UnsupportedOperationException e) {
            return null;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to close PDF byte range probe", e);
        }
    }

    static Boolean isLinearized(RangeReader rangeReader) {
        try (DatastreamRange header = rangeReader.read(0, PdfLinearizationDetector.MAX_HEADER_BYTES)) {
            return header == null ? null : PdfLinearizationDetector.isLinearized(header.getInputStream());
        } catch (UnsupportedOperationException e) {
            return null;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to close PDF header range", e);
        }
    }

    static String headerValue(Boolean linearized) {
        return linearized == null ? "unknown" : linearized.toString();
    }

    private static Response unsatisfiable(long totalSize, Boolean linearized) {
        return Response.status(416)
                .header("Content-Range", "bytes */" + totalSize)
                .header("Accept-Ranges", "bytes")
                .header("X-PDF-Linearized", headerValue(linearized))
                .build();
    }

    private static Response unsatisfiable(RangeReader rangeReader, Boolean linearized) {
        Long totalSize = totalSize(rangeReader);
        return totalSize == null
                ? Response.status(416).header("X-PDF-Linearized", headerValue(linearized)).build()
                : unsatisfiable(totalSize, linearized);
    }

    @FunctionalInterface
    interface RangeReader {
        DatastreamRange read(long offset, long length);
    }
}
