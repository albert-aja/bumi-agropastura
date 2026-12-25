package com.bumi.agropastura.dto;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.UUID;

/** Tanks, cold rooms and the read-only pump list. A tank's contents is fixed once created. */
public final class PlaceDtos {
    private PlaceDtos() {}

    public record TankDto(UUID id, String code, String name, String contents, BigDecimal capacityL) {}

    public record ColdRoomDto(UUID id, String code, String name) {}

    public record PumpDto(UUID id, String code, String name) {}

    public record TankCreateRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 120) String name,
                                    @NotNull @Pattern(regexp = "water|fuel") String contents,
                                    @Positive @Digits(integer = 10, fraction = 2) BigDecimal capacityL) {}

    public record TankUpdateRequest(@NotBlank @Size(max = 120) String name,
                                    @Positive @Digits(integer = 10, fraction = 2) BigDecimal capacityL) {}

    public record ColdRoomCreateRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 120) String name) {}

    public record ColdRoomUpdateRequest(@NotBlank @Size(max = 120) String name) {}
}
