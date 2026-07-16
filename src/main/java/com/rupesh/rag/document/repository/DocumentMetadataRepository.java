package com.rupesh.rag.document.repository;

import com.rupesh.rag.document.entity.DocumentMetadataEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DocumentMetadataRepository extends JpaRepository<DocumentMetadataEntity, UUID> {
}
