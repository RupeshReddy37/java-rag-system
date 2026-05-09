package com.rupesh.rag.ingestion.repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface IngestionJobClaimRepository {

    List<UUID> claimNextJobs(
            String leaseOwner,
            OffsetDateTime claimedAt,
            OffsetDateTime leaseExpiresAt,
            int limit);
}
