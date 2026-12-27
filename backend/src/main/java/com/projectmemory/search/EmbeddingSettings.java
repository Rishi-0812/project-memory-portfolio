package com.projectmemory.search;

import java.net.URI;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
record EmbeddingSettings(String profileId, String model, URI endpoint, int dimensions,
        int requestTimeoutSeconds, int deadlineSeconds) {
    @Autowired
    EmbeddingSettings(
            @Value("${project-memory.embeddings.profile-id:qwen3-embedding-0.6b-1024-v1}") String profileId,
            @Value("${project-memory.embeddings.model:qwen3-embedding:0.6b}") String model,
            @Value("${project-memory.embeddings.endpoint:http://127.0.0.1:11434}") URI endpoint,
            @Value("${project-memory.embeddings.request-timeout-seconds:30}") int requestTimeoutSeconds,
            @Value("${project-memory.embeddings.deadline-seconds:600}") int deadlineSeconds) {
        this(profileId, model, endpoint, 1024, requestTimeoutSeconds, deadlineSeconds);
    }

    EmbeddingSettings {
        if (profileId.isBlank() || model.isBlank() || endpoint.getHost() == null
                || !("http".equals(endpoint.getScheme()) || "https".equals(endpoint.getScheme()))
                || requestTimeoutSeconds < 1 || requestTimeoutSeconds > 120
                || deadlineSeconds < requestTimeoutSeconds || deadlineSeconds > 3600) {
            throw new IllegalArgumentException("Invalid embedding configuration.");
        }
    }
}
