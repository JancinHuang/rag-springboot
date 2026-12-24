package com.ragkb.ingest;

import java.nio.file.Path;

/**
 * Extracts plain text from an uploaded document.
 */
public interface DocumentParser {

    ParsedDocument parse(Path file) throws Exception;
}
