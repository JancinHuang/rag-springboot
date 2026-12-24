package com.ragkb.ingest;

import java.util.List;

/**
 * Result of parsing a document: normalized text plus non-fatal parse warnings (logged, not persisted).
 */
public class ParsedDocument {

    private final String text;
    private final List<String> warnings;

    public ParsedDocument(String text, List<String> warnings) {
        this.text = text;
        this.warnings = warnings;
    }

    public String getText() {
        return text;
    }

    public List<String> getWarnings() {
        return warnings;
    }
}
