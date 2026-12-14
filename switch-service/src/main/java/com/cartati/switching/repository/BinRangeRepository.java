package com.cartati.switching.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.cartati.switching.domain.BinRange;

public interface BinRangeRepository extends JpaRepository<BinRange, Long> {

    /** Émetteur de la plage active la plus étroite qui contient ce BIN. */
    @Query(nativeQuery = true, value = """
            SELECT issuer_id FROM bin_ranges
            WHERE active AND :bin BETWEEN range_low AND range_high
            ORDER BY (range_high - range_low), id
            LIMIT 1""")
    Optional<String> findIssuerIdForBin(@Param("bin") int bin);
}
