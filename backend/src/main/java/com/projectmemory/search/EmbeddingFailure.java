package com.projectmemory.search;

final class EmbeddingFailure extends RuntimeException {
    private final String code;
    private final boolean retryable;

    EmbeddingFailure(String code, boolean retryable) {
        super(code);
        this.code = code;
        this.retryable = retryable;
    }

    String code() { return code; }
    boolean retryable() { return retryable; }
}
