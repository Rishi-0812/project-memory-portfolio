package com.projectmemory.documents;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

@Component
class DocumentChunker {
    record Chunk(int ordinal, int pageNumber, int startOffset, int endOffset, String content) { }

    List<Chunk> split(List<PdfTextExtractor.PageText> pages, ProcessingSettings limits) {
        List<Chunk> chunks = new ArrayList<>();
        for (var page : pages) {
            int[] points = page.text().codePoints().toArray();
            int start = 0;
            while (start < points.length) {
                while (start < points.length && Character.isWhitespace(points[start])) start++;
                if (start == points.length) break;
                int end = Math.min(start + limits.chunkSize(), points.length);
                if (end < points.length) {
                    for (int boundary = end; boundary > start + limits.chunkSize() * 3 / 4; boundary--) {
                        if (Character.isWhitespace(points[boundary - 1])) { end = boundary; break; }
                    }
                }
                while (end > start && Character.isWhitespace(points[end - 1])) end--;
                if (end <= start) end = Math.min(start + limits.chunkSize(), points.length);
                String content = new String(points, start, end - start);
                chunks.add(new Chunk(chunks.size(), page.pageNumber(), start, end, content));
                if (chunks.size() > limits.maxChunks()) throw new ProcessingFailure("LIMIT_EXCEEDED", false);
                if (end >= points.length) break;
                start = Math.max(start + 1, end - limits.chunkOverlap());
            }
        }
        return chunks;
    }
}
