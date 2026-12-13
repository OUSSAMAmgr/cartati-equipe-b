package com.cartati.token.support;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;

import java.util.Arrays;
import java.util.UUID;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** JWT de test (spring-security-test) : sujet + rôles, comme un jeton de user-service. */
public final class TestJwt {

    private TestJwt() {
    }

    public static RequestPostProcessor user(UUID subject, String... roles) {
        return jwt().jwt(j -> j.subject(subject.toString()))
                .authorities(Arrays.stream(roles).map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    /** Porteur connecté à l'app (rôle CLIENT). */
    public static RequestPostProcessor cardholder(UUID userId) {
        return user(userId, "CLIENT");
    }

    /** Jeton de service (client credentials) : sujet = identifiant du service, rôle SERVICE. */
    public static RequestPostProcessor service(String clientId) {
        return jwt().jwt(j -> j.subject(clientId)).authorities(new SimpleGrantedAuthority("ROLE_SERVICE"));
    }

    public static RequestPostProcessor issuer() {
        return service("issuer-service");
    }

    public static RequestPostProcessor switchService() {
        return service("switch-service");
    }
}
