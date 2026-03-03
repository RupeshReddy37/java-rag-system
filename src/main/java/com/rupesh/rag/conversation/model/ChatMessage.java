package com.rupesh.rag.conversation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;
import lombok.Value;
import lombok.extern.jackson.Jacksonized;

import java.time.Instant;

@Value
@Builder
@Jacksonized
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatMessage {

    Role role;
    String content;
    Instant timestamp;

    public enum Role {
        USER,
        ASSISTANT
    }
}
