package com.cartati.switching.support;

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

    public static RequestPostProcessor user(String... roles) {
        return jwt().jwt(j -> j.subject(UUID.randomUUID().toString()))
                .authorities(Arrays.stream(roles).map(r -> (GrantedAuthority) new SimpleGrantedAuthority("ROLE_" + r)).toList());
    }

    /** Jeton de service de l'acquéreur (client credentials) : sujet non UUID, rôle SERVICE. */
    public static RequestPostProcessor acquirer() {
        return jwt().jwt(j -> j.subject("acquirer-service"))
                .authorities(new SimpleGrantedAuthority("ROLE_SERVICE"));
    }
}
