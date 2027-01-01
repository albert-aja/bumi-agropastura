package com.bumi.agropastura.inventory;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.inventory.StockCountDtos.CountSheetLineDto;
import com.bumi.agropastura.inventory.StockCountDtos.PostCountRequest;
import com.bumi.agropastura.inventory.StockCountDtos.RejectCountRequest;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountDto;
import com.bumi.agropastura.inventory.StockCountDtos.StockCountRequest;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.security.FarmAccessGuard;
import com.bumi.agropastura.security.Role;
import com.bumi.agropastura.service.IdempotencyService;
import com.bumi.agropastura.service.ModuleConfigService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/farms/{farmId}/inventory")
@RequiredArgsConstructor
public class StockCountController {

    private static final String INVENTORY = "inventory";

    private final FarmAccessGuard guard;
    private final FarmMapper farms;
    private final ModuleConfigService modules;
    private final StockCountService counts;
    private final IdempotencyService idempotency;

    private record Caller(UUID user, UUID organizationId, Role role) {
        boolean seesBook() {
            return role.atLeast(Role.SUPERVISOR);
        }

        StockCountDto priced(StockCountDto count) {
            return role.atLeast(Role.MANAGER) ? count : count.withoutCost();
        }
    }

    private Caller caller(Authentication auth, UUID farmId, Role min) {
        UUID user = FarmAccessGuard.userId(auth);
        Role role = guard.requireScope(user, farmId, min, INVENTORY);
        Farm farm = farms.selectById(farmId);
        modules.requireEnabled(farm.getOrganizationId(), INVENTORY);
        return new Caller(user, farm.getOrganizationId(), role);
    }

    @GetMapping("/count-sheet")
    public List<CountSheetLineDto> countSheet(Authentication auth, @PathVariable UUID farmId) {
        caller(auth, farmId, Role.FIELD_OPERATOR);
        return counts.countSheet(farmId);
    }

    @GetMapping("/counts")
    public List<StockCountDto> list(Authentication auth, @PathVariable UUID farmId,
                                    @RequestParam(required = false) String status) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return counts.list(farmId, status, c.seesBook()).stream().map(c::priced).toList();
    }

    @PostMapping("/counts")
    @ResponseStatus(HttpStatus.CREATED)
    public StockCountDto submit(Authentication auth, @PathVariable UUID farmId,
                                @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                @Valid @RequestBody StockCountRequest r) {
        Caller c = caller(auth, farmId, Role.FIELD_OPERATOR);
        return idempotency.executeAtomic(farmId, c.user(), "POST /inventory/counts", key, r, 201,
                () -> c.priced(counts.submit(farmId, c.organizationId(), c.user(), r, c.seesBook())), StockCountDto.class);
    }

    @PostMapping("/counts/{countId}/post")
    public StockCountDto post(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID countId,
                              @Valid @RequestBody PostCountRequest r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return c.priced(counts.post(farmId, c.organizationId(), c.user(), countId, r));
    }

    @PostMapping("/counts/{countId}/reject")
    public StockCountDto reject(Authentication auth, @PathVariable UUID farmId, @PathVariable UUID countId,
                                @Valid @RequestBody RejectCountRequest r) {
        Caller c = caller(auth, farmId, Role.SUPERVISOR);
        return c.priced(counts.reject(farmId, c.user(), countId, r.note()));
    }
}
