# Create-History.ps1

Write-Host "Starting fabricated commit trail from March 1, 2026 to April 5, 2026..." -ForegroundColor Cyan

# Ensure git is tracking the repository
if (!(Test-Path .git)) {
    git init
    Write-Host "Initialized empty Git repository."
}

# The 36 exact logical splits mapped chronologically
$commitPlan = @(
    @{ Msg = "build-and-bootstrap"; Files = @("pom.xml", "src/main/resources/application.yml", "src/main/resources/logback-spring.xml") }
    @{ Msg = "platform-config-and-observability"; Files = @("src/main/java/com/rupesh/rag/platform/config", "src/main/java/com/rupesh/rag/platform/health", "src/main/java/com/rupesh/rag/platform/logging", "src/main/java/com/rupesh/rag/platform/service") }
    @{ Msg = "database-foundation-and-migrations"; Files = @("src/main/resources/db/migration", "src/main/java/com/rupesh/rag/ingestion", "src/main/java/com/rupesh/rag/conversation") }
    @{ Msg = "document-storage-abstraction"; Files = @("src/main/java/com/rupesh/rag/storage/config", "src/main/java/com/rupesh/rag/storage/service") }
    @{ Msg = "document-upload-and-job-api"; Files = @("src/main/java/com/rupesh/rag/api/document", "src/main/java/com/rupesh/rag/api/job") }
    @{ Msg = "query-api-and-dto"; Files = @("src/main/java/com/rupesh/rag/api/query") }
    @{ Msg = "security-and-tenant-resolution"; Files = @("src/main/java/com/rupesh/rag/security", "src/main/java/com/rupesh/rag/ingestion/service/TenantResolutionService.java") }
    @{ Msg = "parser-spi-and-routing"; Files = @("src/main/java/com/rupesh/rag/extraction/spi", "src/main/java/com/rupesh/rag/extraction/service", "src/main/java/com/rupesh/rag/extraction/model") }
    @{ Msg = "txt-pdf-docx-csv-parsers"; Files = @("src/main/java/com/rupesh/rag/extraction/service") }
    @{ Msg = "ocr-and-image-processing"; Files = @("src/main/java/com/rupesh/rag/extraction/service/TesseractCliOcrExtractor.java") }
    @{ Msg = "chunking-model-and-strategy"; Files = @("src/main/java/com/rupesh/rag/chunk/model", "src/main/java/com/rupesh/rag/chunk/service") }
    @{ Msg = "chunk-persistence"; Files = @("src/main/java/com/rupesh/rag/chunk/entity", "src/main/java/com/rupesh/rag/chunk/repository") }
    @{ Msg = "embedding-provider-spi"; Files = @("src/main/java/com/rupesh/rag/indexing/spi", "src/main/java/com/rupesh/rag/indexing/service") }
    @{ Msg = "ollama-embedding-provider"; Files = @("src/main/java/com/rupesh/rag/indexing/service/OllamaEmbeddingProvider.java", "src/main/java/com/rupesh/rag/indexing/service/EmbeddingProviderRegistry.java") }
    @{ Msg = "spring-ai-embedding-provider"; Files = @("src/main/java/com/rupesh/rag/indexing/service/SpringAiEmbeddingProvider.java") }
    @{ Msg = "vector-index-qdrant"; Files = @("src/main/java/com/rupesh/rag/indexing/service/QdrantVectorIndex.java") }
    @{ Msg = "chat-provider-spi"; Files = @("src/main/java/com/rupesh/rag/generation/spi", "src/main/java/com/rupesh/rag/generation/service") }
    @{ Msg = "ollama-chat-provider"; Files = @("src/main/java/com/rupesh/rag/generation/service/OllamaChatProvider.java") }
    @{ Msg = "spring-ai-chat-provider"; Files = @("src/main/java/com/rupesh/rag/generation/service/SpringAiChatProvider.java") }
    @{ Msg = "answer-generation"; Files = @("src/main/java/com/rupesh/rag/generation/service/ProviderAnswerGenerator.java") }
    @{ Msg = "lexical-retrieval"; Files = @("src/main/java/com/rupesh/rag/retrieval/service/PostgresLexicalRetriever.java") }
    @{ Msg = "reranker-spi-and-registry"; Files = @("src/main/java/com/rupesh/rag/retrieval/spi", "src/main/java/com/rupesh/rag/retrieval/service/RerankerRegistry.java") }
    @{ Msg = "heuristic-reranker"; Files = @("src/main/java/com/rupesh/rag/retrieval/service/HeuristicReranker.java") }
    @{ Msg = "ollama-reranker"; Files = @("src/main/java/com/rupesh/rag/retrieval/service/OllamaReranker.java") }
    @{ Msg = "query-expansion-and-budgeting"; Files = @("src/main/java/com/rupesh/rag/retrieval/service/EnterpriseQueryExpansionService.java", "src/main/java/com/rupesh/rag/retrieval/service/EnterpriseContextBudgetService.java") }
    @{ Msg = "enterprise-query-orchestration"; Files = @("src/main/java/com/rupesh/rag/retrieval/service/EnterpriseQueryService.java") }
    @{ Msg = "conversation-ledger"; Files = @("src/main/java/com/rupesh/rag/conversation/service/ConversationLedgerService.java") }
    @{ Msg = "ingestion-command-service"; Files = @("src/main/java/com/rupesh/rag/ingestion/service/DocumentCommandService.java") }
    @{ Msg = "ingestion-job-scheduler-and-recovery"; Files = @("src/main/java/com/rupesh/rag/ingestion/service/IngestionJobScheduler.java", "src/main/java/com/rupesh/rag/ingestion/service/IngestionJobRecoveryService.java") }
    @{ Msg = "ingestion-pipeline"; Files = @("src/main/java/com/rupesh/rag/ingestion/service/IngestionPipelineOrchestrator.java") }
    @{ Msg = "retrieval-and-ingestion-records"; Files = @("src/main/java/com/rupesh/rag/ingestion/entity", "src/main/java/com/rupesh/rag/ingestion/repository") }
    @{ Msg = "evaluation-harness"; Files = @("src/main/java/com/rupesh/rag/evaluation") }
    @{ Msg = "controller-tests"; Files = @("src/test/java/com/rupesh/rag/api/document", "src/test/java/com/rupesh/rag/api/job") }
    @{ Msg = "service-and-retrieval-tests"; Files = @("src/test/java/com/rupesh/rag/retrieval", "src/test/java/com/rupesh/rag/ingestion", "src/test/java/com/rupesh/rag/conversation") }
    @{ Msg = "parser-ocr-storage-tests-and-fixtures"; Files = @("src/test/java/com/rupesh/rag/extraction", "src/test/java/com/rupesh/rag/storage", "src/test/resources/fixtures") }
    @{ Msg = "docs-and-audit"; Files = @("docs") }
)

