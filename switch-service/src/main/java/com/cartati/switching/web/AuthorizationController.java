package com.cartati.switching.web;

import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.web.TransactionContext;
import com.cartati.switching.dto.AuthorizationRequest;
import com.cartati.switching.dto.AuthorizationResponse;
import com.cartati.switching.dto.OtpSubmission;
import com.cartati.switching.dto.TransactionView;
import com.cartati.switching.mapper.TransactionMapper;
import com.cartati.switching.service.AuthorizationService;
import com.cartati.switching.service.CancellationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Autorisations demandées par l'acquéreur (jeton de service). Un refus métier n'est pas une erreur HTTP :
 * 200 avec {@code status: REFUSEE}. Rejeu d'un doublon : même corps + {@code Idempotent-Replayed: true}.
 */
@RestController
@RequestMapping("/api/switch/authorizations")
@Tag(name = "authorizations")
public class AuthorizationController {

    private final AuthorizationService authorizationService;
    private final CancellationService cancellationService;

    public AuthorizationController(AuthorizationService authorizationService,
                                   CancellationService cancellationService) {
        this.authorizationService = authorizationService;
        this.cancellationService = cancellationService;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Router une demande d'autorisation vers l'émetteur (idempotent sur transactionId)")
    public ResponseEntity<AuthorizationResponse> authorize(
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @RequestHeader(value = TransactionIds.IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody AuthorizationRequest request) {
        UUID transactionId = request.transactionId();
        TransactionIds.requireSame(transactionIdHeader, TransactionContext.HEADER, transactionId);
        TransactionIds.requireSame(idempotencyKey, TransactionIds.IDEMPOTENCY_KEY, transactionId);
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            AuthorizationService.Result result = authorizationService.authorize(request);
            return TransactionIds.respond(TransactionMapper.toAuthorizationResponse(result.transaction()),
                    result.replayed(), transactionId);
        }
    }

    @PostMapping("/{transactionId}/otp")
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Transmettre l'OTP saisi par le porteur à l'émetteur")
    public ResponseEntity<AuthorizationResponse> submitOtp(
            @PathVariable UUID transactionId,
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader,
            @Valid @RequestBody OtpSubmission submission) {
        TransactionIds.requireSame(transactionIdHeader, TransactionContext.HEADER, transactionId);
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            return TransactionIds.respond(TransactionMapper.toAuthorizationResponse(
                    authorizationService.submitOtp(transactionId, submission.otp())), false, transactionId);
        }
    }

    @PostMapping("/{transactionId}/cancel")
    @PreAuthorize("hasRole('SERVICE')")
    @Operation(summary = "Annuler une autorisation non capturée (reversal MERCHANT_CANCEL vers l'émetteur)")
    public ResponseEntity<TransactionView> cancel(
            @PathVariable UUID transactionId,
            @RequestHeader(value = TransactionContext.HEADER, required = false) String transactionIdHeader) {
        TransactionIds.requireSame(transactionIdHeader, TransactionContext.HEADER, transactionId);
        try (TransactionContext.Scope ignored = TransactionContext.open(transactionId)) {
            AuthorizationService.Result result = cancellationService.cancel(transactionId);
            return TransactionIds.respond(TransactionMapper.toView(result.transaction()), result.replayed(),
                    transactionId);
        }
    }
}
