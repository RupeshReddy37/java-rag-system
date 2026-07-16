package com.rupesh.rag.retrieval.service;

import org.springframework.stereotype.Service;

import java.text.Normalizer;
import java.util.Locale;

@Service
public class QueryPreprocessingService {

    public String preprocess(String rawQuery) {
        if (rawQuery == null) {
            return "";
        }
        String normalized = Normalizer.normalize(rawQuery, Normalizer.Form.NFKC);
        normalized = normalized.trim().replaceAll("\\s+", " ");
        normalized = normalized.toLowerCase(Locale.ROOT);
        return normalized;
    }
}
