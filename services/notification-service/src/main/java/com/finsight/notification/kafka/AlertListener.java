package com.finsight.notification.kafka;

import com.finsight.common.events.AlertCreatedEvent;
import com.finsight.notification.service.AlertService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class AlertListener {

    private final AlertService alertService;

    @KafkaListener(topics = AlertCreatedEvent.TOPIC, groupId = "notification-service")
    public void onAlert(AlertCreatedEvent event) {
        if (event == null || event.alertId() == null || event.documentId() == null) {
            log.warn("Received empty alert event, skipping");
            return;
        }
        alertService.add(event);
    }
}