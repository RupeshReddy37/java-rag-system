package com.rupesh.rag.conversation.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.conversation.entity.ConversationRecord;
import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.conversation.repository.ConversationRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class ConversationLedgerService {

    private final ConversationRecordRepository repository;
    private final EnterpriseRagProperties properties;
    private final ObjectMapper objectMapper;

    public List<ChatMessage> read(UUID conversationId, String tenantId) {
        if (!properties.getFeatures().isStoreConversationHistory() || conversationId == null) {
            return List.of();
        }
        return repository.findByIdAndTenantId(conversationId, tenantId)
                .map(record -> fromJson(record.getMessagesJson()))
                .orElse(List.of());
    }

    public UUID append(UUID conversationId, String tenantId, String userMessage, String assistantMessage) {
        if (!properties.getFeatures().isStoreConversationHistory()) {
            return conversationId;
        }
        UUID resolvedId = conversationId == null ? UUID.randomUUID() : conversationId;
        List<ChatMessage> messages = new ArrayList<>(read(resolvedId, tenantId));
        if (conversationId != null && messages.isEmpty()) {
            boolean existsForAnotherTenant = repository.findById(conversationId).isPresent();
            if (existsForAnotherTenant) {
                throw new ResourceNotFoundException("Conversation not found for tenant " + tenantId + ": " + conversationId);
            }
        }
        messages.add(ChatMessage.builder().role(ChatMessage.Role.USER).content(userMessage).build());
        messages.add(ChatMessage.builder().role(ChatMessage.Role.ASSISTANT).content(assistantMessage).build());
        trimToConfiguredHistory(messages);
        repository.save(ConversationRecord.builder()
                .id(resolvedId)
                .tenantId(tenantId)
                .messagesJson(toJson(messages))
                .updatedAt(OffsetDateTime.now())
                .build());
        return resolvedId;
    }

    private List<ChatMessage> fromJson(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<List<ChatMessage>>() {
            });
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to read conversation json", ex);
        }
    }

    private String toJson(List<ChatMessage> messages) {
        try {
            return objectMapper.writeValueAsString(messages);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to store conversation json", ex);
        }
    }

    private void trimToConfiguredHistory(List<ChatMessage> messages) {
        int maxMessages = Math.max(properties.getRetrieval().getConversationMaxHistoryMessages(), 0);
        if (maxMessages == 0) {
            messages.clear();
            return;
        }
        while (messages.size() > maxMessages) {
            messages.removeFirst();
        }
    }
}
