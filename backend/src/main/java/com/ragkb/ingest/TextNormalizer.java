package com.ragkb.ingest;

import java.util.ArrayList;
import java.util.List;

/**
 * Normalizes extracted text so chunking and offsets are reproducible:
 * CRLF/CR -> LF, strip trailing whitespace per line, collapse runs of blank lines, trim ends.
 */
final class TextNormalizer {

    private TextNormalizer() {
    }

    static String normalize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String unified = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = unified.split("\n", -1);
        List<String> out = new ArrayList<>(lines.length);
        boolean previousBlank = true;
        for (String line : lines) {
            String stripped = line.stripTrailing();
            if (stripped.isEmpty()) {
                if (!previousBlank) {
                    out.add("");
                }
                previousBlank = true;
            } else {
                out.add(stripped);
                previousBlank = false;
            }
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return String.join("\n", out);
    }
}
