package com.projectmemory.documents;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocumentChunkerTest {
    private final DocumentChunker chunker = new DocumentChunker();
    private final ProcessingSettings limits = new ProcessingSettings(20, 1000, 20, 16, 5, 60);

    @Test
    void stablePageLocalChunksHaveOffsetsInNormalizedCodePoints() {
        String page = "Alpha beta gamma delta";
        var result = chunker.split(List.of(new PdfTextExtractor.PageText(2, page),
                new PdfTextExtractor.PageText(3, "Second page")), limits);
        assertThat(result).extracting(DocumentChunker.Chunk::ordinal).containsExactly(0, 1, 2);
        assertThat(result).extracting(DocumentChunker.Chunk::pageNumber).containsExactly(2, 2, 3);
        assertThat(result.get(0).content()).isEqualTo("Alpha beta gamma");
        assertThat(result.get(1).content()).isEqualTo("gamma delta");
        for (var chunk : result) {
            String source = chunk.pageNumber() == 2 ? page : "Second page";
            int first = source.offsetByCodePoints(0, chunk.startOffset());
            int last = source.offsetByCodePoints(0, chunk.endOffset());
            assertThat(source.substring(first, last)).isEqualTo(chunk.content());
        }
        assertThat(chunker.split(List.of(new PdfTextExtractor.PageText(2, page),
                new PdfTextExtractor.PageText(3, "Second page")), limits)).isEqualTo(result);
    }

    @Test
    void emptyPagesAndUnicodeKeepStablePageReferences() {
        var result = chunker.split(List.of(new PdfTextExtractor.PageText(1, ""),
                new PdfTextExtractor.PageText(4, "A😀B")), limits);
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().pageNumber()).isEqualTo(4);
        assertThat(result.getFirst().endOffset()).isEqualTo(3);
    }

    @Test
    void tooManyChunksStopsProcessing() {
        var strict = new ProcessingSettings(20, 1000, 1, 16, 5, 60);
        assertThatThrownBy(() -> chunker.split(
                List.of(new PdfTextExtractor.PageText(1, "Alpha beta gamma delta")), strict))
                .isInstanceOf(ProcessingFailure.class).hasMessage("LIMIT_EXCEEDED");
    }
}
