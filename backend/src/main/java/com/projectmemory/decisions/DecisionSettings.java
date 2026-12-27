package com.projectmemory.decisions;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
record DecisionSettings(int maxChunks, int deadlineSeconds) {
    DecisionSettings(@Value("${project-memory.decisions.max-chunks:64}") int maxChunks,
            @Value("${project-memory.decisions.deadline-seconds:900}") int deadlineSeconds) {
        if (maxChunks < 1 || maxChunks > 256 || deadlineSeconds < 60 || deadlineSeconds > 3600)
            throw new IllegalArgumentException("Invalid decision scan limits.");
        this.maxChunks = maxChunks;
        this.deadlineSeconds = deadlineSeconds;
    }
}
