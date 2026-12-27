package com.projectmemory.search;

import java.net.URI;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
record GenerationSettings(String model, URI endpoint, int timeoutSeconds,
        int maxOutputTokens, int maxConcurrent, double minSimilarity) {
    @Autowired
    GenerationSettings(
            @Value("${project-memory.ask.model:qwen3:4b-instruct}") String model,
            @Value("${project-memory.ask.endpoint:http://127.0.0.1:11434}") URI endpoint,
            @Value("${project-memory.ask.timeout-seconds:90}") int timeoutSeconds,
            @Value("${project-memory.ask.max-output-tokens:384}") int maxOutputTokens,
            @Value("${project-memory.ask.max-concurrent:1}") int maxConcurrent,
            @Value("${project-memory.ask.min-similarity:0.45}") double minSimilarity) {
        this.model = model;
        this.endpoint = endpoint;
        this.timeoutSeconds = timeoutSeconds;
        this.maxOutputTokens = maxOutputTokens;
        this.maxConcurrent = maxConcurrent;
        this.minSimilarity = minSimilarity;
        if (model.isBlank() || endpoint.getHost() == null
                || !("http".equals(endpoint.getScheme()) || "https".equals(endpoint.getScheme()))
                || endpoint.getRawUserInfo() != null || endpoint.getRawQuery() != null
                || endpoint.getRawFragment() != null
                || !("localhost".equalsIgnoreCase(endpoint.getHost())
                    || "127.0.0.1".equals(endpoint.getHost()) || "[::1]".equals(endpoint.getHost()))
                || timeoutSeconds < 1 || timeoutSeconds > 300
                || maxOutputTokens < 64 || maxOutputTokens > 1024
                || maxConcurrent < 1 || maxConcurrent > 4
                || !Double.isFinite(minSimilarity) || minSimilarity < 0 || minSimilarity > 1) {
            throw new IllegalArgumentException("Invalid local generation configuration.");
        }
    }
}
