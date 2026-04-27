package com.finsight.bff.client;

import com.finsight.common.dto.AlertResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

@FeignClient(name = "notification-service")
public interface NotificationClient {

    @GetMapping("/api/notifications/alerts")
    List<AlertResponse> alerts(
            @RequestParam(value = "company", required = false) String company,
            @RequestParam(value = "limit", required = false) Integer limit
    );
}