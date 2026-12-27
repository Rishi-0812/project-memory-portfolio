package com.projectmemory.decisions;

import java.util.List;

interface DecisionExtractionProvider {
    String profile();
    List<DecisionCandidate> extract(List<DecisionJobRepository.Chunk> chunks);
}
