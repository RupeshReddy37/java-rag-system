package com.rupesh.rag.retrieval.service;

import java.text.Normalizer;
import java.util.Locale;
import org.springframework.stereotype.Service;

@Service
public class EnterpriseQueryPreprocessor {

    public String preprocess(String rawQuery) {
        if (rawQuery == null) {
            return "";
        }
        String normalized = Normalizer.normalize(rawQuery, Normalizer.Form.NFKC);
        normalized = normalized.trim().replaceAll("\\s+", " ");
        return normalized.toLowerCase(Locale.ROOT);
    }
}
