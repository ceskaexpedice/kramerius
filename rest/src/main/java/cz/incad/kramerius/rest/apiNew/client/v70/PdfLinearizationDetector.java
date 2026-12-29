package cz.incad.kramerius.rest.apiNew.client.v70;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.nio.charset.StandardCharsets;

/**
 * Detects the linearization dictionary at the beginning of a PDF without reading the whole file.
 * This is a header check, not a validation of the PDF's hint tables or linearization correctness.
 */
public final class PdfLinearizationDetector {
    public static final int MAX_HEADER_BYTES = 8192;

    private PdfLinearizationDetector() {
    }

    /** Reads at most {@value #MAX_HEADER_BYTES} bytes and leaves the stream open. */
    public static boolean isLinearized(InputStream input) throws IOException {
        return inspect(input).isLinearized();
    }

    /** Reads the header and returns a replayable stream containing the header and remaining content. */
    public static Inspection inspect(InputStream input) throws IOException {
        if (input == null) return new Inspection(false, null);
        ByteArrayOutputStream header = new ByteArrayOutputStream(MAX_HEADER_BYTES);
        byte[] buffer = new byte[1024];
        while (header.size() < MAX_HEADER_BYTES) {
            int toRead = Math.min(buffer.length, MAX_HEADER_BYTES - header.size());
            int read = input.read(buffer, 0, toRead);
            if (read < 0) break;
            if (read == 0) {
                int oneByte = input.read();
                if (oneByte < 0) break;
                header.write(oneByte);
            } else {
                header.write(buffer, 0, read);
            }
        }
        byte[] prefix = header.toByteArray();
        return new Inspection(hasLinearizationDictionary(prefix), new SequenceInputStream(new ByteArrayInputStream(prefix), input));
    }

    public static final class Inspection {
        private final boolean linearized;
        private final InputStream content;

        private Inspection(boolean linearized, InputStream content) {
            this.linearized = linearized;
            this.content = content;
        }

        public boolean isLinearized() {
            return linearized;
        }

        public InputStream getContent() {
            return content;
        }
    }

    private static boolean hasLinearizationDictionary(byte[] bytes) {
        String source = new String(bytes, StandardCharsets.ISO_8859_1);
        if (!source.startsWith("%PDF-")) return false;

        Token version = token(source, 5);
        if (version == null || !version.value.matches("\\d+\\.\\d+")) return false;
        int position = skipTrivia(source, version.end);
        Token objectNumber = token(source, position);
        if (objectNumber == null || !digits(objectNumber.value)) return false;
        position = skipTrivia(source, objectNumber.end);

        Token generation = token(source, position);
        if (generation == null || !digits(generation.value)) return false;
        position = skipTrivia(source, generation.end);

        Token objectKeyword = token(source, position);
        if (objectKeyword == null || !"obj".equals(objectKeyword.value)) return false;
        position = skipTrivia(source, objectKeyword.end);
        if (!startsWith(source, position, "<<")) return false;

        int dictionaryDepth = 1;
        int arrayDepth = 0;
        for (int i = position + 2; i < source.length();) {
            char current = source.charAt(i);
            if (current == '%') {
                i = skipComment(source, i);
            } else if (current == '(') {
                i = skipLiteralString(source, i);
            } else if (current == '<' && startsWith(source, i, "<<")) {
                dictionaryDepth++;
                i += 2;
            } else if (current == '>' && startsWith(source, i, ">>")) {
                dictionaryDepth--;
                if (dictionaryDepth == 0) return false;
                i += 2;
            } else if (current == '<') {
                i = skipHexString(source, i);
            } else if (current == '[') {
                arrayDepth++;
                i++;
            } else if (current == ']') {
                arrayDepth = Math.max(0, arrayDepth - 1);
                i++;
            } else if (current == '/' && dictionaryDepth == 1 && arrayDepth == 0) {
                Name name = name(source, i);
                if (name == null) {
                    i++;
                } else if ("Linearized".equals(name.value)) {
                    Token value = token(source, skipTrivia(source, name.end));
                    return value != null && isPositiveNumber(value.value);
                } else {
                    i = name.end;
                }
            } else {
                i++;
            }
        }
        return false;
    }

    private static int skipTrivia(String source, int position) {
        int i = position;
        while (i < source.length()) {
            char c = source.charAt(i);
            if (isWhitespace(c)) {
                i++;
            } else if (c == '%') {
                i = skipComment(source, i);
            } else {
                break;
            }
        }
        return i;
    }

    private static int skipComment(String source, int position) {
        int i = position;
        while (i < source.length() && source.charAt(i) != '\r' && source.charAt(i) != '\n') i++;
        return i;
    }

    private static int skipLiteralString(String source, int position) {
        int nesting = 1;
        int i = position + 1;
        while (i < source.length() && nesting > 0) {
            char c = source.charAt(i++);
            if (c == '\\') {
                if (i < source.length()) i++;
            } else if (c == '(') {
                nesting++;
            } else if (c == ')') {
                nesting--;
            }
        }
        return i;
    }

    private static int skipHexString(String source, int position) {
        int i = position + 1;
        while (i < source.length() && source.charAt(i) != '>') i++;
        return Math.min(source.length(), i + 1);
    }

    private static Token token(String source, int position) {
        int start = skipTrivia(source, position);
        int end = start;
        while (end < source.length() && !isDelimiter(source.charAt(end))) end++;
        return start == end ? null : new Token(source.substring(start, end), end);
    }

    private static Name name(String source, int position) {
        int i = position + 1;
        StringBuilder decoded = new StringBuilder();
        while (i < source.length() && !isDelimiter(source.charAt(i))) {
            char c = source.charAt(i++);
            if (c == '#' && i + 1 < source.length()) {
                int high = hex(source.charAt(i));
                int low = hex(source.charAt(i + 1));
                if (high >= 0 && low >= 0) {
                    decoded.append((char) ((high << 4) + low));
                    i += 2;
                    continue;
                }
            }
            decoded.append(c);
        }
        return i == position + 1 ? null : new Name(decoded.toString(), i);
    }

    private static boolean isPositiveNumber(String value) {
        try {
            return Double.parseDouble(value) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private static boolean digits(String value) {
        if (value.isEmpty()) return false;
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) return false;
        }
        return true;
    }

    private static boolean isWhitespace(char c) {
        return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32;
    }

    private static boolean isDelimiter(char c) {
        return isWhitespace(c) || "()<>[]{}/%".indexOf(c) >= 0;
    }

    private static boolean startsWith(String source, int position, String value) {
        return position >= 0 && position + value.length() <= source.length() && source.startsWith(value, position);
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') return c - '0';
        if (c >= 'a' && c <= 'f') return c - 'a' + 10;
        if (c >= 'A' && c <= 'F') return c - 'A' + 10;
        return -1;
    }

    private static final class Token {
        private final String value;
        private final int end;

        private Token(String value, int end) {
            this.value = value;
            this.end = end;
        }
    }

    private static final class Name {
        private final String value;
        private final int end;

        private Name(String value, int end) {
            this.value = value;
            this.end = end;
        }
    }
}
