package com.finsight.notification.service;

import com.finsight.common.dto.AlertResponse;
import com.finsight.common.events.AlertCreatedEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

@Service
@Slf4j
public class AlertService {

    private final CopyOnWriteArrayList<AlertResponse> alerts = new CopyOnWriteArrayList<>();

    public void add(AlertCreatedEvent event) {
        AlertResponse alert = new AlertResponse(
                event.alertId(),
                event.documentId(),
                event.company(),
                event.year(),
                event.severity(),
                event.title(),
                event.message(),
                event.evidence(),
                event.occurredAt()
        );
        alerts.add(alert);
        log.info("Alert stored [{}] {} - {}", alert.severity(), alert.company(), alert.title());
    }

    public List<AlertResponse> latest(int limit) {
        return alerts.stream()
                .sorted(Comparator.comparing(AlertResponse::occurredAt).reversed())
                .limit(Math.max(1, limit))
                .toList();
    }

    public List<AlertResponse> byCompany(String company, int limit) {
        if (company == null || company.isBlank()) return latest(limit);
        String needle = company.trim().toLowerCase();
        List<AlertResponse> filtered = new ArrayList<>();
        for (AlertResponse a : alerts) {
            if (a.company() != null && a.company().toLowerCase().equals(needle)) {
                filtered.add(a);
            }
        }
        filtered.sort(Comparator.comparing(AlertResponse::occurredAt).reversed());
        return filtered.stream().limit(Math.max(1, limit)).toList();
    }
}