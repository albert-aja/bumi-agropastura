package com.bumi.agropastura.livestock.vaccine;

import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.ScheduleDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.ScheduleRequest;
import com.bumi.agropastura.service.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Vaccine schedules, one per farm and disease. A saved version never changes; the newest one started applies. A draft
 * only fills in the form: it gives no due dates until a manager saves it with the vet's name and date.
 */
@Service
@RequiredArgsConstructor
public class VaccineScheduleService {

    private static final List<ScheduleDto> DRAFTS = List.of(
            draft("PMK", 90, 90, 28, 180, null),
            draft("LSD", 0, 180, null, 365, 21));
    /** The longest withdrawal period the herd ledger takes. */
    private static final int MAX_WITHDRAWAL_DAYS = 3650;

    private final JdbcTemplate jdbc;
    private final HerdOnDay herdOnDay;

    /** The schedule in force on that day; empty when none was saved or the newest one is turned off. */
    public Optional<VaccineRules.Schedule> current(UUID farmId, String disease, LocalDate day) {
        return active(farmId, day).stream().filter(s -> s.disease().equals(disease)).findFirst();
    }

    /** Resolves starter drafts from calc_config_versions (livestock.vaccine_drafts), falling back to DRAFTS. */
    List<ScheduleDto> resolveDrafts(UUID farmId, LocalDate day) {
        var fallback = DRAFTS.stream()
                .map(d -> new com.bumi.agropastura.settings.RuntimeCalcConfig.VaccineDraftConfig(
                        d.disease(), d.firstAgeDays(), d.firstAgeDamDays(), d.dose2GapDays(), d.repeatDays(), d.withdrawalDays()))
                .toList();
        var raw = com.bumi.agropastura.settings.RuntimeCalcConfig.forFarm(jdbc, "livestock.vaccine_drafts", day, farmId).orElse(null);
        return com.bumi.agropastura.settings.RuntimeCalcConfig.parseVaccineDrafts(raw, fallback).stream()
                .map(d -> draft(d.disease(), d.firstAgeDays(), d.firstAgeDamDays(), d.dose2GapDays(), d.repeatDays(), d.withdrawalDays()))
                .toList();
    }

    /** Every schedule in force on that day, in the order of the drafts. */
    List<VaccineRules.Schedule> active(UUID farmId, LocalDate day) {
        Map<String, ScheduleDto> newest = newest(farmId, day);
        return resolveDrafts(farmId, day).stream().map(draft -> newest.get(draft.disease()))
                .filter(s -> s != null && s.active())
                .map(s -> new VaccineRules.Schedule(s.disease(), s.species(), s.firstAgeDays(), s.firstAgeDamDays(),
                        s.dose2GapDays(), s.repeatDays(), s.withdrawalDays()))
                .toList();
    }

    /** Per disease the newest version started, also when it is turned off, or else the draft. */
    public List<ScheduleDto> list(UUID farmId) {
        LocalDate today = herdOnDay.today(farmId);
        Map<String, ScheduleDto> newest = newest(farmId, today);
        List<ScheduleDto> later = later(farmId, today);
        return DRAFTS.stream().map(draft -> newest.getOrDefault(draft.disease(), draft))
                .map(s -> s.withUpcomingFrom(upcomingFrom(s, later))).toList();
    }

    @Transactional
    public ScheduleDto save(UUID farmId, UUID user, ScheduleRequest r) {
        VaccinationService.requireDisease(r.disease());
        LocalDate today = herdOnDay.today(farmId);
        ScheduleDto inForce = newest(farmId, today).get(r.disease());
        if (inForce != null && r.validFrom() != null && inForce.validFrom().isAfter(r.validFrom())) {
            throw new ConflictException("a version from " + inForce.validFrom() + " is already in force");
        }
        ScheduleDto saved = r.active() ? turnOn(farmId, user, r, today) : turnOff(farmId, user, r, today);
        // the saved version may start later, so changes are counted from the one in force today
        ScheduleDto now = newest(farmId, today).getOrDefault(r.disease(), offFrom(saved, today));
        return saved.withUpcomingFrom(upcomingFrom(now, later(farmId, today)));
    }

