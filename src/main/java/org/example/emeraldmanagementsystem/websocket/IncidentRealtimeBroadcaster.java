package org.example.emeraldmanagementsystem.websocket;

import lombok.RequiredArgsConstructor;
import org.example.emeraldmanagementsystem.dto.response.IncidentRealtimeEvent;
import org.example.emeraldmanagementsystem.entity.User;
import org.example.emeraldmanagementsystem.repository.ResidencyRepository;
import org.example.emeraldmanagementsystem.repository.UserRepository;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.util.Objects;

@Component
@RequiredArgsConstructor
public class IncidentRealtimeBroadcaster {
    private static final String MANAGER_DESTINATION = "/topic/manager/incidents";
    private static final String RESIDENT_DESTINATION = "/queue/incidents";

    private final SimpMessagingTemplate messagingTemplate;
    private final ResidencyRepository residencyRepository;
    private final UserRepository userRepository;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void broadcast(IncidentRealtimeEvent event) {
        messagingTemplate.convertAndSend(MANAGER_DESTINATION, event);

        residencyRepository.findByApartmentIdAndEndDateIsNullAndDeletedFalse(event.apartmentId()).stream()
                .map(residency -> residency.getResidentId())
                .filter(StringUtils::hasText)
                .distinct()
                .map(userRepository::findByResidentIdAndDeletedFalse)
                .flatMap(java.util.Optional::stream)
                .filter(user -> "RESIDENT".equalsIgnoreCase(user.getRole()))
                .map(User::getUsername)
                .filter(StringUtils::hasText)
                .distinct()
                .forEach(username ->
                        messagingTemplate.convertAndSendToUser(username, RESIDENT_DESTINATION, event)
                );
    }
}
