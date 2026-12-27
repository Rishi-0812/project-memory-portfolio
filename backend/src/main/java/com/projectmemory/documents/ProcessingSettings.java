package com.projectmemory.documents;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public record ProcessingSettings(int maxPages, int maxCharacters, int maxChunks,
        int chunkSize, int chunkOverlap, int deadlineSeconds) {
    public ProcessingSettings(
            @Value("${project-memory.documents.processing.max-pages}") int maxPages,
            @Value("${project-memory.documents.processing.max-characters}") int maxCharacters,
            @Value("${project-memory.documents.processing.max-chunks}") int maxChunks,
            @Value("${project-memory.documents.processing.chunk-size}") int chunkSize,
            @Value("${project-memory.documents.processing.chunk-overlap}") int chunkOverlap,
            @Value("${project-memory.documents.processing.deadline-seconds}") int deadlineSeconds) {
        if (maxPages < 1 || maxPages > 1000 || maxCharacters < 1 || maxCharacters > 10_000_000
                || maxChunks < 1 || maxChunks > 2000 || chunkSize < 16 || chunkSize > 2000
                || chunkOverlap < 0 || chunkOverlap >= chunkSize || deadlineSeconds < 1
                || deadlineSeconds > 600) {
            throw new IllegalArgumentException("Invalid document processing limits.");
        }
        this.maxPages = maxPages;
        this.maxCharacters = maxCharacters;
        this.maxChunks = maxChunks;
        this.chunkSize = chunkSize;
        this.chunkOverlap = chunkOverlap;
        this.deadlineSeconds = deadlineSeconds;
    }
}