    /**
     * Saves a version that is on. Turning off also writes off versions at later start days, and those would silently
     * switch the new version off again. So each later start day whose newest version is off gets a copy of the new
     * version. Later versions that are on stay as they are.
     */
    private ScheduleDto turnOn(UUID farmId, UUID user, ScheduleRequest r, LocalDate today) {
        if (r.vetName() == null || r.vetName().isBlank()) throw new IllegalArgumentException("vetName is required");
        if (r.confirmedOn() == null || r.confirmedOn().isAfter(today)) {
            throw new IllegalArgumentException("confirmedOn is required and cannot be in the future");
        }
        if (r.validFrom() == null) throw new IllegalArgumentException("validFrom is required");
        Set<String> covered = VaccinationService.DISEASE_SPECIES.get(r.disease());
        if (r.species() == null || r.species().isEmpty()
                || !r.species().stream().allMatch(s -> s != null && covered.contains(s))) {
            throw new IllegalArgumentException("species must be some of " + new TreeSet<>(covered));
        }
        if (r.firstAgeDays() == null || r.firstAgeDamDays() == null || r.repeatDays() == null) {
            throw new IllegalArgumentException("firstAgeDays, firstAgeDamDays and repeatDays are required");
        }
        if (r.firstAgeDays() < 0 || r.firstAgeDamDays() < 0) {
            throw new IllegalArgumentException("first ages cannot be negative");
        }
        if (r.repeatDays() <= 0 || (r.dose2GapDays() != null && r.dose2GapDays() <= 0)) {
            throw new IllegalArgumentException("repeatDays and dose2GapDays must be positive");
        }
        if (r.withdrawalDays() != null && (r.withdrawalDays() < 0 || r.withdrawalDays() > MAX_WITHDRAWAL_DAYS)) {
            throw new IllegalArgumentException("withdrawalDays must be 0 to " + MAX_WITHDRAWAL_DAYS);
        }
        ScheduleDto on = new ScheduleDto(r.disease(), true, r.species(), r.firstAgeDays(), r.firstAgeDamDays(),
                r.dose2GapDays(), r.repeatDays(), r.withdrawalDays(), r.vetName().trim(), r.confirmedOn(),
                r.validFrom(), false, null, null);
        List<LocalDate> offDays = later(farmId, r.validFrom()).stream()
                .filter(s -> s.disease().equals(r.disease()) && !s.active()).map(ScheduleDto::validFrom).toList();
        ScheduleDto saved = insert(farmId, user, on);
        offDays.forEach(day -> insert(farmId, user, copy(on, true, day)));
        return saved;
    }

    /**
     * Turns off the version in force on that day and every version that would start after it. Each off version is a
     * copy of the one it replaces, so the vet's values stay on record; only disease and validFrom are read.
     */
    private ScheduleDto turnOff(UUID farmId, UUID user, ScheduleRequest r, LocalDate today) {
        LocalDate from = r.validFrom() == null ? today : r.validFrom();
        List<ScheduleDto> off = new ArrayList<>();
        ScheduleDto on = newest(farmId, from).get(r.disease());
        if (on != null && on.active()) off.add(offFrom(on, from));
        later(farmId, from).stream().filter(s -> s.disease().equals(r.disease()) && s.active())
                .forEach(s -> off.add(offFrom(s, s.validFrom())));
        if (off.isEmpty()) throw new ConflictException("no " + r.disease() + " schedule is turned on");
        return off.stream().map(s -> insert(farmId, user, s)).toList().get(0);
    }

    private static ScheduleDto offFrom(ScheduleDto s, LocalDate from) {
        return copy(s, false, from);
    }

    private static ScheduleDto copy(ScheduleDto s, boolean active, LocalDate from) {
        return new ScheduleDto(s.disease(), active, s.species(), s.firstAgeDays(), s.firstAgeDamDays(),
                s.dose2GapDays(), s.repeatDays(), s.withdrawalDays(), s.vetName(), s.confirmedOn(), from, false, null,
                null);
    }

