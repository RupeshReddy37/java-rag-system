package com.rupesh.rag.retrieval.repository;

import com.rupesh.rag.retrieval.entity.RetrievalLogRecord;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RetrievalLogRecordRepository extends JpaRepository<RetrievalLogRecord, UUID> {
}
