package com.projectmemory.search;

import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmbeddingValidatorTest {
    private static final String DIGEST = "sha256:" + "a".repeat(64);

    @Test
    void rejectsWrongDimensionAndNonFiniteNumbers() {
        assertThatThrownBy(() -> EmbeddingValidator.validate(
                new EmbeddingProvider.EmbeddingBatch(DIGEST, List.of(new float[2])), 1, 1024))
                .isInstanceOf(EmbeddingFailure.class);
        float[] invalid = new float[1024]; invalid[0] = Float.NaN;
        assertThatThrownBy(() -> EmbeddingValidator.validate(
                new EmbeddingProvider.EmbeddingBatch(DIGEST, List.of(invalid)), 1, 1024))
                .isInstanceOf(EmbeddingFailure.class);
        assertThatThrownBy(() -> EmbeddingValidator.validate(
                new EmbeddingProvider.EmbeddingBatch(DIGEST, List.of(new float[1024])), 1, 1024))
                .isInstanceOf(EmbeddingFailure.class);
    }

    @Test
    void rejectsMissingOrUnexpectedRevisionAndBatchCount() {
        float[] vector = new float[1024]; vector[0] = 1;
        assertThatThrownBy(() -> EmbeddingValidator.validate(
                new EmbeddingProvider.EmbeddingBatch("latest", List.of(vector)), 1, 1024))
                .isInstanceOf(EmbeddingFailure.class);
        assertThatThrownBy(() -> EmbeddingValidator.validate(
                new EmbeddingProvider.EmbeddingBatch(DIGEST, List.of(vector)), 2, 1024))
                .isInstanceOf(EmbeddingFailure.class);
    }
}
