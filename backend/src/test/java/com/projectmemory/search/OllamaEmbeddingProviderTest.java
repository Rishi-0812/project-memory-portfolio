package com.projectmemory.search;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OllamaEmbeddingProviderTest {
    private static final String DIGEST = "sha256:" + "a".repeat(64);
    private HttpServer server;

    @AfterEach void close() { if (server != null) server.stop(0); }

    @Test
    void sendsExplicitModelAndNoTruncationAndValidatesTheReturnedVector() throws IOException {
        AtomicReference<String> body = new AtomicReference<>();
        start(body, 1024);
        var provider = new OllamaEmbeddingProvider(settings());
        var result = provider.embed(List.of("Fictional project passage"));
        assertThat(result.digest()).isEqualTo(DIGEST);
        assertThat(result.vectors()).hasSize(1);
        assertThat(result.vectors().getFirst()).hasSize(1024);
        assertThat(body.get()).contains("\"model\":\"qwen3-embedding:0.6b\"")
                .contains("\"truncate\":false").contains("\"dimensions\":1024");
    }

    @Test
    void acceptsOllamasBareHexDigestAndNormalizesItForTheVersionedProfile() throws IOException {
        start(new AtomicReference<>(), 1024, DIGEST.substring("sha256:".length()));
        var result = new OllamaEmbeddingProvider(settings()).embed(List.of("Fictional passage"));
        assertThat(result.digest()).isEqualTo(DIGEST);
    }

    @Test
    void rejectsAResponseWithTheWrongDimensionWithoutExposingContent() throws IOException {
        start(new AtomicReference<>(), 2);
        assertThatThrownBy(() -> new OllamaEmbeddingProvider(settings())
                .embed(List.of("Fictional project passage")))
                .isInstanceOf(EmbeddingFailure.class).hasMessage("INVALID_RESPONSE");
    }

    private EmbeddingSettings settings() {
        return new EmbeddingSettings("qwen3-embedding-0.6b-1024-v1", "qwen3-embedding:0.6b",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), 1024, 5, 10);
    }

    private void start(AtomicReference<String> body, int dimensions) throws IOException {
        start(body, dimensions, DIGEST);
    }

    private void start(AtomicReference<String> body, int dimensions, String responseDigest) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> respond(exchange,
                "{\"models\":[{\"name\":\"qwen3-embedding:0.6b\",\"digest\":\"" + responseDigest + "\"}]}"));
        server.createContext("/api/embed", exchange -> {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String values = "1" + ",0".repeat(dimensions - 1);
            respond(exchange, "{\"embeddings\":[[" + values + "]]}");
        });
        server.start();
    }

    private void respond(com.sun.net.httpserver.HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var stream = exchange.getResponseBody()) { stream.write(bytes); }
    }
}
