package com.rupesh.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.extraction.service.ParserRouter;
import com.rupesh.rag.generation.spi.AnswerGenerator;
import com.rupesh.rag.indexing.service.EmbeddingProviderRegistry;
import com.rupesh.rag.indexing.spi.EmbeddingProvider;
import com.rupesh.rag.indexing.spi.VectorIndex;
import com.rupesh.rag.ingestion.entity.DocumentRecord;
import com.rupesh.rag.ingestion.entity.DocumentVersionRecord;
import com.rupesh.rag.ingestion.repository.DocumentRecordRepository;
import com.rupesh.rag.ingestion.repository.DocumentVersionRecordRepository;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

@SpringBootTest(properties = {
        "enterprise.rag.ingestion.async-enabled=false",
        "enterprise.rag.security.enabled=false",
        "spring.jpa.hibernate.ddl-auto=validate",
        "spring.flyway.enabled=true"
})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class EnterpriseRagPipelineIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .withDatabaseName("ragdb")
            .withUsername("postgres")
            .withPassword("postgres");

    @Container
    static GenericContainer<?> qdrant = new GenericContainer<>(DockerImageName.parse("qdrant/qdrant:v1.11.3"))
            .withExposedPorts(6333);

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("enterprise.rag.qdrant.host", qdrant::getHost);
        registry.add("enterprise.rag.qdrant.port", () -> qdrant.getMappedPort(6333));
        registry.add("spring.flyway.enabled", () -> true);
        registry.add("enterprise.rag.security.enabled", () -> false);
        registry.add("enterprise.rag.ingestion.async-enabled", () -> false);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private DocumentRecordRepository documentRepository;

    @Autowired
    private DocumentVersionRecordRepository versionRepository;

    @Autowired
    private VectorIndex vectorIndex;

    @MockitoBean
    private ParserRouter parserRouter;

    @MockitoBean
    private EmbeddingProviderRegistry embeddingProviderRegistry;

    @MockitoBean
    private AnswerGenerator answerGenerator;

    @Test
    void uploadQueryAndReindexWorkAgainstPostgresAndQdrant() throws Exception {
        ParsedDocument parsedV1 = parsedDocument(
                "policy.txt",
                "Finance retention policy for JWT systems and enterprise controls.");
        ParsedDocument parsedV2 = parsedDocument(
                "policy.txt",
                "Updated finance retention policy for JWT systems with stricter enterprise controls.");

        when(parserRouter.parse(any(), anyString(), anyString())).thenReturn(parsedV1, parsedV2);
        when(parserRouter.shouldRunOcr(any())).thenReturn(false);
        when(embeddingProviderRegistry.defaultProvider()).thenReturn(testEmbeddingProvider());
        when(answerGenerator.generate(anyString(), anyString(), anyList())).thenReturn("answer");

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "policy.txt",
                "text/plain",
                "Finance retention policy for JWT systems.".getBytes(StandardCharsets.UTF_8));

        JsonNode uploadResponse = objectMapper.readTree(mockMvc.perform(multipart("/api/documents").file(file))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString());

        UUID documentId = UUID.fromString(uploadResponse.get("documentId").asText());
        UUID firstVersionId = UUID.fromString(uploadResponse.get("versionId").asText());
        UUID firstJobId = UUID.fromString(uploadResponse.get("ingestionJobId").asText());

        JsonNode firstJob = awaitJob(firstJobId);
        assertThat(firstJob.get("status").asText()).isEqualTo("COMPLETED");
        assertThat(firstJob.get("progressPercent").asInt()).isEqualTo(100);

        DocumentRecord documentAfterUpload = documentRepository.findById(documentId).orElseThrow();
        DocumentVersionRecord version1 = versionRepository.findById(firstVersionId).orElseThrow();

        assertThat(documentAfterUpload.getActiveVersionId()).isEqualTo(firstVersionId);
        assertThat(version1.getActivatedAt()).isNotNull();
        assertThat(vectorIndex.countDocumentVersion(version1.getIndexAlias(), firstVersionId)).isGreaterThan(0L);

        String queryPayload = """
                {
                  "query": "jwt retention policy",
                  "documentId": "%s"
                }
                """.formatted(documentId);

        JsonNode firstQuery = objectMapper.readTree(mockMvc.perform(post("/api/query")
                        .contentType("application/json")
                        .content(queryPayload))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
        assertThat(firstQuery.get("answer").asText()).isEqualTo("answer");
        assertThat(firstQuery.get("activeVersionId").asText()).isEqualTo(firstVersionId.toString());
        assertThat(firstQuery.get("citations")).isNotEmpty();

        assertForcedRowLevelSecurity(documentId);

        JsonNode reindexResponse = objectMapper.readTree(mockMvc.perform(post("/api/documents/{documentId}/reindex", documentId))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString());

        UUID secondVersionId = UUID.fromString(reindexResponse.get("versionId").asText());
        UUID secondJobId = UUID.fromString(reindexResponse.get("ingestionJobId").asText());

        JsonNode secondJob = awaitJob(secondJobId);
        assertThat(secondJob.get("status").asText()).isEqualTo("COMPLETED");

        DocumentRecord documentAfterReindex = documentRepository.findById(documentId).orElseThrow();
        List<DocumentVersionRecord> versions = versionRepository.findByDocumentIdOrderByVersionNumberDesc(documentId);
        DocumentVersionRecord version2 = versionRepository.findById(secondVersionId).orElseThrow();

        assertThat(versions).hasSize(2);
        assertThat(documentAfterReindex.getActiveVersionId()).isEqualTo(secondVersionId);
        assertThat(version2.getActivatedAt()).isNotNull();
        assertThat(vectorIndex.countDocumentVersion(version2.getIndexAlias(), secondVersionId)).isGreaterThan(0L);
        assertThat(vectorIndex.countDocumentVersion(version1.getIndexAlias(), firstVersionId)).isGreaterThan(0L);

        JsonNode secondQuery = objectMapper.readTree(mockMvc.perform(post("/api/query")
                        .contentType("application/json")
                        .content(queryPayload))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString());
        assertThat(secondQuery.get("activeVersionId").asText()).isEqualTo(secondVersionId.toString());
        assertThat(secondQuery.get("activeIndexVersion").asText()).isEqualTo(version2.getIndexAlias());
    }

    private JsonNode awaitJob(UUID jobId) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);
        JsonNode job;
        do {
            job = objectMapper.readTree(mockMvc.perform(get("/api/ingestion-jobs/{jobId}", jobId))
                    .andExpect(status().isOk())
                    .andReturn()
                    .getResponse()
                    .getContentAsString());
            String jobStatus = job.get("status").asText();
            if (!List.of("QUEUED", "RUNNING", "RETRYING").contains(jobStatus)) {
                return job;
            }
            Thread.sleep(100);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("Ingestion job did not complete within 30 seconds: " + job);
    }

    private static void assertForcedRowLevelSecurity(UUID documentId) throws Exception {
        try (Connection connection = DriverManager.getConnection(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())) {
            try (PreparedStatement statement = connection.prepareStatement("""
                    DO $$
                    BEGIN
                        IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'rag_rls_test') THEN
                            CREATE ROLE rag_rls_test NOLOGIN NOBYPASSRLS;
                        END IF;
                    END
                    $$;
                    GRANT USAGE ON SCHEMA public TO rag_rls_test;
                    GRANT SELECT ON documents TO rag_rls_test;
                    SET ROLE rag_rls_test
                    """)) {
                statement.execute();
            }
            setSessionSetting(connection, "app.rls_bypass", "off");
            setSessionSetting(connection, "app.tenant_id", "tenant-b");
            assertThat(documentCount(connection, documentId)).isZero();

            setSessionSetting(connection, "app.tenant_id", "default-tenant");
            assertThat(documentCount(connection, documentId)).isOne();
        }
    }

    private static void setSessionSetting(Connection connection, String setting, String value) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("SELECT set_config(?, ?, false)")) {
            statement.setString(1, setting);
            statement.setString(2, value);
            statement.execute();
        }
    }

    private static int documentCount(Connection connection, UUID documentId) throws Exception {
        try (PreparedStatement statement = connection.prepareStatement("SELECT count(*) FROM documents WHERE id = ?")) {
            statement.setObject(1, documentId);
            try (ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1);
            }
        }
    }

    private static ParsedDocument parsedDocument(String fileName, String content) {
        return ParsedDocument.builder()
                .fileName(fileName)
                .mimeType("text/plain")
                .languageCode("en")
                .pageCount(1)
                .ocrSuggested(false)
                .fullText(content)
                .sections(List.of(ParsedSection.builder()
                        .sectionTitle("Policy")
                        .subsectionTitle("Retention")
                        .sectionPath(fileName + " > Policy > Retention")
                        .pageNumber(1)
                        .contentKind("PROSE")
                        .content(content)
                        .metadata(Map.of())
                        .build()))
                .metadata(Map.of("parserId", "txt-parser-v1"))
                .build();
    }

    private static EmbeddingProvider testEmbeddingProvider() {
        return new EmbeddingProvider() {
            @Override
            public String providerId() {
                return "ollama";
            }

            @Override
            public String modelId() {
                return "test-embedding";
            }

            @Override
            public List<Float> embed(String text) {
                return List.of(0.1f, 0.2f, 0.3f, 0.4f);
            }

            @Override
            public List<List<Float>> embedBatch(List<String> texts) {
                return texts.stream().map(text -> embed(text)).toList();
            }
        };
    }
}
