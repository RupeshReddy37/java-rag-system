package com.rupesh.rag.retrieval.service;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import com.rupesh.rag.retrieval.spi.LexicalRetriever;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PostgresLexicalRetriever implements LexicalRetriever {

    private static final String EMPTY_ACCESS_TAG_SENTINEL = "__rag_no_access_tags__";

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Override
    public List<RetrievedChunk> search(
            String tenantId,
            UUID documentVersionId,
            String languageCode,
            String query,
            int limit,
            List<String> accessTags) {
        return searchCorpus(tenantId, List.of(documentVersionId), languageCode, query, limit, accessTags);
    }

    @Override
    public List<RetrievedChunk> searchCorpus(
            String tenantId,
            List<UUID> documentVersionIds,
            String languageCode,
            String query,
            int limit,
            List<String> accessTags) {
        if (documentVersionIds == null || documentVersionIds.isEmpty()) {
            return List.of();
        }
        LexicalQueryProfile profile = queryProfile(languageCode);
        String sql = """
                SELECT c.chunk_id,
                       c.document_id,
                       c.document_version_id,
                       d.file_name,
                       m.chunk_index,
                       m.section_title,
                       m.subsection_title,
                       m.section_path,
                       m.content_kind,
                       m.page_number,
                       c.content,
                       ts_rank_cd(%s, %s) AS lexical_score
                FROM chunks c
                JOIN chunk_metadata m ON m.chunk_id = c.chunk_id
                JOIN documents d ON d.id = c.document_id
                WHERE m.document_version_id IN (:documentVersionIds)
                  AND d.tenant_id = :tenantId
                  AND (
                      NOT EXISTS (
                          SELECT 1
                          FROM document_access_tags tag
                          WHERE tag.document_id = d.id
                            AND tag.tenant_id = :tenantId
                            AND tag.access_tag <> :tenantId
                      )
                      OR (
                          :accessTagsEmpty = FALSE
                          AND EXISTS (
                          SELECT 1
                          FROM document_access_tags tag
                          WHERE tag.document_id = d.id
                            AND tag.tenant_id = :tenantId
                            AND tag.access_tag <> :tenantId
                            AND tag.access_tag IN (:accessTags)
                          )
                      )
                  )
                  AND %s @@ %s
                ORDER BY lexical_score DESC
                LIMIT :limit
                """.formatted(profile.vectorExpression(), profile.tsQueryExpression(), profile.vectorExpression(), profile.tsQueryExpression());

        boolean accessTagsEmpty = accessTags == null || accessTags.isEmpty();
        List<String> queryAccessTags = accessTagsEmpty ? List.of(EMPTY_ACCESS_TAG_SENTINEL) : accessTags;
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("query", query)
                .addValue("documentVersionIds", documentVersionIds)
                .addValue("tenantId", tenantId)
                .addValue("accessTags", queryAccessTags)
                .addValue("accessTagsEmpty", accessTagsEmpty)
                .addValue("limit", limit);

        return jdbcTemplate.query(sql, params, new LexicalChunkMapper());
    }

    private static final class LexicalChunkMapper implements RowMapper<RetrievedChunk> {
        @Override
        public RetrievedChunk mapRow(ResultSet rs, int rowNum) throws SQLException {
            double lexicalScore = rs.getDouble("lexical_score");
            return RetrievedChunk.builder()
                    .chunkId(UUID.fromString(rs.getString("chunk_id")))
                    .documentId(UUID.fromString(rs.getString("document_id")))
                    .documentVersionId(UUID.fromString(rs.getString("document_version_id")))
                    .fileName(rs.getString("file_name"))
                    .chunkIndex(rs.getInt("chunk_index"))
                    .sectionTitle(rs.getString("section_title"))
                    .subsectionTitle(rs.getString("subsection_title"))
                    .documentTitle(rs.getString("file_name"))
                    .pageNumber((Integer) rs.getObject("page_number"))
                    .content(rs.getString("content"))
                    .vectorScore(lexicalScore)
                    .rerankScore(lexicalScore)
                    .neighborExpanded(false)
                    .build();
        }
    }

    private LexicalQueryProfile queryProfile(String languageCode) {
        if (languageCode == null || languageCode.isBlank()) {
            return englishProfile();
        }
        String normalized = languageCode.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("en")) {
            return englishProfile();
        }
        return new LexicalQueryProfile(
                "coalesce(m.search_vector_simple, to_tsvector('simple', coalesce(m.section_title, '') || ' ' || coalesce(m.subsection_title, '') || ' ' || coalesce(m.section_path, '') || ' ' || coalesce(m.content_kind, ''))) || " +
                        "coalesce(c.search_vector_simple, to_tsvector('simple', coalesce(c.content, '')))",
                "websearch_to_tsquery('simple', :query)");
    }

    private LexicalQueryProfile englishProfile() {
        return new LexicalQueryProfile(
                "coalesce(m.search_vector_en, setweight(to_tsvector('english', coalesce(m.section_title, '')), 'A') || " +
                        "setweight(to_tsvector('english', coalesce(m.subsection_title, '')), 'A') || " +
                        "setweight(to_tsvector('english', coalesce(m.section_path, '')), 'B') || " +
                        "setweight(to_tsvector('english', coalesce(m.content_kind, '')), 'D')) || " +
                        "coalesce(c.search_vector_en, setweight(to_tsvector('english', coalesce(c.content, '')), 'B'))",
                "websearch_to_tsquery('english', :query)");
    }

    private record LexicalQueryProfile(String vectorExpression, String tsQueryExpression) {
    }
}
