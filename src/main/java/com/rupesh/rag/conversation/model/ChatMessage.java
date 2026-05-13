package com.rupesh.rag.conversation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.annotation.JsonPOJOBuilder;
import lombok.Builder;
import lombok.Value;

import java.time.Instant;

@Value
@Builder
@JsonDeserialize(builder = ChatMessage.ChatMessageBuilder.class)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ChatMessage {

    Role role;
    String content;
    Instant timestamp;

    @JsonPOJOBuilder(withPrefix = "")
    public static class ChatMessageBuilder {
    }

    public enum Role {
        USER,
        ASSISTANT
    }
}
