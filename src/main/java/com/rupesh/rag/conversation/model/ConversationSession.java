package com.rupesh.rag.conversation.model;

import lombok.Builder;
import lombok.Value;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Value
@Builder
public class ConversationSession {

    UUID sessionId;

    @Builder.Default
    List<ChatMessage> messages = new ArrayList<>();
}
