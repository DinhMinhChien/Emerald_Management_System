package org.example.emeraldmanagementsystem.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SecurityConfigTest {
    @Test
    void extractsRolesFromConfiguredIdentityClient() {
        SecurityConfig config = new SecurityConfig();
        ReflectionTestUtils.setField(config, "rolesClientId", "emerald-auth");
        JwtAuthenticationConverter converter = config.jwtAuthenticationConverter();
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("token")
                .header("alg", "none")
                .subject("user-1")
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .claim("resource_access", Map.of(
                        "emerald-auth",
                        Map.of("roles", List.of("MANAGER", "RESIDENT"))
                ))
                .build();

        assertEquals(
                List.of(
                        new SimpleGrantedAuthority("ROLE_MANAGER"),
                        new SimpleGrantedAuthority("ROLE_RESIDENT")
                ),
                converter.convert(jwt).getAuthorities().stream().toList()
        );
    }
}
