package com.cartati.switching.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.switching.domain.SwitchTransaction;
import com.cartati.switching.repository.SwitchTransactionRepository;

/**
 * Recherche dans le journal pour la console du switch : filtres facultatifs combinés (ET), tri par date
 * décroissante. Les index {@code (status, created_at)} et {@code (issuer_id, created_at)} servent les filtres
 * usuels ; la recherche par {@code transactionId} passe par la clé primaire.
 */
@Service
@Transactional(readOnly = true)
public class TransactionSearch {

    public static final int MAX_PAGE_SIZE = 100;

    private final SwitchTransactionRepository repository;

    public TransactionSearch(SwitchTransactionRepository repository) {
        this.repository = repository;
    }

    /** Critères ; un champ null n'est pas filtré. {@code from} inclus, {@code to} exclu. */
    public record Criteria(UUID transactionId, String merchantId, TransactionStatus status, String issuerId,
                           Instant from, Instant to) {
    }

    public Page<SwitchTransaction> search(Criteria criteria, int page, int size) {
        PageRequest pageable = PageRequest.of(Math.max(0, page), Math.clamp(size, 1, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "transactionId")));
        return repository.findAll(specification(criteria), pageable);
    }

    static Specification<SwitchTransaction> specification(Criteria c) {
        return (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> where = new ArrayList<>();
            if (c.transactionId() != null) {
                where.add(cb.equal(root.get("transactionId"), c.transactionId()));
            }
            if (c.merchantId() != null && !c.merchantId().isBlank()) {
                where.add(cb.equal(root.get("merchantId"), c.merchantId().trim()));
            }
            if (c.status() != null) {
                where.add(cb.equal(root.get("status"), c.status()));
            }
            if (c.issuerId() != null && !c.issuerId().isBlank()) {
                where.add(cb.equal(root.get("issuerId"), c.issuerId().trim()));
            }
            if (c.from() != null) {
                where.add(cb.greaterThanOrEqualTo(root.get("createdAt"), c.from()));
            }
            if (c.to() != null) {
                where.add(cb.lessThan(root.get("createdAt"), c.to()));
            }
            return cb.and(where.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
    }
}
