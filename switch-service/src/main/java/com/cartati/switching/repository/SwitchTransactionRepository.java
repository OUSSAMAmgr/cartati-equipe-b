package com.cartati.switching.repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.switching.domain.SwitchTransaction;

public interface SwitchTransactionRepository extends JpaRepository<SwitchTransaction, UUID>,
        JpaSpecificationExecutor<SwitchTransaction> {

    /**
     * Reversals sans accusé depuis {@code before}, verrouillés pour la transaction en cours. SKIP LOCKED : deux
     * répliques du switch ne relancent pas le même reversal en même temps.
     */
    @Query(value = "SELECT transaction_id FROM transactions WHERE reversal_status = 'PENDING' "
            + "AND reversal_requested_at < :before ORDER BY reversal_requested_at LIMIT :limit "
            + "FOR UPDATE SKIP LOCKED", nativeQuery = true)
    List<UUID> lockReversalsAwaitingAcknowledgement(@Param("before") Instant before, @Param("limit") int limit);
}
