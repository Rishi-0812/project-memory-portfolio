package com.projectmemory.search;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class OllamaEmbeddingProvider implements EmbeddingProvider {
    private final EmbeddingSettings settings;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();

    OllamaEmbeddingProvider(EmbeddingSettings settings) {
        this.settings = settings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    @Override
    public EmbeddingBatch embed(List<String> texts) {
        if (texts == null || texts.isEmpty() || texts.size() > 8) {
            throw new EmbeddingFailure("INVALID_RESPONSE", false);
        }
        try {
            String digest = modelDigest();
            var request = HttpRequest.newBuilder(settings.endpoint().resolve("/api/embed"))
                    .timeout(Duration.ofSeconds(settings.requestTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                            "model", settings.model(), "input", texts,
                            "truncate", false, "dimensions", settings.dimensions()))))
                    .build();
            var response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) throw new EmbeddingFailure("OLLAMA_UNAVAILABLE", true);
            JsonNode root = json.readTree(response.body());
            JsonNode vectorsNode = root.path("embeddings");
            if (!vectorsNode.isArray() || vectorsNode.size() != texts.size()) {
                throw new EmbeddingFailure("INVALID_RESPONSE", false);
            }
            List<float[]> vectors = new ArrayList<>();
            for (JsonNode values : vectorsNode) {
                if (!values.isArray() || values.size() != settings.dimensions()) {
                    throw new EmbeddingFailure("INVALID_RESPONSE", false);
                }
                float[] vector = new float[values.size()];
                for (int index = 0; index < values.size(); index++) {
                    if (!values.get(index).isNumber()) throw new EmbeddingFailure("INVALID_RESPONSE", false);
                    vector[index] = values.get(index).floatValue();
                }
                vectors.add(vector);
            }
            EmbeddingBatch batch = new EmbeddingBatch(digest, vectors);
            EmbeddingValidator.validate(batch, texts.size(), settings.dimensions());
            return batch;
        } catch (EmbeddingFailure failure) {
            throw failure;
        } catch (IOException failure) {
            throw new EmbeddingFailure("OLLAMA_UNAVAILABLE", true);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new EmbeddingFailure("OLLAMA_UNAVAILABLE", true);
        } catch (RuntimeException failure) {
            throw new EmbeddingFailure("INVALID_RESPONSE", false);
        }
    }

    private String modelDigest() throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(settings.endpoint().resolve("/api/tags"))
                .timeout(Duration.ofSeconds(settings.requestTimeoutSeconds())).GET().build();
        var response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new EmbeddingFailure("OLLAMA_UNAVAILABLE", true);
        for (JsonNode model : json.readTree(response.body()).path("models")) {
            if (settings.model().equals(model.path("name").asText())) {
                String digest = model.path("digest").asText();
                if (digest.matches("sha256:[0-9a-f]{64}")) return digest;
                // Ollama's /api/tags also reports the same SHA-256 as bare hex.
                if (digest.matches("[0-9a-f]{64}")) return "sha256:" + digest;
            }
        }
        throw new EmbeddingFailure("MODEL_MISMATCH", false);
    }
}
