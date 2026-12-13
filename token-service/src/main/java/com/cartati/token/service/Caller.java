package com.cartati.token.service;

import java.util.Collection;
import java.util.UUID;

import com.cartati.commons.security.CartatiPrincipal;
import com.cartati.commons.security.CartatiRoles;
import com.cartati.token.exception.ForbiddenOperationException;
import com.cartati.token.exception.UnauthenticatedException;

/**
 * Appelant de la requête, tiré du JWT validé. Les rôles sont déjà filtrés par {@code @PreAuthorize} ; ici, les
 * règles plus fines : un porteur n'agit que sur ses tokens, et seul le bon service (claim sub du jeton de
 * service) peut enregistrer une carte (l'émetteur) ou retrouver un PAN (le switch).
 */
public record Caller(CartatiPrincipal principal) {

    public static Caller current() {
        return new Caller(CartatiPrincipal.current().orElseThrow(UnauthenticatedException::new));
    }

    public boolean isCardholder() {
        return principal.hasRole(CartatiRoles.CLIENT) && !principal.isService();
    }

    /** Identifiant de l'utilisateur ; 403 pour un jeton dont le sujet n'est pas un UUID. */
    public UUID userId() {
        return principal.userId().orElseThrow(() -> new ForbiddenOperationException("Jeton sans utilisateur"));
    }

    public boolean isServiceAmong(Collection<String> clients) {
        return principal.isService() && clients.contains(principal.subject());
    }

    public void requireServiceAmong(Collection<String> clients) {
        if (!isServiceAmong(clients)) {
            throw new ForbiddenOperationException("Service non autorisé pour cette opération");
        }
    }
}
