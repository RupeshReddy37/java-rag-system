package com.rupesh.rag.benchmark;

import com.rupesh.rag.chunk.service.RecursiveChunker;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import com.rupesh.rag.structuring.model.SectionContent;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3)
@Measurement(iterations = 5)
@Fork(1)
public class ChunkingComplexityBenchmark {

    @Benchmark
    public void chunkLargeDocument(ChunkingState state, Blackhole blackhole) {
        blackhole.consume(state.chunker.chunk(state.section));
    }

    @State(Scope.Benchmark)
    public static class ChunkingState {

        @Param({"1000000", "2000000", "4000000"})
        int inputCharacters;

        RecursiveChunker chunker;
        SectionContent section;

        @Setup
        public void setup() {
            EnterpriseRagProperties properties = new EnterpriseRagProperties();
            chunker = new RecursiveChunker(properties);
            String sentence = "Enterprise retrieval preserves tenant isolation and grounded citations. ";
            String content = sentence.repeat((inputCharacters / sentence.length()) + 1)
                    .substring(0, inputCharacters);
            section = SectionContent.builder()
                    .sectionTitle("Benchmark")
                    .sectionPath("Benchmark")
                    .contentKind("PROSE")
                    .content(content)
                    .build();
        }
    }
}
