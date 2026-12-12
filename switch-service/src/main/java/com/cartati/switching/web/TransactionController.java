package com.cartati.switching.web;

import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.dto.TransactionView;
import com.cartati.switching.mapper.TransactionMapper;
import com.cartati.switching.service.TransactionJournal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Journal du switch : l'acquéreur y lit l'état d'une transaction EN_ATTENTE ; la console aussi (ADMIN, TEACHER). */
@RestController
@RequestMapping("/api/switch/transactions")
@Tag(name = "transactions")
public class TransactionController {

    private final TransactionJournal journal;

    public TransactionController(TransactionJournal journal) {
        this.journal = journal;
    }

    @GetMapping("/{transactionId}")
    @PreAuthorize("hasAnyRole('SERVICE', 'ADMIN', 'TEACHER')")
    @Operation(summary = "État d'une transaction dans le journal du switch")
    public TransactionView get(@PathVariable UUID transactionId) {
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            return TransactionMapper.toView(journal.get(transactionId));
        }
    }
}
