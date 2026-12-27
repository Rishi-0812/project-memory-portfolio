package com.projectmemory.documents;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfTextExtractorTest {
    private final PdfTextExtractor extractor = new PdfTextExtractor();
    private final ProcessingSettings limits = new ProcessingSettings(20, 1000, 20, 100, 10, 60);

    private byte[] pdf(String... pages) throws Exception {
        try (PDDocument document = new PDDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (String text : pages) {
                PDPage page = new PDPage();
                document.addPage(page);
                if (!text.isEmpty()) {
                    try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                        content.beginText();
                        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                        content.newLineAtOffset(50, 700);
                        content.showText(text);
                        content.endText();
                    }
                }
            }
            document.save(output);
            return output.toByteArray();
        }
    }

    @Test
    void extractsTextFromItsActualPageAndSkipsEmptyPages() throws Exception {
        var result = extractor.extract(pdf("First page", "", "Third page"), limits,
                Instant.now().plusSeconds(30), () -> { });
        assertThat(result).extracting(PdfTextExtractor.PageText::pageNumber).containsExactly(1, 3);
        assertThat(result).extracting(PdfTextExtractor.PageText::text)
                .containsExactly("First page", "Third page");
    }

    @Test
    void rejectsMalformedPdfAndConfiguredPageOrTextLimits() throws Exception {
        assertThatThrownBy(() -> extractor.extract(new byte[] {1, 2, 3}, limits,
                Instant.now().plusSeconds(30), () -> { }))
                .isInstanceOf(ProcessingFailure.class).hasMessage("INVALID_PDF");
        var onePage = new ProcessingSettings(1, 1000, 20, 100, 10, 60);
        assertThatThrownBy(() -> extractor.extract(pdf("One", "Two"), onePage,
                Instant.now().plusSeconds(30), () -> { }))
                .isInstanceOf(ProcessingFailure.class).hasMessage("LIMIT_EXCEEDED");
        var shortText = new ProcessingSettings(20, 3, 20, 100, 10, 60);
        assertThatThrownBy(() -> extractor.extract(pdf("Long content"), shortText,
                Instant.now().plusSeconds(30), () -> { }))
                .isInstanceOf(ProcessingFailure.class).hasMessage("LIMIT_EXCEEDED");
    }

    @Test
    void deadlineIsCooperativeAtPageBoundaries() throws Exception {
        assertThatThrownBy(() -> extractor.extract(pdf("First"), limits,
                Instant.now().minusSeconds(1), () -> { }))
                .isInstanceOf(ProcessingFailure.class).hasMessage("TIME_LIMIT");
    }
}
