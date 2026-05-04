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
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Service
@RequiredArgsConstructor
public class QdrantVectorIndex implements VectorIndex {

    private final EnterpriseRagProperties properties;
    private final RestClient.Builder restClientBuilder;

    @Override
    public void ensureCollection(String alias, int dimensions) {
        if (dimensions <= 0) {
            throw new IllegalArgumentException("Vector dimensions must be positive");
        }
        RestClient client = client();
        try {
            CollectionResponse response = client.get()
                    .uri("/collections/{name}", alias)
                    .retrieve()
                    .body(CollectionResponse.class);
            int existingDimensions = response == null || response.result() == null
                    || response.result().config() == null || response.result().config().params() == null
                    || response.result().config().params().vectors() == null
                    ? 0
                    : response.result().config().params().vectors().size();
            if (existingDimensions != dimensions) {
                throw new IllegalStateException(
                        "Qdrant collection " + alias + " uses " + existingDimensions
                                + " dimensions but the active embedding model produces " + dimensions);
            }
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode() != HttpStatus.NOT_FOUND) {
                throw ex;
            }
            client.put()
                    .uri("/collections/{name}", alias)
                    .body(Map.of("vectors", Map.of("size", dimensions, "distance", "Cosine")))
                    .retrieve()
                    .toBodilessEntity();
        }
        ensurePayloadIndexes(client, alias);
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
                .uri("/collections/{name}/points?wait=true", alias)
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
            String documentVersionId = value(payload, "documentVersionId");
            if (chunkId == null || documentId == null || documentVersionId == null) {
                continue;
            }
            results.add(RetrievedChunk.builder()
                    .chunkId(UUID.fromString(chunkId))
                    .documentId(UUID.fromString(documentId))
                    .documentVersionId(UUID.fromString(documentVersionId))
                    .vectorScore(point.score())
                    .rerankScore(point.score())
                    .neighborExpanded(false)
                    .build());
        }
        return results;
    }

    @Override
    public void deleteDocumentVersion(String alias, UUID documentVersionId) {
        try {
            client().post()
                    .uri("/collections/{name}/points/delete?wait=true", alias)
                    .body(Map.of(
                            "filter", Map.of(
                                    "must", List.of(Map.of(
                                            "key", "documentVersionId",
                                            "match", Map.of("value", documentVersionId.toString()))))))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode() != HttpStatus.NOT_FOUND) {
                throw ex;
            }
        }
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
        return restClientBuilder.clone().baseUrl("http://" + qdrant.getHost() + ":" + qdrant.getPort()).build();
    }

    private void ensurePayloadIndexes(RestClient client, String alias) {
        createPayloadIndex(client, alias, "tenantId", "keyword");
        createPayloadIndex(client, alias, "documentId", "keyword");
        createPayloadIndex(client, alias, "documentVersionId", "keyword");
        createPayloadIndex(client, alias, "chunkId", "keyword");
        createPayloadIndex(client, alias, "embeddingModel", "keyword");
        createPayloadIndex(client, alias, "languageCode", "keyword");
        createPayloadIndex(client, alias, "aclTags", "keyword");
        createPayloadIndex(client, alias, "aclRestricted", "bool");
    }

    private void createPayloadIndex(RestClient client, String alias, String field, String schema) {
        try {
            client.put()
                    .uri("/collections/{name}/index?wait=true", alias)
                    .body(Map.of("field_name", field, "field_schema", schema))
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode() != HttpStatus.CONFLICT) {
                throw ex;
            }
        }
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

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record SearchResponse(List<ScoredPoint> result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CollectionResponse(CollectionResult result) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CollectionResult(CollectionConfig config) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CollectionConfig(CollectionParams params) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record CollectionParams(VectorParams vectors) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record VectorParams(int size) {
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
