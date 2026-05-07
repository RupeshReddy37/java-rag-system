package com.rupesh.rag.retrieval.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.rupesh.rag.retrieval.model.RetrievedChunk;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

class PostgresLexicalRetrieverTest {

    @Test
    void searchUsesEnglishVectorsForEnglishDocuments() {
        NamedParameterJdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(NamedParameterJdbcTemplate.class);
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());

        PostgresLexicalRetriever retriever = new PostgresLexicalRetriever(jdbcTemplate);

        retriever.search("tenant-a", UUID.randomUUID(), "en", "finance policy", 10, List.of("finance"));

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> paramsCaptor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), paramsCaptor.capture(), any(RowMapper.class));

        assertThat(sqlCaptor.getValue()).contains("search_vector_en");
        assertThat(sqlCaptor.getValue()).contains("websearch_to_tsquery('english', :query)");
        assertThat(sqlCaptor.getValue()).contains("FROM document_access_tags tag");
        assertThat(sqlCaptor.getValue()).contains("tag.access_tag <> :tenantId");
        assertThat(sqlCaptor.getValue()).contains("tag.access_tag IN (:accessTags)");
        assertThat(paramsCaptor.getValue().getValue("tenantId")).isEqualTo("tenant-a");
        assertThat(paramsCaptor.getValue().getValue("accessTags")).isEqualTo(List.of("finance"));
    }

    @Test
    void searchUsesSimpleVectorsForNonEnglishDocuments() {
        NamedParameterJdbcTemplate jdbcTemplate = org.mockito.Mockito.mock(NamedParameterJdbcTemplate.class);
        when(jdbcTemplate.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());

        PostgresLexicalRetriever retriever = new PostgresLexicalRetriever(jdbcTemplate);

        retriever.search("tenant-a", UUID.randomUUID(), "fr", "politique finance", 5, List.of());

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> paramsCaptor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbcTemplate).query(sqlCaptor.capture(), paramsCaptor.capture(), any(RowMapper.class));

        assertThat(sqlCaptor.getValue()).contains("search_vector_simple");
        assertThat(sqlCaptor.getValue()).contains("websearch_to_tsquery('simple', :query)");
        assertThat(paramsCaptor.getValue().getValue("accessTagsEmpty")).isEqualTo(true);
        assertThat(paramsCaptor.getValue().getValue("accessTags"))
                .isEqualTo(List.of("__rag_no_access_tags__"));
    }
}
