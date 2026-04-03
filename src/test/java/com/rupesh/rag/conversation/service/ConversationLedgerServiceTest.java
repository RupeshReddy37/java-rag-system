package com.rupesh.rag.conversation.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rupesh.rag.common.exception.ResourceNotFoundException;
import com.rupesh.rag.conversation.entity.ConversationRecord;
import com.rupesh.rag.conversation.model.ChatMessage;
import com.rupesh.rag.conversation.repository.ConversationRecordRepository;
import com.rupesh.rag.platform.config.EnterpriseRagProperties;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class ConversationLedgerServiceTest {

    @Test
    void readOnlyReturnsHistoryForSameTenant() throws Exception {
        ConversationRecordRepository repository = mock(ConversationRecordRepository.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setStoreConversationHistory(true);
        ObjectMapper objectMapper = new ObjectMapper();
        ConversationLedgerService service = new ConversationLedgerService(repository, properties, objectMapper);
        UUID conversationId = UUID.randomUUID();

        when(repository.findByIdAndTenantId(conversationId, "tenant-a")).thenReturn(Optional.of(ConversationRecord.builder()
                .id(conversationId)
                .tenantId("tenant-a")
                .messagesJson(objectMapper.writeValueAsString(List.of(
                        ChatMessage.builder().role(ChatMessage.Role.USER).content("hello").build(),
                        ChatMessage.builder().role(ChatMessage.Role.ASSISTANT).content("hi").build())))
                .updatedAt(OffsetDateTime.now())
                .build()));

        List<ChatMessage> messages = service.read(conversationId, "tenant-a");

        assertThat(messages).hasSize(2);
        assertThat(messages.getFirst().getContent()).isEqualTo("hello");
        verify(repository).findByIdAndTenantId(conversationId, "tenant-a");
    }

    @Test
    void appendRejectsConversationIdsOwnedByAnotherTenant() {
        ConversationRecordRepository repository = mock(ConversationRecordRepository.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setStoreConversationHistory(true);
        ConversationLedgerService service = new ConversationLedgerService(repository, properties, new ObjectMapper());
        UUID conversationId = UUID.randomUUID();

        when(repository.findByIdAndTenantId(conversationId, "tenant-a")).thenReturn(Optional.empty());
        when(repository.findById(conversationId)).thenReturn(Optional.of(ConversationRecord.builder()
                .id(conversationId)
                .tenantId("tenant-b")
                .messagesJson("[]")
                .updatedAt(OffsetDateTime.now())
                .build()));

        assertThatThrownBy(() -> service.append(conversationId, "tenant-a", "question", "answer"))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("tenant-a");
    }

    @Test
    void appendPersistsMessagesForSameTenantConversation() throws Exception {
        ConversationRecordRepository repository = mock(ConversationRecordRepository.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setStoreConversationHistory(true);
        ObjectMapper objectMapper = new ObjectMapper();
        ConversationLedgerService service = new ConversationLedgerService(repository, properties, objectMapper);
        UUID conversationId = UUID.randomUUID();

        when(repository.findByIdAndTenantId(conversationId, "tenant-a")).thenReturn(Optional.of(ConversationRecord.builder()
                .id(conversationId)
                .tenantId("tenant-a")
                .messagesJson(objectMapper.writeValueAsString(List.of(
                        ChatMessage.builder().role(ChatMessage.Role.USER).content("first").build(),
                        ChatMessage.builder().role(ChatMessage.Role.ASSISTANT).content("reply").build())))
                .updatedAt(OffsetDateTime.now())
                .build()));
        when(repository.save(any(ConversationRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.append(conversationId, "tenant-a", "second", "next");

        ArgumentCaptor<ConversationRecord> conversationCaptor = ArgumentCaptor.forClass(ConversationRecord.class);
        verify(repository).save(conversationCaptor.capture());
        ConversationRecord persisted = conversationCaptor.getValue();
        List<ChatMessage> persistedMessages = objectMapper.readValue(
                persisted.getMessagesJson(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, ChatMessage.class));

        assertThat(persisted.getTenantId()).isEqualTo("tenant-a");
        assertThat(persistedMessages).hasSize(4);
        assertThat(persistedMessages.get(2).getContent()).isEqualTo("second");
        assertThat(persistedMessages.get(3).getContent()).isEqualTo("next");
    }

    @Test
    void appendTrimsPersistedHistoryToConfiguredLimit() throws Exception {
        ConversationRecordRepository repository = mock(ConversationRecordRepository.class);
        EnterpriseRagProperties properties = new EnterpriseRagProperties();
        properties.getFeatures().setStoreConversationHistory(true);
        properties.getRetrieval().setConversationMaxHistoryMessages(3);
        ObjectMapper objectMapper = new ObjectMapper();
        ConversationLedgerService service = new ConversationLedgerService(repository, properties, objectMapper);
        UUID conversationId = UUID.randomUUID();

        when(repository.findByIdAndTenantId(conversationId, "tenant-a")).thenReturn(Optional.of(ConversationRecord.builder()
                .id(conversationId)
                .tenantId("tenant-a")
                .messagesJson(objectMapper.writeValueAsString(List.of(
                        ChatMessage.builder().role(ChatMessage.Role.USER).content("m1").build(),
                        ChatMessage.builder().role(ChatMessage.Role.ASSISTANT).content("m2").build())))
                .updatedAt(OffsetDateTime.now())
                .build()));
        when(repository.save(any(ConversationRecord.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.append(conversationId, "tenant-a", "m3", "m4");

        ArgumentCaptor<ConversationRecord> conversationCaptor = ArgumentCaptor.forClass(ConversationRecord.class);
        verify(repository).save(conversationCaptor.capture());
        List<ChatMessage> persistedMessages = objectMapper.readValue(
                conversationCaptor.getValue().getMessagesJson(),
                objectMapper.getTypeFactory().constructCollectionType(List.class, ChatMessage.class));

        assertThat(persistedMessages).hasSize(3);
        assertThat(persistedMessages).extracting(ChatMessage::getContent)
                .containsExactly("m2", "m3", "m4");
    }
}
