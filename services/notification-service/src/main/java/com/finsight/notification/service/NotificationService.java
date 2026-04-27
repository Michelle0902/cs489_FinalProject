package com.finsight.notification.service;

import com.finsight.notification.dto.NotificationRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class NotificationService {
    public void send(NotificationRequest request) {
        log.info("Mock email to {} with subject {}", request.email(), request.subject());
    }
}