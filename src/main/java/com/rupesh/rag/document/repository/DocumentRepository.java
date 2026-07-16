package com.rupesh.rag.document.repository;

import com.rupesh.rag.document.entity.DocumentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository
        extends JpaRepository<DocumentEntity, UUID>{

            Optional<DocumentEntity> findBySha256Hash(String sha256Hash);
    
}
