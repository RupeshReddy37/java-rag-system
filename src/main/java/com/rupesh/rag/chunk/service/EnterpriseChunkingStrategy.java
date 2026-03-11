package com.rupesh.rag.chunk.service;

import com.rupesh.rag.chunk.model.ChunkSlice;
import com.rupesh.rag.chunk.spi.ChunkingStrategy;
import com.rupesh.rag.extraction.model.ParsedDocument;
import com.rupesh.rag.extraction.model.ParsedSection;
import com.rupesh.rag.structuring.model.SectionContent;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class EnterpriseChunkingStrategy implements ChunkingStrategy {

    private final RecursiveChunker recursiveChunker;

    @Override
    public List<ChunkSlice> chunk(ParsedDocument parsedDocument) {
        List<ChunkSlice> slices = new ArrayList<>();
        for (ParsedSection section : parsedDocument.getSections()) {
            SectionContent content = SectionContent.builder()
                    .sectionTitle(section.getSectionTitle())
                    .subsectionTitle(section.getSubsectionTitle())
                    .sectionPath(section.getSectionPath())
                    .pageNumber(section.getPageNumber())
                    .contentKind(section.getContentKind())
                    .content(section.getContent())
                    .build();
            slices.addAll(recursiveChunker.chunk(content));
        }
        return slices;
    }
}
