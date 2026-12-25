package com.ragkb.dto;

import java.nio.file.Path;

/**
 * Resolved original file of a document for streaming (not serialized as JSON).
 */
public class DocumentFile {

    private final Path path;
    private final String filename;
    private final String mimeType;
    private final long sizeBytes;

    public DocumentFile(Path path, String filename, String mimeType, long sizeBytes) {
        this.path = path;
        this.filename = filename;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
    }

    public Path getPath() {
        return path;
    }

    public String getFilename() {
        return filename;
    }

    public String getMimeType() {
        return mimeType;
    }

    public long getSizeBytes() {
        return sizeBytes;
    }
}
