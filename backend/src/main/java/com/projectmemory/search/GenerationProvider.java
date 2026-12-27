package com.projectmemory.search;

interface GenerationProvider {
    String generate(String systemPrompt, String evidencePrompt);
}
