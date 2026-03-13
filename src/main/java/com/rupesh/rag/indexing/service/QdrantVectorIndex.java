package com.rupesh.rag.indexing.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class QdrantVectorIndex implements VectorIndex {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    @Override
    public void ensureCollection(String alias, int dimensions) {
        RestClient client = client();
        try {
            client.get().uri("/collections/{name}", alias).retrieve().toBodilessEntity();
        } catch (Exception ignored) {
            client.put()
                    .uri("/collections/{name}", alias)
                    .body(Map.of("vectors", Map.of("size", dimensions, "distance", "Cosine")))
                    .retrieve()
                    .toBodilessEntity();
        }
    }

    @Override
    public void upsert(String alias, List<VectorIndexRecord> records) {
        if (records.isEmpty()) {
            return;
        }
        List<Map<String, Object>> points = new ArrayList<>();
        for (VectorIndexRecord record : records) {
            points.add(Map.of(
                    "id", record.id(),
                    "vector", record.vector(),
                    "payload", record.payload()));
        }
        client().put()
                .uri("/collections/{name}/points", alias)
                .body(Map.of("points", points))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public List<RetrievedChunk> search(String alias, List<Float> vector, int limit, Map<String, Object> filters) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("vector", vector);
        body.put("limit", limit);
        body.put("with_payload", true);
        Map<String, Object> qdrantFilter = toQdrantFilter(filters);
        if (!qdrantFilter.isEmpty()) {
            body.put("filter", qdrantFilter);
        }
        SearchResponse response = client().post()
                .uri("/collections/{name}/points/search", alias)
                .body(body)
                .retrieve()
                .body(SearchResponse.class);
        if (response == null || response.result() == null) {
            return List.of();
        }
        List<RetrievedChunk> results = new ArrayList<>();
        for (ScoredPoint point : response.result()) {
            Map<String, Object> payload = point.payload();
            if (payload == null) {
                continue;
            }
            String chunkId = value(payload, "chunkId");
            String documentId = value(payload, "documentId");
            if (chunkId == null || documentId == null) {
                continue;
            }
            results.add(RetrievedChunk.builder()
                    .chunkId(UUID.fromString(chunkId))
                    .documentId(UUID.fromString(documentId))
                    .chunkIndex(intValue(payload, "chunkIndex"))
                    .sectionTitle(value(payload, "section"))
                    .subsectionTitle(value(payload, "subsection"))
                    .pageNumber(intValue(payload, "page"))
                    .fileName(value(payload, "fileName"))
                    .documentTitle(value(payload, "documentTitle"))
                    .content(value(payload, "content"))
                    .vectorScore(point.score())
                    .rerankScore(point.score())
                    .neighborExpanded(false)
                    .build());
        }
        return results;
    }

    @Override
    public void deleteDocumentVersion(String alias, UUID documentVersionId) {
        client().post()
                .uri("/collections/{name}/points/delete", alias)
                .body(Map.of(
                        "filter", Map.of(
                                "must", List.of(Map.of(
                                        "key", "documentVersionId",
                                        "match", Map.of("value", documentVersionId.toString()))))))
                .retrieve()
                .toBodilessEntity();
    }

    @Override
    public long countDocumentVersion(String alias, UUID documentVersionId) {
        CountResponse response = client().post()
                .uri("/collections/{name}/points/count", alias)
                .body(Map.of(
                        "exact", true,
                        "filter", Map.of(
                                "must", List.of(Map.of(
                                        "key", "documentVersionId",
                                        "match", Map.of("value", documentVersionId.toString()))))))
                .retrieve()
                .body(CountResponse.class);
        if (response == null || response.result() == null) {
            return 0L;
        }
        return response.result().count();
    }

    private RestClient client() {
        EnterpriseRagProperties.Qdrant qdrant = properties.getQdrant();
        return restClientBuilder.baseUrl("http://" + qdrant.getHost() + ":" + qdrant.getPort()).build();
    }

    private static Map<String, Object> toQdrantFilter(Map<String, Object> filters) {
        if (filters == null || filters.isEmpty()) {
            return Map.of();
        }
        @SuppressWarnings("unchecked")
        List<Object> aclTags = filters.containsKey("aclTags") && filters.get("aclTags") instanceof List<?>
                ? (List<Object>) filters.get("aclTags")
                : List.of();
        List<Map<String, Object>> must = new ArrayList<>();
        filters.forEach((key, value) -> {
            if ("aclTags".equals(key)) {
                return;
            }
            if (value == null) {
                return;
            }
            if (value instanceof List<?> values && !values.isEmpty()) {
                must.add(Map.of(
                        "should", values.stream()
                                .map(item -> Map.of("key", key, "match", Map.of("value", item)))
                                .toList()));
                return;
            }
            must.add(Map.of("key", key, "match", Map.of("value", value)));
        });
        List<Map<String, Object>> should = new ArrayList<>();
        should.add(Map.of("key", "aclRestricted", "match", Map.of("value", false)));
        for (Object aclTag : aclTags) {
            should.add(Map.of("key", "aclTags", "match", Map.of("value", aclTag)));
        }
        Map<String, Object> filter = new java.util.LinkedHashMap<>();
        if (!must.isEmpty()) {
            filter.put("must", must);
        }
        if (!should.isEmpty()) {
            filter.put("should", should);
        }
        return filter;
    }

    private static String value(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value == null ? null : value.toString();
    }

    private static Integer intValue(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(value.toString());
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SearchResponse(List<ScoredPoint> result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CountResponse(CountResult result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CountResult(long count) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ScoredPoint(Object id, double score, Map<String, Object> payload) {
    }
}
