package com.rupesh.rag.conversation.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "conversations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ConversationRecord {

    @Id
    private UUID id;

    @Column(nullable = false, length = 128)
    private String tenantId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", nullable = false)
    private String messagesJson;

    private OffsetDateTime updatedAt;

    @Builder.Default
    @Column(nullable = false)
    private Long rowVersion = 0L;

    private OffsetDateTime expiresAt;

    private OffsetDateTime deletionRequestedAt;

    private OffsetDateTime deletedAt;
}
