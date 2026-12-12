package com.cartati.switching.web;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.dto.RefundRequest;
import com.cartati.switching.dto.RefundResponse;
import com.cartati.switching.service.RefundService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Remboursement demandé par l'acquéreur (Idempotency-Key = refundId), relayé à l'émetteur. */
@RestController
@RequestMapping("/api/switch/refunds")
@Tag(name = "refunds")
public class RefundController {

    private final RefundService refundService;

    public RefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Rembourser tout ou partie d'une transaction capturée (relais ; idempotent sur refundId)")
    public ResponseEntity<RefundResponse> refund(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = TransactionIds.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody RefundRequest request) {
        UUID transactionId = request.transactionId();
        TransactionIds.requireSame(transactionIdHeader, TransactionContext.HEADER, transactionId);
        TransactionIds.requireSame(idempotencyKey, TransactionIds.IDEMPOTENCY_KEY, request.refundId());
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            RefundService.Result result = refundService.refund(request);
            return TransactionIds.respond(result.response(), result.replayed(), transactionId);
        }
    }
}
