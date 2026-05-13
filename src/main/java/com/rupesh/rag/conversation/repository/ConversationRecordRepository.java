package com.rupesh.rag.conversation.repository;

import com.rupesh.rag.conversation.entity.ConversationRecord;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ConversationRecordRepository extends JpaRepository<ConversationRecord, UUID> {

    Optional<ConversationRecord> findByIdAndTenantId(UUID id, String tenantId);

    Optional<ConversationRecord> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, String tenantId);
}
