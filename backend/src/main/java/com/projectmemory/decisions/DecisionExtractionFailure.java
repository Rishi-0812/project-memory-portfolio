package com.projectmemory.decisions;

final class DecisionExtractionFailure extends RuntimeException {
    private final String code;
    private final boolean retryable;

    DecisionExtractionFailure(String code, boolean retryable) {
        super(code);
        this.code = code;
        this.retryable = retryable;
    }
    String code() { return code; }
    boolean retryable() { return retryable; }
}
