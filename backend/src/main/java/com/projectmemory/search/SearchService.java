package com.projectmemory.search;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
class SearchService {
    private static final String QUERY_INSTRUCTION =
            "Instruct: Retrieve relevant project document passages for this question.\nQuery: ";
    private final SearchAccess access;
    private final SearchRepository repository;
    private final EmbeddingProvider provider;
    private final EmbeddingSettings settings;

    SearchService(SearchAccess access, SearchRepository repository,
            EmbeddingProvider provider, EmbeddingSettings settings) {
        this.access = access;
        this.repository = repository;
        this.provider = provider;
        this.settings = settings;
    }

    SearchResponse search(UUID actor, UUID projectId, SearchRequest request) {
        return retrieve(actor, projectId, request, false);
    }

    SearchResponse retrieveForAsk(UUID actor, UUID projectId, String question) {
        return retrieve(actor, projectId, new SearchRequest(question, 10), true);
    }

    private SearchResponse retrieve(UUID actor, UUID projectId, SearchRequest request, boolean forAsk) {
        String query = request == null || request.query() == null ? "" : request.query().strip();
        if (query.codePointCount(0, query.length()) < 3 || query.codePointCount(0, query.length()) > 500
                || query.codePoints().anyMatch(Character::isISOControl)) {
            throw new SearchProblem(HttpStatus.BAD_REQUEST, "invalid_search_query",
                    "Enter a search query of 3 to 500 characters.");
        }
        int limit = request.limit() == null ? 5 : request.limit();
        if (limit < 1 || limit > 10) throw new SearchProblem(HttpStatus.BAD_REQUEST,
                "invalid_search_limit", "Choose 1 to 10 search results.");
        // This commits membership/rate checks before the external model call.
        if (forAsk) access.beforeAsk(actor, projectId);
        else access.beforeEmbedding(actor, projectId);
        EmbeddingProvider.EmbeddingBatch embedded;
        try {
            embedded = provider.embed(List.of(QUERY_INSTRUCTION + query));
            EmbeddingValidator.validate(embedded, 1, settings.dimensions());
        } catch (EmbeddingFailure failure) {
            throw new SearchProblem(HttpStatus.SERVICE_UNAVAILABLE, "search_unavailable",
                    "Search is temporarily unavailable.");
        } catch (RuntimeException failure) {
            throw new SearchProblem(HttpStatus.SERVICE_UNAVAILABLE, "search_unavailable",
                    "Search is temporarily unavailable.");
        }
        // Membership and RLS context are checked again in a fresh transaction.
        return repository.search(actor, projectId, embedded, limit);
    }
}
