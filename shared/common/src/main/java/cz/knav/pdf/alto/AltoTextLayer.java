package cz.knav.pdf.alto;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Parsed, PDF-independent representation of one ALTO page's text layer. */
public final class AltoTextLayer {
    private final float width;
    private final float height;
    private final List<TextRun> runs;

    public AltoTextLayer(float width, float height, List<TextRun> runs) {
        this.width = width;
        this.height = height;
        this.runs = Collections.unmodifiableList(new ArrayList<TextRun>(runs));
    }

    public float getWidth() { return width; }
    public float getHeight() { return height; }
    public List<TextRun> getRuns() { return runs; }

    public static final class TextRun {
        private final String text;
        private final float x;
        private final float y;
        private final float width;
        private final float height;
        private final float rotation;
        private final String fontFamily;
        private final float fontSize;
        private final boolean bold;
        private final boolean italic;
        private final boolean underline;

        public TextRun(String text, float x, float y, float width, float height,
                       float rotation, String fontFamily, float fontSize,
                       boolean bold, boolean italic, boolean underline) {
            this.text = text;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.rotation = rotation;
            this.fontFamily = fontFamily;
            this.fontSize = fontSize;
            this.bold = bold;
            this.italic = italic;
            this.underline = underline;
        }

        public String getText() { return text; }
        public float getX() { return x; }
        public float getY() { return y; }
        public float getWidth() { return width; }
        public float getHeight() { return height; }
        public float getRotation() { return rotation; }
        public String getFontFamily() { return fontFamily; }
        public float getFontSize() { return fontSize; }
        public boolean isBold() { return bold; }
        public boolean isItalic() { return italic; }
        public boolean isUnderline() { return underline; }
    }
}
