package com.projectmemory.decisions;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DecisionCandidateValidatorTest {
    private final DecisionCandidateValidator validator = new DecisionCandidateValidator();
    private final DecisionJobRepository.Chunk source = new DecisionJobRepository.Chunk(
            UUID.randomUUID(), 0, 2, "The team decided to exclude payments from the MVP.");

    @Test void acceptsExactEvidenceAndKeepsUncertaintyUnverified() {
        String raw = """
                {"candidates":[{"title":"Exclude payments","statement":"Exclude payments from the MVP.",
                "classification":"UNCERTAIN","evidence":[{"label":"C1",
                "quote":"decided to exclude payments"}]}]}
                """;
        var result = validator.validate(raw, List.of(source));
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().classification()).isEqualTo("UNCERTAIN");
        assertThat(result.getFirst().evidence().getFirst().chunkId()).isEqualTo(source.id());
        assertThat(result.getFirst().hash()).matches("[0-9a-f]{64}");
    }

    @Test void rejectsFabricatedLabelsAndQuotes() {
        for (String reference : List.of(
                "{\"label\":\"C9\",\"quote\":\"decided to exclude payments\"}",
                "{\"label\":\"C1\",\"quote\":\"approved a private credential\"}")) {
            String raw = "{\"candidates\":[{\"title\":\"Exclude payments\","
                    + "\"statement\":\"Exclude payments from the MVP.\","
                    + "\"classification\":\"DECISION\",\"evidence\":[" + reference + "]}]}";
            assertThatThrownBy(() -> validator.validate(raw, List.of(source)))
                    .isInstanceOf(DecisionExtractionFailure.class);
        }
    }

    @Test void filtersNonDecisionsAndRejectsUnboundedOutput() {
        assertThat(validator.validate("{\"candidates\":[{\"classification\":\"NON_DECISION\"}]}",
                List.of(source))).isEmpty();
        assertThatThrownBy(() -> validator.validate("{\"candidates\":[{},{},{}]}", List.of(source)))
                .isInstanceOf(DecisionExtractionFailure.class);
    }
}
