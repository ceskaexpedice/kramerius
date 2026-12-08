package org.kramerius.genpdf.impl;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Logger;
import java.util.stream.Stream;

/** Frees regenerable permanent PDF cache while preserving a configured disk reserve. */
final class PermanentPdfCacheMaintenance {
    private static final Logger LOGGER = Logger.getLogger(PermanentPdfCacheMaintenance.class.getName());

    void ensureFreeSpace(Path root, long reserveBytes, int expirationHours) throws IOException {
        if (reserveBytes < 0) {
            throw new IllegalArgumentException("reserveBytes must not be negative");
        }
        if (!Files.exists(root)) return;

        List<CacheFile> cachedPdfs = findCachedPdfs(root);
        cachedPdfs.sort(Comparator.comparingLong(CacheFile::getLastModifiedMillis));

        long expirationThreshold = Instant.now().minus(expirationHours, ChronoUnit.HOURS).toEpochMilli();
        for (CacheFile cachedPdf : cachedPdfs) {
            if (cachedPdf.lastModifiedMillis < expirationThreshold) {
                deleteCachePdf(root, cachedPdf.path);
            }
        }

        long usableBytes = Files.getFileStore(root).getUsableSpace();
        if (usableBytes < reserveBytes) {
            for (CacheFile cachedPdf : cachedPdfs) {
                if (cachedPdf.lastModifiedMillis >= expirationThreshold && Files.exists(cachedPdf.path)) {
                    deleteCachePdf(root, cachedPdf.path);
                    usableBytes = Files.getFileStore(root).getUsableSpace();
                    if (usableBytes >= reserveBytes) break;
                }
            }
        }

        if (usableBytes < reserveBytes) {
            throw new IOException("Permanent PDF cache was evicted, but free space is still below the configured reserve: "
                    + formatGib(usableBytes) + " GiB available, " + formatGib(reserveBytes) + " GiB required");
        }
    }

    private static String formatGib(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.2f", bytes / (1024.0 * 1024.0 * 1024.0));
    }

    private static List<CacheFile> findCachedPdfs(Path root) throws IOException {
        List<CacheFile> cachedPdfs = new ArrayList<CacheFile>();
        try (Stream<Path> paths = Files.walk(root)) {
            paths.filter(Files::isRegularFile)
                    .filter(PermanentPdfCacheMaintenance::isPdf)
                    .forEach(path -> {
                        try {
                            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class);
                            cachedPdfs.add(new CacheFile(path, attributes.lastModifiedTime().toMillis()));
                        } catch (IOException e) {
                            LOGGER.warning("Cannot read permanent PDF cache metadata for " + path + ": " + e.getMessage());
                        }
                    });
        }
        return cachedPdfs;
    }

    private static boolean isPdf(Path path) {
        return path.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf");
    }

    private static void deleteCachePdf(Path root, Path pdf) throws IOException {
        if (!Files.deleteIfExists(pdf)) return;
        LOGGER.info("Evicted regenerable permanent PDF cache " + pdf);

        Path parent = pdf.getParent();
        boolean anotherPdfExists;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent, "*.pdf")) {
            anotherPdfExists = entries.iterator().hasNext();
        }
        if (!anotherPdfExists) {
            Files.deleteIfExists(parent.resolve("_pid_"));
        }

        while (parent != null && !parent.equals(root)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(parent)) {
                if (entries.iterator().hasNext()) break;
            }
            Files.deleteIfExists(parent);
            parent = parent.getParent();
        }
    }

    private static final class CacheFile {
        private final Path path;
        private final long lastModifiedMillis;

        private CacheFile(Path path, long lastModifiedMillis) {
            this.path = path;
            this.lastModifiedMillis = lastModifiedMillis;
        }

        private long getLastModifiedMillis() {
            return lastModifiedMillis;
        }
    }
}
