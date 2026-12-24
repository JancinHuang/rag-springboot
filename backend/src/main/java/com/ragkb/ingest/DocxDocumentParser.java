package com.ragkb.ingest;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

/**
 * DOCX text extraction via Apache POI: paragraphs in body order; tables degrade to row text
 * (cells joined by " | "), preserving reading order and dropping table structure.
 */
@Component
public class DocxDocumentParser implements DocumentParser {

    private static final String CELL_SEPARATOR = " | ";

    @Override
    public ParsedDocument parse(Path file) throws IOException {
        List<String> warnings = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        try (InputStream in = Files.newInputStream(file);
             XWPFDocument document = new XWPFDocument(in)) {
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String line = paragraph.getText();
                    if (line != null && !line.isBlank()) {
                        appendLine(text, line);
                    }
                } else if (element instanceof XWPFTable table) {
                    for (XWPFTableRow row : table.getRows()) {
                        List<String> cells = new ArrayList<>();
                        for (XWPFTableCell cell : row.getTableCells()) {
                            String cellText = cell.getText();
                            cells.add(cellText == null ? "" : cellText.replace('\n', ' ').trim());
                        }
                        String rowText = String.join(CELL_SEPARATOR, cells).trim();
                        if (!rowText.isEmpty()) {
                            appendLine(text, rowText);
                        }
                    }
                }
            }
        }
        return new ParsedDocument(TextNormalizer.normalize(text.toString()), warnings);
    }

    private void appendLine(StringBuilder text, String line) {
        if (text.length() > 0) {
            text.append('\n');
        }
        text.append(line);
    }
}
