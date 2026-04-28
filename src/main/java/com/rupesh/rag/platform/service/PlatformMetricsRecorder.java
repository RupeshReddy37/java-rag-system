package com.rupesh.rag.platform.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tag;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class PlatformMetricsRecorder {

    private final MeterRegistry meterRegistry;

    public PlatformMetricsRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void recordIngestionStage(String stage, String status, Duration duration) {
        Timer.builder("rag.ingestion.stage.duration")
                .description("Duration of ingestion stages")
                .tags(tags("stage", stage, "status", status))
                .register(meterRegistry)
                .record(duration);
        Counter.builder("rag.ingestion.stage.count")
                .description("Count of ingestion stage executions")
                .tags(tags("stage", stage, "status", status))
                .register(meterRegistry)
                .increment();
    }

    public void recordIngestionJob(String jobType, String status, int attemptCount) {
        Counter.builder("rag.ingestion.job.count")
                .description("Count of ingestion jobs by outcome")
                .tags(tags("jobType", jobType, "status", status))
                .register(meterRegistry)
                .increment();
        DistributionSummary.builder("rag.ingestion.job.attempts")
                .description("Attempts used by ingestion jobs")
                .tags(tags("jobType", jobType, "status", status))
                .register(meterRegistry)
                .record(attemptCount);
    }

    public void recordQuery(
            String rerankerProvider,
            Duration totalDuration,
            int denseCandidateCount,
            int lexicalCandidateCount,
            int finalChunkCount) {
        recordQuery(rerankerProvider, "COMPLETED", totalDuration, denseCandidateCount, lexicalCandidateCount, finalChunkCount);
    }

    public void recordProviderCall(String provider, String outcome, int attempts, Duration duration) {
        Timer.builder("rag.provider.call.duration")
                .description("Outbound provider call latency including retries")
                .tags(tags("provider", provider, "outcome", outcome))
                .register(meterRegistry)
                .record(duration);
        DistributionSummary.builder("rag.provider.call.attempts")
                .description("Attempts used by outbound provider calls")
                .tags(tags("provider", provider, "outcome", outcome))
                .register(meterRegistry)
                .record(attempts);
    }

    public void recordReconciliation(String outcome, long relationalChunks, long vectorChunks) {
        Counter.builder("rag.reconciliation.count")
                .description("Count of version reconciliation checks")
                .tags(tags("outcome", outcome))
                .register(meterRegistry)
                .increment();
        DistributionSummary.builder("rag.reconciliation.chunk.drift")
                .description("Absolute chunk-count drift between PostgreSQL and Qdrant")
                .tags(tags("outcome", outcome))
                .register(meterRegistry)
                .record(Math.abs(relationalChunks - vectorChunks));
    }

    public void recordQuery(
            String rerankerProvider,
            String status,
            Duration totalDuration,
            int denseCandidateCount,
            int lexicalCandidateCount,
            int finalChunkCount) {
        Timer.builder("rag.query.duration")
                .description("Total query latency")
                .tags(tags("reranker", rerankerProvider, "status", status))
                .register(meterRegistry)
                .record(totalDuration);
        Counter.builder("rag.query.count")
                .description("Count of enterprise query requests")
                .tags(tags("reranker", rerankerProvider, "status", status))
                .register(meterRegistry)
                .increment();
        DistributionSummary.builder("rag.query.candidates.dense")
                .description("Dense candidate count per query")
                .tags(tags("reranker", rerankerProvider, "status", status))
                .register(meterRegistry)
                .record(denseCandidateCount);
        DistributionSummary.builder("rag.query.candidates.lexical")
                .description("Lexical candidate count per query")
                .tags(tags("reranker", rerankerProvider, "status", status))
                .register(meterRegistry)
                .record(lexicalCandidateCount);
        DistributionSummary.builder("rag.query.candidates.final")
                .description("Final chunk count per query")
                .tags(tags("reranker", rerankerProvider, "status", status))
                .register(meterRegistry)
                .record(finalChunkCount);
    }

    private List<Tag> tags(String... values) {
        java.util.ArrayList<Tag> tags = new java.util.ArrayList<>();
        for (int index = 0; index + 1 < values.length; index += 2) {
            tags.add(Tag.of(values[index], values[index + 1]));
        }
        return tags;
    }
}
