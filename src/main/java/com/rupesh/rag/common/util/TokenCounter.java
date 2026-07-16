package com.rupesh.rag.common.util;

public final class TokenCounter {

    private static final int CHARS_PER_TOKEN = 4;

    private TokenCounter() {
    }

    public static int estimate(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int whitespaceTokens = text.trim().split("\\s+").length;
        int charTokens = Math.max(1, text.length() / CHARS_PER_TOKEN);
        return Math.max(whitespaceTokens, charTokens);
    }
}
