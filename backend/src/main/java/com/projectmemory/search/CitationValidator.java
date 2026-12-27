package com.projectmemory.search;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
class CitationValidator {
    // A conservative partial check. It cannot prove semantic entailment.
    private static final Pattern FACT_ANCHORS = Pattern.compile(
            "(?i)\\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday|"
                    + "january|february|march|april|june|july|august|september|october|november|december|"
                    + "\\d+(?:[.,]\\d+)?)\\b");
    private final JsonMapper json = JsonMapper.builder().build();

    AskResponse validate(String raw, EvidenceContextBuilder.EvidenceContext context, boolean indexing) {
        try {
            JsonNode root = json.readTree(raw);
            if (!root.isObject() || !root.path("segments").isArray()) throw invalid();
            String status = root.path("status").asText();
            JsonNode segments = root.path("segments");
            if ("INSUFFICIENT_EVIDENCE".equals(status) && segments.size() == 0) {
                return AskResponse.insufficient(indexing);
            }
            if (!"ANSWERED".equals(status) || segments.isEmpty() || segments.size() > 6) throw invalid();
            Map<String, EvidenceContextBuilder.Evidence> allowed = new HashMap<>();
            context.evidence().forEach(evidence -> allowed.put(evidence.label(), evidence));
            List<AskResponse.Segment> answer = new ArrayList<>();
            int totalCodePoints = 0;
            for (JsonNode segment : segments) {
                String text = segment.path("text").asText().strip();
                int length = text.codePointCount(0, text.length());
                totalCodePoints += length;
                if (length < 3 || length > 400 || totalCodePoints > 1600
                        || text.codePoints().anyMatch(Character::isISOControl)) throw invalid();
                JsonNode references = segment.path("evidence");
                if (!references.isArray() || references.isEmpty() || references.size() > 3) throw invalid();
                List<AskResponse.Citation> citations = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                for (JsonNode reference : references) {
                    String label = reference.path("label").asText();
                    String quote = reference.path("quote").asText().strip();
                    EvidenceContextBuilder.Evidence evidence = allowed.get(label);
                    if (evidence == null || !seen.add(label) || quote.length() < 8
                            || quote.length() > 240 || !evidence.content().contains(quote)) throw invalid();
                    SearchResponse.Hit hit = evidence.hit();
                    citations.add(new AskResponse.Citation(hit.documentId(), hit.filename(),
                            hit.pageNumber(), hit.chunkId(), hit.citationRef(), quote));
                }
                String supportingQuotes = citations.stream().map(AskResponse.Citation::quote)
                        .reduce("", (left, right) -> left + " " + right);
                Set<String> quoteAnchors = new HashSet<>();
                var inQuotes = FACT_ANCHORS.matcher(supportingQuotes);
                while (inQuotes.find()) quoteAnchors.add(inQuotes.group().toLowerCase(Locale.ROOT));
                var anchors = FACT_ANCHORS.matcher(text);
                while (anchors.find()) {
                    if (!quoteAnchors.contains(anchors.group().toLowerCase(Locale.ROOT))) throw invalid();
                }
                answer.add(new AskResponse.Segment(text, List.copyOf(citations)));
            }
            return new AskResponse("ANSWERED", "AI-generated answer. Check the cited source passages.",
                    indexing, List.copyOf(answer));
        } catch (SearchProblem problem) {
            throw problem;
        } catch (RuntimeException failure) {
            throw invalid();
        }
    }

    private SearchProblem invalid() {
        return new SearchProblem(HttpStatus.BAD_GATEWAY, "invalid_model_output",
                "The answer could not be verified. Try again.");
    }
}
