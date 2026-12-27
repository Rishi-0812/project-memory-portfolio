package com.projectmemory.search;

import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Ask-specific schema layered on the shared, bounded local Ollama transport. */
@Component
class OllamaGenerationProvider implements GenerationProvider {
    private final GenerationSettings settings;
    private final SharedOllamaClient client;

    @Autowired
    OllamaGenerationProvider(GenerationSettings settings, SharedOllamaClient client) {
        this.settings = settings;
        this.client = client;
    }

    // Keeps the provider's existing focused HTTP tests independent of Spring wiring.
    OllamaGenerationProvider(GenerationSettings settings) {
        this(settings, new SharedOllamaClient(settings));
    }

    @Override
    public String generate(String systemPrompt, String evidencePrompt) {
        Map<String, Object> segment = Map.of("type", "object", "required", List.of("text", "evidence"),
                "properties", Map.of("text", Map.of("type", "string"),
                        "evidence", Map.of("type", "array", "items", Map.of("type", "object",
                                "required", List.of("label", "quote"), "properties", Map.of(
                                        "label", Map.of("type", "string"),
                                        "quote", Map.of("type", "string"))))));
        Map<String, Object> schema = Map.of("type", "object", "required", List.of("status", "segments"),
                "properties", Map.of("status", Map.of("type", "string",
                                "enum", List.of("ANSWERED", "INSUFFICIENT_EVIDENCE")),
                        "segments", Map.of("type", "array", "items", segment)));
        return client.generateStructured(systemPrompt, evidencePrompt, schema, settings.maxOutputTokens());
    }
}
