package com.bumi.agropastura.fire;

import com.bumi.agropastura.entity.Farm;
import com.bumi.agropastura.mapper.FarmMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Fetches noon fire weather outside the DB transaction and recomputes the Canadian FWI chain forward. */
@Service
@RequiredArgsConstructor
public class FireWeatherSyncService {

    static final int INITIAL_DAYS = 92;
    static final int MIN_DAYS = 3;
    static final int SETTLING_DAYS = 52;

    static boolean isSettling(LocalDate chainStart, LocalDate date) {
        return ChronoUnit.DAYS.between(chainStart, date) < SETTLING_DAYS;
    }

    private final FireWeatherClient client;
    private final FarmMapper farms;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final Clock clock;

    private record StoredDay(LocalDate date, double tempC, double rhPct, double windKmh, double rain24Mm,
                             FireWeatherIndex.Codes codes, LocalDate chainStart) {}

    public void sync(UUID farmId) {
        Farm farm = farms.selectById(farmId);
        if (farm == null || farm.getLatitude() == null || farm.getLongitude() == null) return;

        ZoneId zone = ZoneId.of(farm.getTimezone());
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate last = jdbc.queryForObject("select max(weather_date) from fire_weather_days where farm_id = ?",
                LocalDate.class, farmId);
        int pastDays = last == null ? INITIAL_DAYS
                : (int) Math.min(INITIAL_DAYS, Math.max(MIN_DAYS, ChronoUnit.DAYS.between(last, today) + 2));

        double lat = farm.getLatitude().doubleValue();
        double lon = farm.getLongitude().doubleValue();
        // Network call happens strictly outside any database transaction.
        Map<LocalDate, FireWeatherIndex.Weather> fetched = client.noon(lat, lon, zone, pastDays);
        if (fetched.isEmpty()) return;

        tx.executeWithoutResult(s -> store(farmId, lat, new TreeMap<>(fetched)));
    }

    private void store(UUID farmId, double lat, SortedMap<LocalDate, FireWeatherIndex.Weather> fetched) {
        LocalDate earliestFetched = fetched.firstKey();
        List<StoredDay> existingList = jdbc.query("""
                select weather_date, temp_c, rh_pct, wind_kmh, rain_24_mm, ffmc, dmc, dc, chain_start
                from fire_weather_days
                where farm_id = ? and weather_date >= ?
                order by weather_date""",
                (rs, i) -> new StoredDay(
                        rs.getObject(1, LocalDate.class),
                        rs.getDouble(2),
                        rs.getDouble(3),
                        rs.getDouble(4),
                        rs.getDouble(5),
                        new FireWeatherIndex.Codes(rs.getDouble(6), rs.getDouble(7), rs.getDouble(8)),
                        rs.getObject(9, LocalDate.class)),
                farmId, earliestFetched.minusDays(1));

        Map<LocalDate, StoredDay> existing = new TreeMap<>();
        for (StoredDay row : existingList) existing.put(row.date(), row);

        // Merge existing weather inputs with newly fetched ones so recomputation propagates forward.
        TreeMap<LocalDate, FireWeatherIndex.Weather> merged = new TreeMap<>();
        for (StoredDay row : existingList) {
            if (!row.date().isBefore(earliestFetched)) {
                merged.put(row.date(), new FireWeatherIndex.Weather(row.tempC(), row.rhPct(), row.windKmh(), row.rain24Mm()));
            }
        }
        merged.putAll(fetched);

        LocalDate firstChanged = null;
        for (Map.Entry<LocalDate, FireWeatherIndex.Weather> e : merged.entrySet()) {
            StoredDay prev = existing.get(e.getKey());
            if (prev == null || differs(prev, e.getValue())) {
                firstChanged = e.getKey();
                break;
            }
        }
        if (firstChanged == null) return;

        OffsetDateTime now = OffsetDateTime.now(clock);
        StoredDay seed = existing.get(firstChanged.minusDays(1));
        LocalDate prevDate = seed != null ? seed.date() : null;
        FireWeatherIndex.Codes prevCodes = seed != null ? seed.codes() : null;
        LocalDate chainStart = seed != null ? seed.chainStart() : null;

        for (Map.Entry<LocalDate, FireWeatherIndex.Weather> e : merged.tailMap(firstChanged).entrySet()) {
            LocalDate d = e.getKey();
            FireWeatherIndex.Weather w = e.getValue();
            boolean continuous = prevDate != null && prevDate.plusDays(1).equals(d) && prevCodes != null;
            FireWeatherIndex.Codes base = continuous ? prevCodes : FireWeatherIndex.START;
            LocalDate currentChain = continuous ? chainStart : d;

            FireWeatherIndex.Index idx = FireWeatherIndex.next(base, w, d.getMonthValue(), lat);
            jdbc.update("""
                    insert into fire_weather_days
                        (farm_id, weather_date, temp_c, rh_pct, wind_kmh, rain_24_mm,
                         ffmc, dmc, dc, isi, bui, fwi, chain_start, fetched_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    on conflict (farm_id, weather_date) do update set
                        temp_c = excluded.temp_c, rh_pct = excluded.rh_pct,
                        wind_kmh = excluded.wind_kmh, rain_24_mm = excluded.rain_24_mm,
                        ffmc = excluded.ffmc, dmc = excluded.dmc, dc = excluded.dc,
                        isi = excluded.isi, bui = excluded.bui, fwi = excluded.fwi,
                        chain_start = excluded.chain_start, fetched_at = excluded.fetched_at""",
                    farmId, d, w.tempC(), w.rhPct(), w.windKmh(), w.rain24Mm(),
                    idx.codes().ffmc(), idx.codes().dmc(), idx.codes().dc(),
                    idx.isi(), idx.bui(), idx.fwi(), currentChain, now);

            prevDate = d;
            prevCodes = idx.codes();
            chainStart = currentChain;
        }
    }

    private static boolean differs(StoredDay s, FireWeatherIndex.Weather w) {
        return Math.abs(s.tempC() - w.tempC()) > 0.01
                || Math.abs(s.rhPct() - w.rhPct()) > 0.01
                || Math.abs(s.windKmh() - w.windKmh()) > 0.01
                || Math.abs(s.rain24Mm() - w.rain24Mm()) > 0.01;
    }
}
