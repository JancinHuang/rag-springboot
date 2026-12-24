package com.ragkb.ingest;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

/**
 * PDF text extraction via PDFBox. Text only: no OCR and no cross-page table reconstruction.
 * Pages without extractable text are skipped and recorded as parse warnings.
 */
@Component
public class PdfDocumentParser implements DocumentParser {

    @Override
    public ParsedDocument parse(Path file) throws IOException {
        List<String> warnings = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        try (PDDocument document = PDDocument.load(file.toFile())) {
            int pageCount = document.getNumberOfPages();
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                if (pageText == null || pageText.isBlank()) {
                    warnings.add("PDF page " + page + ": no extractable text (skipped)");
                    continue;
                }
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(pageText);
            }
        }
        return new ParsedDocument(TextNormalizer.normalize(text.toString()), warnings);
    }
}
