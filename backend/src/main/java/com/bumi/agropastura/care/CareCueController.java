package com.bumi.agropastura.care;

import com.bumi.agropastura.care.CareCueDtos.CareCueListDto;
import com.bumi.agropastura.security.FarmAccessGuard;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/care-cues")
@RequiredArgsConstructor
public class CareCueController {

    private final CareCueService service;

    @GetMapping
    public CareCueListDto careCues(Authentication auth, @PathVariable UUID farmId) {
        return service.list(FarmAccessGuard.userId(auth), farmId);
    }
}
