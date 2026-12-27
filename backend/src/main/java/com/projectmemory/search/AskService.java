package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class AskService {
    private final SearchService search;
    private final SearchRepository repository;
    private final EvidenceContextBuilder contextBuilder;
    private final GenerationProvider generator;
    private final CitationValidator validator;

    AskService(SearchService search, SearchRepository repository, EvidenceContextBuilder contextBuilder,
            GenerationProvider generator, CitationValidator validator) {
        this.search = search;
        this.repository = repository;
        this.contextBuilder = contextBuilder;
        this.generator = generator;
        this.validator = validator;
    }

    AskResponse ask(UUID actor, UUID projectId, AskRequest request) {
        String question = request == null || request.question() == null ? "" : request.question().strip();
        int length = question.codePointCount(0, question.length());
        if (length < 3 || length > 500 || question.codePoints().anyMatch(Character::isISOControl)) {
            throw new SearchProblem(HttpStatus.BAD_REQUEST, "invalid_question",
                    "Enter a question of 3 to 500 characters.");
        }
        SearchResponse candidates = search.retrieveForAsk(actor, projectId, question);
        boolean indexing = candidates.pendingDocuments() > 0;
        EvidenceContextBuilder.EvidenceContext context = contextBuilder.build(question, candidates.hits());
        if (context.evidence().isEmpty()) return AskResponse.insufficient(indexing);

        String generated;
        try {
            generated = generator.generate(EvidenceContextBuilder.SYSTEM_PROMPT, context.prompt());
        } catch (GenerationFailure failure) {
            HttpStatus status = "TIMEOUT".equals(failure.code()) ? HttpStatus.GATEWAY_TIMEOUT
                    : "INVALID_RESPONSE".equals(failure.code()) ? HttpStatus.BAD_GATEWAY
                    : HttpStatus.SERVICE_UNAVAILABLE;
            throw new SearchProblem(status, "generation_unavailable",
                    "The local answer model is temporarily unavailable.");
        }
        AskResponse answer = validator.validate(generated, context, indexing);
        // A model call may outlive a membership or document. Never return stale evidence.
        List<SearchResponse.Hit> selected = context.evidence().stream()
                .map(EvidenceContextBuilder.Evidence::hit).toList();
        repository.requireVisibleEvidence(actor, projectId, selected);
        return answer;
    }
}
