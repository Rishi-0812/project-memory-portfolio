package com.projectmemory.search;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class SharedOllamaClient {
    private static final int MAX_RESPONSE_BYTES = 32_768;
    private final GenerationSettings settings;
    private final Semaphore permits;
    private final HttpClient http;
    private final JsonMapper json = JsonMapper.builder().build();

    SharedOllamaClient(GenerationSettings settings) {
        this.settings = settings;
        this.permits = new Semaphore(settings.maxConcurrent());
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    /** Shared transport and semaphore for interactive Ask and background extraction. */
    public String generateStructured(String systemPrompt, String evidencePrompt,
            Map<String, Object> schema, int maxOutputTokens) {
        if (maxOutputTokens < 64 || maxOutputTokens > 1024) throw new IllegalArgumentException("Invalid output limit.");
        if (!permits.tryAcquire()) throw new GenerationFailure("BUSY");
        boolean delegated = false;
        try {
            String body = json.writeValueAsString(Map.of(
                    "model", settings.model(), "system", systemPrompt, "prompt", evidencePrompt,
                    "format", schema, "stream", false,
                    "options", Map.of("temperature", 0, "num_ctx", 8192,
                            "num_predict", maxOutputTokens)));
            HttpRequest request = HttpRequest.newBuilder(settings.endpoint().resolve("/api/generate"))
                    .timeout(Duration.ofSeconds(settings.timeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            // The request timeout may end when headers arrive. Bound the body read too.
            CompletableFuture<String> call = new CompletableFuture<>();
            Thread worker = Thread.ofVirtual().start(() -> {
                try { call.complete(sendAndRead(request)); }
                catch (RuntimeException failure) { call.completeExceptionally(failure); }
                finally { permits.release(); }
            });
            delegated = true;
            try {
                return call.get(settings.timeoutSeconds(), TimeUnit.SECONDS);
            } catch (TimeoutException failure) {
                worker.interrupt();
                throw new GenerationFailure("TIMEOUT");
            } catch (InterruptedException failure) {
                worker.interrupt();
                Thread.currentThread().interrupt();
                throw new GenerationFailure("UNAVAILABLE");
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof GenerationFailure known) throw known;
                throw new GenerationFailure("UNAVAILABLE");
            }
        } catch (GenerationFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new GenerationFailure("INVALID_RESPONSE");
        } finally {
            // On timeout the worker retains its permit until it actually exits.
            if (!delegated) permits.release();
        }
    }

    public String modelTag() { return settings.model(); }

    private String sendAndRead(HttpRequest request) {
        try {
            HttpResponse<java.io.InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                if (response.statusCode() != 200) throw new GenerationFailure("UNAVAILABLE");
                byte[] bytes = input.readNBytes(MAX_RESPONSE_BYTES + 1);
                if (bytes.length > MAX_RESPONSE_BYTES) throw new GenerationFailure("INVALID_RESPONSE");
                JsonNode root = json.readTree(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
                String content = root.path("response").asText();
                if (content.isBlank() || content.length() > 16_000) {
                    throw new GenerationFailure("INVALID_RESPONSE");
                }
                return content;
            }
        } catch (GenerationFailure failure) {
            throw failure;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new GenerationFailure("UNAVAILABLE");
        } catch (HttpTimeoutException failure) {
            throw new GenerationFailure("TIMEOUT");
        } catch (IOException failure) {
            throw new GenerationFailure("UNAVAILABLE");
        } catch (RuntimeException failure) {
            throw new GenerationFailure("INVALID_RESPONSE");
        }
    }
}
