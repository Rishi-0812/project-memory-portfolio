package com.projectmemory.auth;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class VerificationTokenGeneratorTest {

    private final VerificationTokenGenerator generator = new VerificationTokenGenerator();

    @Test
    void generatesUnpredictableUrlSafeTokensAndStableHashes() {
        Set<String> rawTokens = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String raw = generator.generate();
            assertThat(raw).matches("[A-Za-z0-9_-]{43}");
            assertThat(generator.hash(raw)).matches("[0-9a-f]{64}").isNotEqualTo(raw);
            assertThat(generator.hash(raw)).isEqualTo(generator.hash(raw));
            rawTokens.add(raw);
        }
        assertThat(rawTokens).hasSize(100);
    }
}
