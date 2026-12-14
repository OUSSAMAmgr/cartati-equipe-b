package com.cartati.switching.clearing;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ClearingFileRepository extends JpaRepository<ClearingFile, UUID> {

    @Query("select coalesce(max(f.sequence), 0) from ClearingFile f "
            + "where f.issuerId = :issuerId and f.businessDate = :businessDate")
    int maxSequence(@Param("issuerId") String issuerId, @Param("businessDate") LocalDate businessDate);

    boolean existsByIssuerIdAndBusinessDateAndTrigger(String issuerId, LocalDate businessDate,
                                                      ClearingTrigger trigger);

    // Listes de la console : fichiers prêts, du plus récent au plus ancien
    List<ClearingFile> findTop100ByStatusOrderByBusinessDateDescSequenceDescIssuerIdAsc(ClearingFileStatus status);

    List<ClearingFile> findTop100ByStatusAndBusinessDateOrderBySequenceDescIssuerIdAsc(
            ClearingFileStatus status, LocalDate businessDate);

    List<ClearingFile> findTop100ByStatusAndIssuerIdOrderByBusinessDateDescSequenceDesc(
            ClearingFileStatus status, String issuerId);

    List<ClearingFile> findTop100ByStatusAndBusinessDateAndIssuerIdOrderBySequenceDesc(
            ClearingFileStatus status, LocalDate businessDate, String issuerId);
}
