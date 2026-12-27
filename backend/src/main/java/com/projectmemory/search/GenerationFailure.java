package com.projectmemory.search;

final class GenerationFailure extends RuntimeException {
    private final String code;

    GenerationFailure(String code) {
        super(code);
        this.code = code;
    }

    String code() { return code; }
}
