package com.projectmemory.search;

import java.util.List;

interface EmbeddingProvider {
    EmbeddingBatch embed(List<String> texts);

    record EmbeddingBatch(String digest, List<float[]> vectors) { }
}
