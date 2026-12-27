package com.projectmemory.search;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OllamaGenerationProviderTest {
    private GenerationSettings settings(HttpServer server, int timeout) {
        return new GenerationSettings("qwen3:4b-instruct",
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()), timeout,
                384, 1, 0.55);
    }

    @Test
    void sendsBoundedStructuredRequestToLoopbackAndReadsAnswer() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<String> requestBody = new AtomicReference<>();
        server.createContext("/api/generate", exchange -> {
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = "{\"response\":\"{\\\"status\\\":\\\"INSUFFICIENT_EVIDENCE\\\",\\\"segments\\\":[]}\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            String result = new OllamaGenerationProvider(settings(server, 5))
                    .generate("system instruction", "fictional evidence");
            assertThat(result).contains("INSUFFICIENT_EVIDENCE");
            assertThat(requestBody.get()).contains("qwen3:4b-instruct", "system instruction",
                    "fictional evidence", "num_predict", "stream");
        } finally { server.stop(0); }
    }

    @Test
    void limitsConcurrentGenerationAndTimesOutSlowLocalProvider() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        server.createContext("/api/generate", exchange -> {
            entered.countDown();
            try { release.await(5, TimeUnit.SECONDS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            try {
                exchange.sendResponseHeaders(200, 0);
                exchange.close();
            } catch (IOException ignored) { }
        });
        server.start();
        try {
            OllamaGenerationProvider provider = new OllamaGenerationProvider(settings(server, 1));
            CompletableFuture<String> first = CompletableFuture.supplyAsync(
                    () -> provider.generate("system", "fictional evidence"));
            assertThat(entered.await(3, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> provider.generate("system", "another question"))
                    .isInstanceOf(GenerationFailure.class);
            assertThatThrownBy(first::join).hasCauseInstanceOf(GenerationFailure.class)
                    .hasRootCauseMessage("TIMEOUT");
        } finally { release.countDown(); server.stop(0); }
    }
}
