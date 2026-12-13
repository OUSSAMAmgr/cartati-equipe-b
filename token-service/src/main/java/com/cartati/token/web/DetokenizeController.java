package com.cartati.token.web;

import java.util.Optional;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.commons.web.TransactionContext;
import com.cartati.token.dto.DetokenizeRequest;
import com.cartati.token.dto.DetokenizeResponse;
import com.cartati.token.exception.TransactionIdMismatchException;
import com.cartati.token.service.Caller;
import com.cartati.token.service.DetokenizationService;

/** Contrat token.yaml, tag detokenization : réservé au switch (réseau interne, absent de la gateway). */
@RestController
public class DetokenizeController {

    private final DetokenizationService detokenization;

    public DetokenizeController(DetokenizationService detokenization) {
        this.detokenization = detokenization;
    }

    @PostMapping("/api/token/detokenize")
    @PreAuthorize("hasRole('SERVICE')")
    public ResponseEntity<DetokenizeResponse> detokenize(@RequestHeader(TransactionContext.HEADER) String transactionId,
                                                         @Valid @RequestBody DetokenizeRequest request) {
        if (!TransactionContext.parse(transactionId).equals(Optional.of(request.transactionId()))) {
            throw new TransactionIdMismatchException();
        }
        return ResponseEntity.ok().header(TransactionContext.HEADER, request.transactionId().toString())
                .body(detokenization.detokenize(request, Caller.current()));
    }
}
