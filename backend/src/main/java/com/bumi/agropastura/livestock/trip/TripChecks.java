package com.bumi.agropastura.livestock.trip;

import com.bumi.agropastura.livestock.HerdLedger;
import com.bumi.agropastura.livestock.trip.TripDtos.Finding;
import com.bumi.agropastura.livestock.trip.TripDtos.PaperDto;
import com.bumi.agropastura.livestock.trip.TripDtos.PaperState;
import com.bumi.agropastura.livestock.trip.TripDtos.TripChecksDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueListDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationDtos.DueRowDto;
import com.bumi.agropastura.livestock.vaccine.VaccinationService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Evaluates blocks (which forbid leaving) and warnings (which require explicit confirmation)
 * for a movement trip on a given farm calendar day.
 */
@Component
@RequiredArgsConstructor
public class TripChecks {

    private final JdbcTemplate jdbc;
    private final HerdLedger ledger;
    private final VaccinationService vaccinations;

    public record TripRef(UUID id, UUID orgId, String purpose, String route, String status) {
    }

    public record AnimalRow(UUID animalId, UUID groupId) {
    }

    public record HeadsRow(UUID groupId, int heads) {
    }

    public TripChecksDto on(UUID farmId, TripRef trip, LocalDate day,
                            List<AnimalRow> animals, List<HeadsRow> untagged, List<PaperDto> papers) {
        List<Finding> blocks = new ArrayList<>();
        List<Finding> warnings = new ArrayList<>();

        if (animals.isEmpty() && untagged.isEmpty()) {
            blocks.add(new Finding("NO_ANIMALS", null, null, null, "no animals selected"));
        }

        // Group ids involved in this trip.
        Set<UUID> groups = new HashSet<>();
        for (AnimalRow a : animals) groups.add(a.groupId());
        for (HeadsRow h : untagged) groups.add(h.groupId());

        // Herd-level blocks: quarantine and (except there_and_back) withdrawal.
        boolean checkWithdrawal = !"there_and_back".equals(trip.purpose());
        for (UUID groupId : groups) {
            if (ledger.isQuarantined(farmId, groupId, day)) {
                blocks.add(new Finding("QUARANTINE", groupId, null, null, "group is quarantined on " + day));
            }
            if (checkWithdrawal && ledger.isUnderWithdrawal(farmId, groupId, day)) {
                blocks.add(new Finding("WITHDRAWAL", groupId, null, null, "group is under withdrawal on " + day));
            }
        }

        // Animal-level blocks: gone, moved, or away on another left there_and_back trip.
        for (AnimalRow a : animals) {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "select tag, status, group_id from lvs_animals where id = ? and farm_id = ?",
                    a.animalId(), farmId);
            if (rows.isEmpty()) {
                blocks.add(new Finding("ANIMAL_GONE", a.groupId(), a.animalId(), null, "animal not found"));
                continue;
            }
            Map<String, Object> row = rows.get(0);
            String tag = (String) row.get("tag");
            String status = (String) row.get("status");
            UUID currentGroup = (UUID) row.get("group_id");
            if (!"active".equals(status)) {
                blocks.add(new Finding("ANIMAL_GONE", a.groupId(), a.animalId(), null, tag + " (" + status + ")"));
            } else if (!currentGroup.equals(a.groupId())) {
                blocks.add(new Finding("ANIMAL_MOVED", a.groupId(), a.animalId(), null, tag));
            }
            Integer away = jdbc.queryForObject(
                    "select count(*) from lvs_trip_animals ta join lvs_trips t on t.id = ta.trip_id"
                            + " where ta.animal_id = ? and ta.trip_id <> ? and ta.open and t.status = 'left'"
                            + " and t.purpose = 'there_and_back'",
                    Integer.class, a.animalId(), trip.id());
            if (away != null && away > 0) {
                blocks.add(new Finding("AWAY", a.groupId(), a.animalId(), null, tag));
            }
        }

        // Untagged head availability block.
        for (HeadsRow h : untagged) {
            int available = ledger.untaggedAvailable(h.groupId());
            if (h.heads() > available) {
                blocks.add(new Finding("NOT_ENOUGH_HEADS", h.groupId(), null, null,
                        h.heads() + " > " + available));
            }
        }

        // Paper evaluation and warnings.
        List<PaperState> paperStates = PaperRules.evaluate(trip.route(), papers, day);
        for (PaperState ps : paperStates) {
            if (!ps.needed()) continue;
            if ("missing".equals(ps.state())) {
                warnings.add(new Finding("PAPER_MISSING", null, null, ps.type(), ps.type()));
            } else if ("expired".equals(ps.state())) {
                warnings.add(new Finding("PAPER_EXPIRED", null, null, ps.type(), ps.type()));
            }
        }
        // Check reused certificate numbers across left/closed trips in the same org.
        for (PaperDto p : papers) {
            if (!"vet_certificate".equals(p.type()) || p.number() == null || p.number().isBlank()) continue;
            List<String> codes = jdbc.queryForList(
                    "select t.code from lvs_trip_papers pp join lvs_trips t on t.id = pp.trip_id"
                            + " where t.organization_id = ? and t.id <> ? and t.status in ('left', 'closed')"
                            + " and pp.type = 'vet_certificate' and lower(btrim(pp.number)) = lower(btrim(?))"
                            + " limit 1",
                    String.class, trip.orgId(), trip.id(), p.number());
            if (!codes.isEmpty()) {
                warnings.add(new Finding("CERTIFICATE_REUSED", null, null, p.type(), codes.get(0)));
            }
        }

        // Vaccination warnings from VaccinationService.due (Part A integration).
        // With no active schedule there are no shot warnings.
        DueListDto due = vaccinations.due(farmId, day);
        if (!due.activeDiseases().isEmpty()) {
            Set<UUID> selectedAnimals = new HashSet<>();
            for (AnimalRow a : animals) selectedAnimals.add(a.animalId());
            Map<UUID, Integer> selectedUntagged = new HashMap<>();
            for (HeadsRow h : untagged) selectedUntagged.put(h.groupId(), h.heads());
            for (DueRowDto r : due.rows()) {
                boolean matches = r.animalId() != null
                        ? selectedAnimals.contains(r.animalId())
                        : selectedUntagged.containsKey(r.groupId());
                if (!matches) continue;
                switch (r.state()) {
                    case "OVERDUE", "PARTLY_DONE" ->
                            warnings.add(new Finding("SHOT_LATE", r.groupId(), r.animalId(), null, r.disease()));
                    case "UNKNOWN" ->
                            warnings.add(new Finding("SHOT_UNKNOWN", r.groupId(), r.animalId(), null, r.disease()));
                    default -> {
                    }
                }
            }
        }

        return new TripChecksDto(day, blocks, warnings, paperStates);
    }
}
