package org.example.emeraldmanagementsystem.websocket;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentWebSocketAuthInterceptorTest {
    @Mock
    private JwtDecoder jwtDecoder;
    @Mock
    private JwtAuthenticationConverter jwtAuthenticationConverter;

    @Test
    void authenticatesConnectAndRestrictsSubscriptionsByRole() {
        IncidentWebSocketAuthInterceptor interceptor =
                new IncidentWebSocketAuthInterceptor(jwtDecoder, jwtAuthenticationConverter);
        Jwt jwt = token("manager-user");
        when(jwtDecoder.decode("valid-token")).thenReturn(jwt);
        when(jwtAuthenticationConverter.convert(jwt)).thenReturn(
                new JwtAuthenticationToken(jwt, List.of(new SimpleGrantedAuthority("ROLE_MANAGER")))
        );

        Message<?> connectMessage = connectMessage("Bearer valid-token");
        Message<?> authenticatedMessage = interceptor.preSend(connectMessage, mock(MessageChannel.class));
        StompHeaderAccessor authenticatedAccessor =
                MessageHeaderAccessor.getAccessor(authenticatedMessage, StompHeaderAccessor.class);

        assertEquals("manager-user", authenticatedAccessor.getUser().getName());

        StompHeaderAccessor managerSubscription =
                subscription("/topic/manager/incidents", authenticatedAccessor.getUser());
        interceptor.preSend(message(managerSubscription), mock(MessageChannel.class));

        StompHeaderAccessor forbiddenSubscription =
                subscription("/user/queue/incidents", authenticatedAccessor.getUser());
        assertThrows(
                AccessDeniedException.class,
                () -> interceptor.preSend(message(forbiddenSubscription), mock(MessageChannel.class))
        );
    }

    @Test
    void rejectsClientPublishedMessages() {
        IncidentWebSocketAuthInterceptor interceptor =
                new IncidentWebSocketAuthInterceptor(jwtDecoder, jwtAuthenticationConverter);
        StompHeaderAccessor sendAccessor = StompHeaderAccessor.create(StompCommand.SEND);
        sendAccessor.setDestination("/topic/manager/incidents");

        assertThrows(
                AccessDeniedException.class,
                () -> interceptor.preSend(message(sendAccessor), mock(MessageChannel.class))
        );
    }

    private Jwt token(String username) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("valid-token")
                .header("alg", "none")
                .subject("keycloak-subject")
                .claim("preferred_username", username)
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
    }

    private Message<?> connectMessage(String authorization) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.CONNECT);
        accessor.setNativeHeader("Authorization", authorization);
        return message(accessor);
    }

    private StompHeaderAccessor subscription(String destination, java.security.Principal principal) {
        StompHeaderAccessor accessor = StompHeaderAccessor.create(StompCommand.SUBSCRIBE);
        accessor.setDestination(destination);
        accessor.setUser(principal);
        return accessor;
    }

    private Message<?> message(StompHeaderAccessor accessor) {
        accessor.setLeaveMutable(true);
        return MessageBuilder.createMessage(new byte[0], accessor.getMessageHeaders());
    }
}
