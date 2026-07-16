package com.rupesh.rag.chunk.spi;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.extraction.model.ParsedDocument;
import java.util.List;

public interface ChunkingStrategy {

    List<ChunkSlice> chunk(ParsedDocument parsedDocument);
}
