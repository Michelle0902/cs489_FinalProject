package com.finsight.bff.controller;

import com.finsight.bff.client.NotificationClient;
import com.finsight.common.dto.AlertResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/alerts")
@RequiredArgsConstructor
public class AlertBffController {

    private final NotificationClient notificationClient;

    @GetMapping
    public ResponseEntity<List<AlertResponse>> alerts(
            @RequestParam(value = "company", required = false) String company,
            @RequestParam(value = "limit", defaultValue = "20") Integer limit
    ) {
        return ResponseEntity.ok(notificationClient.alerts(company, limit));
    }
}