package com.finsight.bff.client;

import com.finsight.common.dto.AuthResponse;
import com.finsight.common.dto.LoginRequest;
import com.finsight.common.dto.RegisterRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "auth-service")
public interface AuthClient {

    @PostMapping("/api/auth/register")
    AuthResponse register(@RequestBody RegisterRequest request);

    @PostMapping("/api/auth/login")
    AuthResponse login(@RequestBody LoginRequest request);
}
