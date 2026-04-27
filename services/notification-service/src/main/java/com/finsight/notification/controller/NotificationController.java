package com.finsight.notification.controller;

import com.finsight.common.dto.AlertResponse;
import com.finsight.notification.dto.NotificationRequest;
import com.finsight.notification.service.AlertService;
import com.finsight.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final AlertService alertService;

    @PostMapping("/email")
    public ResponseEntity<Void> send(@RequestBody NotificationRequest request) {
        notificationService.send(request);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/alerts")
    public ResponseEntity<List<AlertResponse>> alerts(
            @RequestParam(value = "company", required = false) String company,
            @RequestParam(value = "limit", defaultValue = "20") Integer limit
    ) {
        if (company != null && !company.isBlank()) {
            return ResponseEntity.ok(alertService.byCompany(company, limit));
        }
        return ResponseEntity.ok(alertService.latest(limit));
    }
}