    private ScheduleDto insert(UUID farmId, UUID user, ScheduleDto s) {
        return jdbc.query("insert into lvs_vaccine_schedules (farm_id, disease, active, species, first_age_days,"
                        + " first_age_dam_days, dose2_gap_days, repeat_days, withdrawal_days, vet_name, confirmed_on,"
                        + " valid_from, created_by) values (?,?,?,?,?,?,?,?,?,?,?,?,?) returning *",
                ps -> {
                    ps.setObject(1, farmId);
                    ps.setString(2, s.disease());
                    ps.setBoolean(3, s.active());
                    ps.setArray(4, ps.getConnection().createArrayOf("text", new TreeSet<>(s.species()).toArray()));
                    ps.setInt(5, s.firstAgeDays());
                    ps.setInt(6, s.firstAgeDamDays());
                    ps.setObject(7, s.dose2GapDays());
                    ps.setInt(8, s.repeatDays());
                    ps.setObject(9, s.withdrawalDays());
                    ps.setString(10, s.vetName());
                    ps.setObject(11, s.confirmedOn());
                    ps.setObject(12, s.validFrom());
                    ps.setObject(13, user);
                }, VaccineScheduleService::row).get(0);
    }

    private Map<String, ScheduleDto> newest(UUID farmId, LocalDate day) {
        return jdbc.query("select distinct on (disease) * from lvs_vaccine_schedules"
                                + " where farm_id = ? and valid_from <= ?"
                                + " order by disease, valid_from desc, created_at desc",
                        VaccineScheduleService::row, farmId, day)
                .stream().collect(Collectors.toMap(ScheduleDto::disease, Function.identity()));
    }

    /** The versions that start after that day, on or off, earliest first; the newest row of a start day wins. */
    private List<ScheduleDto> later(UUID farmId, LocalDate day) {
        return jdbc.query("select distinct on (disease, valid_from) * from lvs_vaccine_schedules"
                                + " where farm_id = ? and valid_from > ?"
                                // clock_timestamp() by default, so it also orders rows of one transaction
                                + " order by disease, valid_from, created_at desc",
                        VaccineScheduleService::row, farmId, day);
    }

    /** The first later day that turns the schedule on or changes it; a plain copy of the version before is neither. */
    private static LocalDate upcomingFrom(ScheduleDto now, List<ScheduleDto> later) {
        ScheduleDto before = now;
        for (ScheduleDto s : later) {
            if (!s.disease().equals(now.disease())) continue;
            // copied without id and start day, so that only the values are compared
            if (s.active() && !copy(s, true, null).equals(copy(before, before.active(), null))) return s.validFrom();
            before = s;
        }
        return null;
    }

    private static ScheduleDto row(ResultSet rs, int n) throws SQLException {
        String[] species = (String[]) rs.getArray("species").getArray();
        return new ScheduleDto(rs.getString("disease"), rs.getBoolean("active"), new TreeSet<>(List.of(species)),
                rs.getInt("first_age_days"), rs.getInt("first_age_dam_days"),
                (Integer) rs.getObject("dose2_gap_days"), rs.getInt("repeat_days"),
                (Integer) rs.getObject("withdrawal_days"), rs.getString("vet_name"),
                rs.getObject("confirmed_on", LocalDate.class), rs.getObject("valid_from", LocalDate.class), false,
                rs.getObject("id", UUID.class), null);
    }

    private static ScheduleDto draft(String disease, int firstAgeDays, int firstAgeDamDays, Integer dose2GapDays,
                                     int repeatDays, Integer withdrawalDays) {
        return new ScheduleDto(disease, false, new TreeSet<>(VaccinationService.DISEASE_SPECIES.get(disease)),
                firstAgeDays, firstAgeDamDays, dose2GapDays, repeatDays, withdrawalDays, null, null, null, true, null,
                null);
    }
}
