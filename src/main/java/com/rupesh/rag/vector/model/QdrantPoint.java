package com.rupesh.rag.vector.model;

import lombok.*;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QdrantPoint {

    private String id;

    private List<Float> vector;

    private Payload payload;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class Payload {

        private String documentId;

        private String chunkId;

        private Integer page;

        private String section;

        private String text;
    }
}