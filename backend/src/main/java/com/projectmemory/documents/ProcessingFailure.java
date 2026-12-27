package com.projectmemory.documents;

final class ProcessingFailure extends RuntimeException {
    private final String code;
    private final boolean retryable;

    ProcessingFailure(String code, boolean retryable) {
        super(code);
        this.code = code;
        this.retryable = retryable;
    }

    String code() { return code; }
    boolean retryable() { return retryable; }
}
