/*
 * Copyright (C) Sep 29, 2023 Pavel Stastny
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package cz.incad.kramerius.rest.apiNew.admin.v70.files;

import cz.incad.kramerius.utils.conf.KConfiguration;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.logging.Logger;

/**
 * Encodes a configured storage root and a relative file path in a download
 * link. The download endpoint validates the root and caller's permissions.
 */
public class DownloadLinkService {

    public static final Logger LOGGER = Logger.getLogger(DownloadLinkService.class.getName());

    private static final String TOKEN_VERSION = "v1";
    public static final String COLLECTIONS_BACKUP_ROOT = "collections-backup";
    public static final String NKP_LOGS_ROOT = "nkp-logs";
    public static final String FOXML_PUBLISHED_ROOT = "foxml-published";

    public static final class DownloadTarget {
        private final File file;
        private final String rootId;

        private DownloadTarget(File file, String rootId) {
            this.file = file;
            this.rootId = rootId;
        }

        public File getFile() { return file; }
        public String getRootId() { return rootId; }
    }

    public String generateDownloadLink(File file, String rootId) {
        try {
            Path root = configuredRoot(rootId);
            Path realFile = file.toPath().toRealPath();
            if (!realFile.startsWith(root) || !Files.isRegularFile(realFile)) {
                throw new IllegalArgumentException("Download file is outside the configured root or is not a regular file");
            }
            String relativePath = root.relativize(realFile).toString().replace(File.separatorChar, '/');
            String encodedPath = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(relativePath.getBytes(StandardCharsets.UTF_8));
            String payload = TOKEN_VERSION + "\n" + rootId + "\n" + encodedPath;
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot create a download link for " + file.getName(), e);
        }
    }

    public DownloadTarget resolveDownloadLink(String link) {
        if (link == null) return null;
        try {
            String payload = new String(Base64.getUrlDecoder().decode(link), StandardCharsets.UTF_8);
            String[] fields = payload.split("\n", 3);
            if (fields.length != 3 || !TOKEN_VERSION.equals(fields[0])) return null;

            String rootId = fields[1];
            Path root = configuredRoot(rootId);
            String relativePath = new String(Base64.getUrlDecoder().decode(fields[2]), StandardCharsets.UTF_8);
            Path relative = Path.of(relativePath);
            if (relative.isAbsolute()) return null;

            Path candidate = root.resolve(relative).normalize();
            if (!candidate.startsWith(root)) return null;
            Path realFile = candidate.toRealPath();
            if (!realFile.startsWith(root) || !Files.isRegularFile(realFile)) return null;
            return new DownloadTarget(realFile.toFile(), rootId);
        } catch (IOException | IllegalArgumentException e) {
            return null;
        }
    }

    private Path configuredRoot(String rootId) throws IOException {
        String rootSetting;
        switch (rootId) {
            case COLLECTIONS_BACKUP_ROOT:
                rootSetting = KConfiguration.getInstance().getProperty("collections.backup.folder");
                break;
            case NKP_LOGS_ROOT:
                rootSetting = KConfiguration.getInstance().getProperty("nkp.logs.folder");
                break;
            case FOXML_PUBLISHED_ROOT:
                String exportRoot = KConfiguration.getInstance().getProperty("export.directory");
                if (exportRoot == null || exportRoot.isBlank()) {
                    throw new IllegalStateException("Missing configuration: export.directory");
                }
                rootSetting = Path.of(exportRoot, "foxml-published").toString();
                break;
            default:
                throw new IllegalArgumentException("Unsupported download root: " + rootId);
        }
        if (rootSetting == null || rootSetting.isBlank()) {
            throw new IllegalStateException("Missing download directory configuration for " + rootId);
        }
        return Path.of(rootSetting).toRealPath();
    }
}