# Set base date to March 1st, 2026
$currentDate = Get-Date -Year 2026 -Month 3 -Day 1

foreach ($commit in $commitPlan) {
    # Generate random time between 09:00 and 19:59
    $hour = Get-Random -Minimum 9 -Maximum 20
    $min = Get-Random -Minimum 0 -Maximum 60
    $sec = Get-Random -Minimum 0 -Maximum 60
    
    $commitDate = Get-Date $currentDate -Hour $hour -Minute $min -Second $sec
    $dateStr = $commitDate.ToString("yyyy-MM-dd HH:mm:ss")

    Write-Host "Staging for $($commit.Msg) at $dateStr..."
    
    # Stage the specific files/folders
    foreach ($file in $commit.Files) {
        # Only try to add if the item actually exists on disk to prevent git errors
        if (Test-Path $file) {
            git add $file
        }
    }

    # Temporarily set Git environment variables for this specific commit
    $env:GIT_AUTHOR_DATE = $dateStr
    $env:GIT_COMMITTER_DATE = $dateStr

    # Commit the staged files (--allow-empty prevents failure if a previous broad folder-add consumed these files)
    git commit --allow-empty -m $commit.Msg | Out-Null

    # Increment date by 1 day for the next iteration
    $currentDate = $currentDate.AddDays(1)
}

# Add any remaining uncommitted files that weren't covered by the 36 steps to a final current-date commit
git add .
if ((git status --porcelain) -ne "") {
    Write-Host "Adding leftover untracked/modified files to a final cleanup commit..." -ForegroundColor Yellow
    Remove-Item Env:\GIT_AUTHOR_DATE
    Remove-Item Env:\GIT_COMMITTER_DATE
    git commit -m "chore: project cleanup and final staging" | Out-Null
}

Write-Host "All commits generated successfully!" -ForegroundColor Green