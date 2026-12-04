package org.kramerius.cleanup;

import cz.inovatika.dochub.CleanupStrategy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.logging.Logger;

/**
 * Deletes the oldest cache files only until the configured size limit is met.
 */
public class SizeLimitCleanupStrategy implements CleanupStrategy {

    public static final Logger LOGGER = Logger.getLogger(SizeLimitCleanupStrategy.class.getName());

    private final long maxSpaceBytes;
    private final Path rootPath;
    private final Set<Path> filesToDelete = new HashSet<>();
    private boolean calculated;

    public SizeLimitCleanupStrategy(long maxSpaceBytes, Path rootPath) throws IOException {
        if (maxSpaceBytes < 0) {
            throw new IllegalArgumentException("maxSpaceBytes must not be negative");
        }
        this.maxSpaceBytes = maxSpaceBytes;
        this.rootPath = rootPath;
    }

    private synchronized void calculateDeletions() {
        if (calculated) return;

        List<FileMeta> allFiles = new ArrayList<>();
        try (java.util.stream.Stream<Path> paths = Files.walk(rootPath)) {
            paths.filter(Files::isRegularFile)
                    .filter(p -> !p.getFileName().toString().equals(".permanent-content.lock"))
                    .filter(p -> {
                        Path relativePath = rootPath.relativize(p);
                        return java.util.stream.StreamSupport.stream(relativePath.spliterator(), false)
                                .noneMatch(component -> component.toString().equals("users"));
                    })
                    .forEach(p -> {
                        try {
                            BasicFileAttributes attrs = Files.readAttributes(p, BasicFileAttributes.class);
                            allFiles.add(new FileMeta(p, attrs.size(), attrs.lastModifiedTime().toMillis()));
                        } catch (IOException e) {
                            LOGGER.warning("Cannot read file attributes for " + p + ": " + e.getMessage());
                        }
                    });
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot scan permanent storage " + rootPath, e);
        }
        calculated = true;

        long currentTotalSize = allFiles.stream().mapToLong(f -> f.size).sum();
        LOGGER.info("Total size of files in " + rootPath + ": " + currentTotalSize
                + " bytes; configured maximum: " + maxSpaceBytes + " bytes");
        if (currentTotalSize <= maxSpaceBytes) {
            LOGGER.info("No files to delete.");
            return;
        }

        allFiles.sort(Comparator.comparingLong(FileMeta::lastModified)
                .thenComparing(file -> file.path.toString()));
        long remainingSize = currentTotalSize;
        for (FileMeta file : allFiles) {
            if (remainingSize <= maxSpaceBytes) break;
            if (filesToDelete.add(file.path)) {
                remainingSize -= file.size;
            }
        }
        LOGGER.info("Number of oldest cache files to delete: " + filesToDelete.size()
                + "; estimated remaining size: " + remainingSize + " bytes");
    }

    @Override
    public boolean shouldDelete(Path file, BasicFileAttributes attrs) {
        calculateDeletions();
        return filesToDelete.contains(file);
    }

    private record FileMeta(Path path, long size, long lastModified) {}
}
