package com.rupesh.rag.common.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class TokenCounterTest {

    @Test
    void countsWordsAndCharacterPressureWithoutRegexAllocation() {
        assertThat(TokenCounter.estimate(null)).isZero();
        assertThat(TokenCounter.estimate("  \n\t  ")).isZero();
        assertThat(TokenCounter.estimate("one two three")).isEqualTo(3);
        assertThat(TokenCounter.estimate("abcdefghijklmnopqrst")).isEqualTo(5);
    }

    @Test
    void composedMeasurementsMatchMaterializedContent() {
        TokenCounter.Measurement first = TokenCounter.measure("one two");
        TokenCounter.Measurement second = TokenCounter.measure("three four five");

        assertThat(first.append(second, 2).estimatedTokens())
                .isEqualTo(TokenCounter.estimate("one two\n\nthree four five"));
    }
}
