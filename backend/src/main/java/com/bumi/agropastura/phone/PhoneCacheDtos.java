package com.bumi.agropastura.phone;

import com.bumi.agropastura.livestock.trip.TripDtos.TripDto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** What the phone keeps of the water, feeding and trip data. A null part is outside the caller's scope or modules. */
public final class PhoneCacheDtos {

    private PhoneCacheDtos() {
    }

    public record PhoneCacheDto(LocalDate date, List<ZoneWaterDto> water, List<UUID> fedHerdIds, List<TripDto> trips) {
    }

    public record ZoneWaterDto(UUID zoneId, MoistureDto reading, AcceptedDayDto snapshot) {
    }

    public record MoistureDto(BigDecimal soilMoistureMm, String soilMoistureQuality) {
    }

    public record AcceptedDayDto(LocalDate snapshotDate, boolean latestAccepted,
                                 Map<String, Object> inputs, Map<String, Object> outputs) {
    }
}
