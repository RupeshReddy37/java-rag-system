package com.rupesh.rag.retrieval.model;

import com.rupesh.rag.conversation.model.ChatMessage;
import lombok.Builder;
import lombok.Value;

import java.util.List;
import java.util.UUID;

@Value
@Builder
public class RetrievalRequest {

    String query;
    UUID documentId;
    String section;
    Integer topK;
    Integer finalK;
    List<ChatMessage> conversationHistory;
}
