package com.rupesh.rag.retrieval.repository;

import com.rupesh.rag.retrieval.entity.RetrievalLogEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface RetrievalLogRepository extends JpaRepository<RetrievalLogEntity, UUID> {
}
