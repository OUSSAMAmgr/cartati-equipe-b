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
import com.cartati.switching.dto.CaptureRequest;
import com.cartati.switching.dto.TransactionView;
import com.cartati.switching.mapper.TransactionMapper;
import com.cartati.switching.service.AuthorizationService;
import com.cartati.switching.service.CaptureService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Capture demandée par l'acquéreur (jeton de service), relayée à l'émetteur. */
@RestController
@RequestMapping("/api/switch/captures")
@Tag(name = "captures")
public class CaptureController {

    private final CaptureService captureService;

    public CaptureController(CaptureService captureService) {
        this.captureService = captureService;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Capturer une autorisation (relais vers l'émetteur, idempotent sur transactionId)")
    public ResponseEntity<TransactionView> capture(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = TransactionIds.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody CaptureRequest request) {
        UUID transactionId = request.transactionId();
        TransactionIds.requireSame(transactionIdHeader, TransactionContext.HEADER, transactionId);
        TransactionIds.requireSame(idempotencyKey, TransactionIds.IDEMPOTENCY_KEY, transactionId);
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            AuthorizationService.Result result = captureService.capture(transactionId, request.amount());
            return TransactionIds.respond(TransactionMapper.toView(result.transaction()), result.replayed(),
                    transactionId);
        }
    }
}
