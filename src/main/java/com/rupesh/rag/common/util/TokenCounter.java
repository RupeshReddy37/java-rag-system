package com.rupesh.rag.common.util;

public final class TokenCounter {

    private static final int CHARS_PER_TOKEN = 4;

    private TokenCounter() {
    }

    public static int estimate(String text) {
        return measure(text).estimatedTokens();
    }

    public static Measurement measure(CharSequence text) {
        if (text == null || text.isEmpty()) {
            return Measurement.EMPTY;
        }

        int words = 0;
        boolean insideWord = false;
        boolean hasNonWhitespace = false;
        for (int index = 0; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                insideWord = false;
            } else {
                hasNonWhitespace = true;
                if (!insideWord) {
                    words++;
                    insideWord = true;
                }
            }
        }
        return hasNonWhitespace ? new Measurement(text.length(), words) : Measurement.EMPTY;
    }

    public record Measurement(int characters, int words) {

        private static final Measurement EMPTY = new Measurement(0, 0);

        public Measurement {
            if (characters < 0 || words < 0) {
                throw new IllegalArgumentException("Token measurements cannot be negative");
            }
        }

        public int estimatedTokens() {
            if (words == 0) {
                return 0;
            }
            int characterTokens = Math.max(1, characters / CHARS_PER_TOKEN);
            return Math.max(words, characterTokens);
        }

        public Measurement append(Measurement other, int separatorCharacters) {
            if (other == null || other.words == 0) {
                return this;
            }
            if (words == 0) {
                return other;
            }
            if (separatorCharacters < 0) {
                throw new IllegalArgumentException("Separator length cannot be negative");
            }
            return new Measurement(
                    Math.addExact(Math.addExact(characters, separatorCharacters), other.characters),
                    Math.addExact(words, other.words));
        }
    }
}
