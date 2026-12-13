package com.cartati.token.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.cartati.token.dto.CryptogramRequest;
import com.cartati.token.dto.CryptogramView;
import com.cartati.token.dto.ProvisioningRequest;
import com.cartati.token.dto.TokenView;
import com.cartati.token.service.Caller;
import com.cartati.token.service.CryptogramService;
import com.cartati.token.service.TokenVaultService;

/**
 * Contrat token.yaml, tag tokens. Contrôleur mince : rôles ici, règles fines (propriétaire, service) dans le
 * service. Un token mal formé n'existe pas : 404 TOKEN_INCONNU.
 */
@RestController
@RequestMapping("/api/token/tokens")
public class TokenController {

    private final TokenVaultService vault;
    private final CryptogramService cryptograms;

    public TokenController(TokenVaultService vault, CryptogramService cryptograms) {
        this.vault = vault;
        this.cryptograms = cryptograms;
    }

    @PostMapping
    @PreAuthorize("hasRole('SERVICE')")
    public ResponseEntity<TokenView> provision(@Valid @RequestBody ProvisioningRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(vault.provision(request, Caller.current()));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('CLIENT', 'SERVICE', 'ADMIN', 'AGENT')")
    public List<TokenView> list(@RequestParam(required = false) UUID cardId) {
        return vault.list(cardId, Caller.current());
    }

    @DeleteMapping("/{token}")
    @PreAuthorize("hasAnyRole('CLIENT', 'SERVICE')")
    public ResponseEntity<Void> suspend(@PathVariable String token) {
        vault.suspend(token, Caller.current());
        return ResponseEntity.noContent().build();
    }

    /** Cryptogramme à usage unique (contenu du QR), pour le porteur propriétaire du token. */
    @PostMapping("/{token}/cryptograms")
    @PreAuthorize("hasRole('CLIENT')")
    public ResponseEntity<CryptogramView> cryptogram(@PathVariable String token,
                                                     @Valid @RequestBody CryptogramRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(cryptograms.generate(token, request, Caller.current()));
    }
}
