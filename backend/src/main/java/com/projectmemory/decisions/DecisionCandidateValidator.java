package com.projectmemory.decisions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class DecisionCandidateValidator {
    private final JsonMapper json = JsonMapper.builder().build();

    List<DecisionCandidate> validate(String raw, List<DecisionJobRepository.Chunk> chunks) {
        try {
            JsonNode root = json.readTree(raw);
            JsonNode entries = root.path("candidates");
            if (!root.isObject() || !entries.isArray() || entries.size() > 2) throw invalid();
            Map<String, DecisionJobRepository.Chunk> allowed = new HashMap<>();
            for (int i = 0; i < chunks.size(); i++) allowed.put("C" + (i + 1), chunks.get(i));
            List<DecisionCandidate> result = new ArrayList<>();
            for (JsonNode entry : entries) {
                String kind = entry.path("classification").asText();
                if (!List.of("DECISION", "UNCERTAIN", "NON_DECISION").contains(kind)) throw invalid();
                if ("NON_DECISION".equals(kind)) continue;
                String title = entry.path("title").asText().strip();
                String statement = entry.path("statement").asText().strip();
                if (title.length() < 3 || title.length() > 160
                        || statement.length() < 10 || statement.length() > 1200
                        || title.codePoints().anyMatch(Character::isISOControl)
                        || statement.codePoints().anyMatch(Character::isISOControl)) throw invalid();
                JsonNode references = entry.path("evidence");
                if (!references.isArray() || references.isEmpty() || references.size() > 3) throw invalid();
                Set<String> seen = new HashSet<>();
                List<DecisionCandidate.Source> evidence = new ArrayList<>();
                for (JsonNode reference : references) {
                    String label = reference.path("label").asText();
                    String quote = reference.path("quote").asText().strip();
                    DecisionJobRepository.Chunk source = allowed.get(label);
                    if (source == null || !seen.add(label) || quote.length() < 8
                            || quote.length() > 300 || !source.content().contains(quote)) throw invalid();
                    evidence.add(new DecisionCandidate.Source(source.id(), source.pageNumber(), quote));
                }
                result.add(new DecisionCandidate(title, statement, kind,
                        hash(title, statement), List.copyOf(evidence)));
            }
            return List.copyOf(result);
        } catch (DecisionExtractionFailure failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw invalid();
        }
    }

    private String hash(String title, String statement) {
        String normalized = Normalizer.normalize(title + "\n" + statement, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ");
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable.");
        }
    }

    private DecisionExtractionFailure invalid() {
        return new DecisionExtractionFailure("INVALID_RESPONSE", true);
    }
}
