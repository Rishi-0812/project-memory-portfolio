package com.projectmemory.search;

import java.util.List;

final class EmbeddingValidator {
    private EmbeddingValidator() { }

    static void validate(EmbeddingProvider.EmbeddingBatch batch, int expectedCount, int dimensions) {
        if (batch == null || batch.digest() == null
                || !batch.digest().matches("sha256:[0-9a-f]{64}")
                || batch.vectors() == null || batch.vectors().size() != expectedCount) {
            throw new EmbeddingFailure("INVALID_RESPONSE", false);
        }
        for (float[] vector : batch.vectors()) {
            if (vector == null || vector.length != dimensions) {
                throw new EmbeddingFailure("INVALID_RESPONSE", false);
            }
            double squaredLength = 0;
            for (float value : vector) {
                if (!Float.isFinite(value)) throw new EmbeddingFailure("INVALID_RESPONSE", false);
                squaredLength += (double) value * value;
            }
            if (!Double.isFinite(squaredLength) || squaredLength <= 0) {
                throw new EmbeddingFailure("INVALID_RESPONSE", false);
            }
        }
    }
}
