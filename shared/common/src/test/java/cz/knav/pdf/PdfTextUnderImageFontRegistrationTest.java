package cz.knav.pdf;

import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.pdf.BaseFont;
import org.junit.Test;

import java.awt.Color;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class PdfTextUnderImageFontRegistrationTest {

    @Test
    public void repeatedRegistrationDoesNotRaceWithFontLookup() throws Exception {
        URL fontResource = PdfTextUnderImage.class.getResource(
                "/cz/incad/kramerius/pdf/impl/res/GentiumPlus-R.ttf");
        assertNotNull("bundled test font not found", fontResource);

        Path fontDir = Files.createTempDirectory("kramerius-fonts");
        try {
            for (int i = 0; i < 5; i++) {
                Files.copy(Paths.get(fontResource.toURI()), fontDir.resolve("gentium-" + i + ".ttf"));
            }
            List<String> fontDirectories = Collections.singletonList(fontDir.toString());

            // First registration mirrors startup/service creation.
            PdfTextUnderImage.registerFontDirectories(fontDirectories);

            List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
            AtomicBoolean stop = new AtomicBoolean(false);
            CountDownLatch readerStarted = new CountDownLatch(1);
            Thread reader = new Thread(() -> {
                readerStarted.countDown();
                while (!stop.get() && errors.isEmpty()) {
                    try {
                        FontFactory.getFont("Gentium Plus", BaseFont.IDENTITY_H, BaseFont.EMBEDDED,
                                12f, Font.NORMAL, Color.BLACK);
                        FontFactory.isRegistered("Gentium Plus");
                    } catch (Throwable t) {
                        errors.add(t);
                    }
                }
            });
            reader.start();
            readerStarted.await();
            try {
                // Repeated registration must be a no-op; before the fix each call
                // mutated FontFactory's shared family lists while getFont iterated them.
                for (int i = 0; i < 500 && errors.isEmpty(); i++) {
                    PdfTextUnderImage.registerFontDirectories(fontDirectories);
                }
            } finally {
                stop.set(true);
                reader.join(5000);
            }

            if (!errors.isEmpty()) {
                Throwable first = errors.get(0);
                throw new AssertionError("font registration raced with font lookup: " + first, first);
            }
            assertTrue(errors.isEmpty());
        } finally {
            try (Stream<Path> paths = Files.walk(fontDir)) {
                paths.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }
}
