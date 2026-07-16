package com.rupesh.rag.platform.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class PlatformMetricsRecorderTest {

    @Test
    void recordsIngestionAndQueryMetrics() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        PlatformMetricsRecorder recorder = new PlatformMetricsRecorder(registry);

        recorder.recordIngestionStage("PARSING", "COMPLETED", Duration.ofMillis(42));
        recorder.recordIngestionJob("UPLOAD", "COMPLETED", 1);
        recorder.recordQuery("ollama", Duration.ofMillis(125), 10, 7, 4);
        recorder.recordQuery("ollama", "FAILED", Duration.ofMillis(200), 2, 1, 0);

        assertThat(registry.get("rag.ingestion.stage.duration").tags("stage", "PARSING", "status", "COMPLETED").timer().count()).isEqualTo(1);
        assertThat(registry.get("rag.ingestion.job.count").tags("jobType", "UPLOAD", "status", "COMPLETED").counter().count()).isEqualTo(1.0d);
        assertThat(registry.get("rag.query.duration").tags("reranker", "ollama", "status", "COMPLETED").timer().count()).isEqualTo(1);
        assertThat(registry.get("rag.query.duration").tags("reranker", "ollama", "status", "FAILED").timer().count()).isEqualTo(1);
        assertThat(registry.get("rag.query.candidates.final").tags("reranker", "ollama", "status", "COMPLETED").summary().totalAmount()).isEqualTo(4.0d);
    }
}
