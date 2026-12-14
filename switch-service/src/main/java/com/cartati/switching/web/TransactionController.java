package com.cartati.switching.web;

import java.time.Instant;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.transaction.TransactionStatus;
import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.dto.TransactionPage;
import com.cartati.switching.dto.TransactionView;
import com.cartati.switching.mapper.TransactionMapper;
import com.cartati.switching.service.TransactionJournal;
import com.cartati.switching.service.TransactionSearch;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Journal du switch : l'acquéreur y lit l'état d'une transaction EN_ATTENTE ; la console (ADMIN, RESILIENCE_TESTER) le
 * consulte et le filtre.
 */
@RestController
@RequestMapping("/api/switch/transactions")
@Tag(name = "transactions")
public class TransactionController {

    private final TransactionJournal journal;
    private final TransactionSearch search;

    public TransactionController(TransactionJournal journal, TransactionSearch search) {
        this.journal = journal;
        this.search = search;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'RESILIENCE_TESTER')")
    @Operation(summary = "Rechercher dans le journal (console du switch), du plus récent au plus ancien")
    public TransactionPage search(@RequestParam(required = false) UUID transactionId,
                                  @RequestParam(required = false) String merchantId,
                                  @RequestParam(required = false) TransactionStatus status,
                                  @RequestParam(required = false) String issuerId,
                                  @RequestParam(required = false) Instant from,
                                  @RequestParam(required = false) Instant to,
                                  @RequestParam(defaultValue = "0") int page,
                                  @RequestParam(defaultValue = "20") int size) {
        TransactionSearch.Criteria criteria = new TransactionSearch.Criteria(transactionId, merchantId, status,
                issuerId, from, to);
        return TransactionPage.of(search.search(criteria, page, size).map(TransactionMapper::toView));
    }

    @GetMapping("/{transactionId}")
    @PreAuthorize("hasAnyRole('SERVICE', 'ADMIN', 'RESILIENCE_TESTER')")
    @Operation(summary = "État d'une transaction dans le journal du switch")
    public TransactionView get(@PathVariable UUID transactionId) {
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            return TransactionMapper.toView(journal.get(transactionId));
        }
    }
}
