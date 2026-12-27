package com.projectmemory.documents;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

@Component
class PdfTextExtractor {
    record PageText(int pageNumber, String text) { }

    List<PageText> extract(byte[] pdf, ProcessingSettings limits, Instant deadline, Runnable checkpoint) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            if (document.isEncrypted() || document.getNumberOfPages() < 1) {
                throw new ProcessingFailure("INVALID_PDF", false);
            }
            if (document.getNumberOfPages() > limits.maxPages()) {
                throw new ProcessingFailure("LIMIT_EXCEEDED", false);
            }
            PDFTextStripper stripper = new PDFTextStripper();
            List<PageText> pages = new ArrayList<>();
            int characters = 0;
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                check(deadline, checkpoint);
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String normalized = normalize(stripper.getText(document));
                characters += normalized.codePointCount(0, normalized.length());
                if (characters > limits.maxCharacters()) {
                    throw new ProcessingFailure("LIMIT_EXCEEDED", false);
                }
                if (!normalized.isEmpty()) pages.add(new PageText(page, normalized));
                check(deadline, checkpoint);
            }
            return pages;
        } catch (IOException invalid) {
            throw new ProcessingFailure("INVALID_PDF", false);
        }
    }

    static String normalize(String value) {
        return value.replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u00a0', ' ').replaceAll("[\\t\\f ]+", " ").strip();
    }

    private void check(Instant deadline, Runnable checkpoint) {
        if (!Instant.now().isBefore(deadline)) throw new ProcessingFailure("TIME_LIMIT", false);
        checkpoint.run();
    }
}
