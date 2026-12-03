package org.example.emeraldmanagementsystem.websocket;

import org.example.emeraldmanagementsystem.common.enums.IncidentStatus;
import org.example.emeraldmanagementsystem.dto.response.IncidentRealtimeEvent;
import org.example.emeraldmanagementsystem.entity.Residency;
import org.example.emeraldmanagementsystem.entity.User;
import org.example.emeraldmanagementsystem.repository.ResidencyRepository;
import org.example.emeraldmanagementsystem.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.messaging.simp.SimpMessagingTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IncidentRealtimeBroadcasterTest {
    @Mock
    private SimpMessagingTemplate messagingTemplate;
    @Mock
    private ResidencyRepository residencyRepository;
    @Mock
    private UserRepository userRepository;

    @Test
    void broadcastsToManagersAndActiveApartmentResidents() {
        IncidentRealtimeBroadcaster broadcaster = new IncidentRealtimeBroadcaster(
                messagingTemplate,
                residencyRepository,
                userRepository
        );
        IncidentRealtimeEvent event = new IncidentRealtimeEvent(
                "STATUS_CHANGED",
                "incident-1",
                "apartment-1",
                "Broken hallway light",
                "Floor 6",
                IncidentStatus.ACKNOWLEDGED,
                null,
                LocalDateTime.now()
        );
        Residency residency = new Residency();
        residency.setResidentId("resident-1");
        User residentAccount = new User();
        residentAccount.setUsername("resident-user");
        residentAccount.setRole("RESIDENT");

        when(residencyRepository.findByApartmentIdAndEndDateIsNullAndDeletedFalse("apartment-1"))
                .thenReturn(List.of(residency));
        when(userRepository.findByResidentIdAndDeletedFalse("resident-1"))
                .thenReturn(Optional.of(residentAccount));

        broadcaster.broadcast(event);

        verify(messagingTemplate).convertAndSend("/topic/manager/incidents", event);
        verify(messagingTemplate).convertAndSendToUser("resident-user", "/queue/incidents", event);
    }
}
