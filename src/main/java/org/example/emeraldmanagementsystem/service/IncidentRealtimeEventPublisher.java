package org.example.emeraldmanagementsystem.service;

import lombok.RequiredArgsConstructor;
import org.example.emeraldmanagementsystem.dto.response.IncidentRealtimeEvent;
import org.example.emeraldmanagementsystem.entity.Incident;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Component
@RequiredArgsConstructor
public class IncidentRealtimeEventPublisher {
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ApplicationEventPublisher applicationEventPublisher;

    public void publish(String eventType, Incident incident) {
        applicationEventPublisher.publishEvent(new IncidentRealtimeEvent(
                eventType,
                incident.getId(),
                incident.getApartmentId(),
                incident.getTitle(),
                incident.getArea(),
                incident.getStatus(),
                incident.getAssigneeName(),
                LocalDateTime.now(BUSINESS_ZONE)
        ));
    }
}
