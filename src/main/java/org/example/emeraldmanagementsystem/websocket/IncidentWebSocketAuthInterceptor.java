package org.example.emeraldmanagementsystem.websocket;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Objects;

@Component
@RequiredArgsConstructor
@Slf4j
public class IncidentWebSocketAuthInterceptor implements ChannelInterceptor {
    private static final String MANAGER_DESTINATION = "/topic/manager/incidents";
    private static final String RESIDENT_DESTINATION = "/user/queue/incidents";

    private final JwtDecoder jwtDecoder;
    private final JwtAuthenticationConverter jwtAuthenticationConverter;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor =
                MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            log.warn("Rejected WebSocket message because STOMP headers are missing");
            throw new AccessDeniedException("STOMP headers are required");
        }

        StompCommand command = accessor.getCommand();
        try {
            if (command == StompCommand.CONNECT) {
                Authentication authentication = authenticate(accessor);
                accessor.setUser(authentication);
                log.info("WebSocket STOMP connection authenticated: user={}, sessionId={}",
                        authentication.getName(), accessor.getSessionId());
            } else if (command == StompCommand.SUBSCRIBE) {
                authorizeSubscription(accessor);
                log.info("WebSocket subscription authorized: user={}, destination={}, sessionId={}",
                        accessor.getUser().getName(), accessor.getDestination(), accessor.getSessionId());
            } else if (command == StompCommand.DISCONNECT) {
                log.info("WebSocket STOMP client disconnected: user={}, sessionId={}",
                        accessor.getUser() != null ? accessor.getUser().getName() : "unknown",
                        accessor.getSessionId());
            } else if (command == StompCommand.SEND) {
                throw new AccessDeniedException("Clients cannot publish incident messages");
            }
        } catch (AuthenticationException | AccessDeniedException exception) {
            log.warn("Rejected WebSocket STOMP command: command={}, user={}, destination={}, sessionId={}, reason={}",
                    command,
                    accessor.getUser() != null ? accessor.getUser().getName() : "unknown",
                    accessor.getDestination(),
                    accessor.getSessionId(),
                    exception.getMessage());
            throw exception;
        }
        return message;
    }

    private Authentication authenticate(StompHeaderAccessor accessor) {
        String authorization = accessor.getFirstNativeHeader("Authorization");
        if (!StringUtils.hasText(authorization) || !authorization.startsWith("Bearer ")) {
            throw new BadCredentialsException("A bearer token is required");
        }

        Jwt jwt;
        try {
            jwt = jwtDecoder.decode(authorization.substring("Bearer ".length()).trim());
        } catch (JwtException exception) {
            throw new BadCredentialsException("The WebSocket access token is invalid", exception);
        }

        Authentication converted = jwtAuthenticationConverter.convert(jwt);
        if (converted == null || !converted.isAuthenticated()) {
            throw new BadCredentialsException("The WebSocket access token is invalid");
        }

        String username = jwt.getClaimAsString("preferred_username");
        if (!StringUtils.hasText(username)) {
            username = jwt.getSubject();
        }
        if (!StringUtils.hasText(username)) {
            throw new BadCredentialsException("The WebSocket access token has no user identity");
        }

        return new JwtAuthenticationToken(jwt, converted.getAuthorities(), username);
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        Authentication authentication = accessor.getUser() instanceof Authentication current
                ? current
                : null;
        String destination = accessor.getDestination();
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication is required");
        }

        if (Objects.equals(destination, MANAGER_DESTINATION)
                && hasRole(authentication, "ROLE_MANAGER")) {
            return;
        }
        if (Objects.equals(destination, RESIDENT_DESTINATION)
                && hasRole(authentication, "ROLE_RESIDENT")) {
            return;
        }
        throw new AccessDeniedException("Subscription is not allowed");
    }

    private boolean hasRole(Authentication authentication, String role) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> role.equals(authority.getAuthority()));
    }
}
