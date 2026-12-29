package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.CoreOpsDtos.GroupAnalyticsDto;
import com.bumi.agropastura.engine.AlertDraft;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.DayInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Gain;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Heat;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Item;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationConfig;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.RationInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule.Stock;
import com.bumi.agropastura.engine.modules.fauna.FaunaThiModule;
import com.bumi.agropastura.livestock.HerdProfileService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.*;

/**
 * Inputs and read side of fauna.ration@1. Run, result, supersession and alert lifecycle are
 * {@link ModuleRunRecorder}'s. Advisory only: nothing here feeds animals or controls equipment.
 */
@Service
@RequiredArgsConstructor
public class FaunaRationService implements ModuleRunner {

    private final ModuleRunRecorder recorder;
    private final ModuleConfigService modules;
    private final HerdProfileService profiles;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    @Override
    public String subjectType(String moduleKey) {
        return FaunaRationModule.KEY.equals(moduleKey) ? FaunaRationTrigger.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID groupId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, FaunaRationTrigger.SUBJECT, groupId, date,
                idempotencyKey, requestedBy, false), day -> prepare(farmId, groupId, day));
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID groupId, ModuleRunRecorder.Day day) {
        List<Map<String, Object>> group = jdbc.queryForList(
                "select code, species from animal_groups where id = ? and farm_id = ?", groupId, farmId);
        if (group.isEmpty()) throw new IllegalStateException("herd " + groupId + " is not on farm " + farmId);
        String code = (String) group.get(0).get("code");
        String species = (String) group.get(0).get("species");
        RationConfig config = RationConfig.from(day.config().getConfig());
        LocalDate date = day.date();

        Map<LocalDate, Feed> feeds = feeds(farmId, groupId, date.minusDays(config.windowDays() - 1L), date);
        List<DayInput> window = new ArrayList<>();
        for (LocalDate d = date.minusDays(config.windowDays() - 1L); !d.isAfter(date); d = d.plusDays(1)) {
            Feed feed = feeds.get(d);
            double perHead = plan(farmId, groupId, d).stream().mapToDouble(Item::kgPerHeadDay).sum();
            window.add(new DayInput(d, heads(groupId, d), perHead, heat(farmId, groupId, d, day),
                    feed == null || feed.unreadable() ? null : feed.kg(),
                    feed != null && feed.unreadable() ? "a feeding of this day is not logged in kg" : null));
        }

        List<Item> items = plan(farmId, groupId, date);
        LocalDate today = LocalDate.now(clock.withZone(day.tz()));
        List<Stock> stock = null;
        String skip = null;
        if (date.isBefore(today.minusDays(1))) skip = "stock is today's balance: not judged on a backdated day";
        else if (!modules.isEnabled(day.farm().getOrganizationId(), "inventory")) skip = "inventory module is off";
        else stock = stock(farmId, items, date, today);

        var profile = profiles.profileOn(farmId, groupId, date);
        String thresholdKey = null;
        String harvestMode = null;
        String noFeedReason = "bee".equals(species) ? "bee colonies do not use a ration" : null;
        if (profile.isPresent()) {
            var p = profile.get();
            day.ref("species_profile_version", p.versionId(), Map.of("code", p.code()));
            thresholdKey = config.maxFcr().containsKey(p.code()) ? p.code() : null;
            harvestMode = p.harvestMode();
            if (Boolean.FALSE.equals(p.usesFeed())) noFeedReason = "profile " + p.code() + " does not use feed";
        }

        day.provenance().put("herdCode", code);
        day.provenance().put("items", items.stream().map(Item::itemCode).toList());

        FaunaRationModule module = new FaunaRationModule(new RationInput(species, heads(groupId, date), day.closed(),
                window, items, stock, skip, gain(farmId, groupId, date, config), config, thresholdKey, harvestMode,
                noFeedReason));
        // the module lists only the codes it could decide, so an open day may clear one (stock is live)
        return new ModuleRunRecorder.Prepared(module, new ModuleRunRecorder.AlertScope(null, true, false, false,
                Set.of(), d -> withHerd(d, groupId, code),
                c -> FaunaRationTrigger.SUBJECT + ":" + groupId + ":" + c), null);
    }

    private static AlertDraft withHerd(AlertDraft d, UUID groupId, String code) {
        Map<String, Object> details = new LinkedHashMap<>(d.details());
        details.put("groupId", groupId.toString());
        details.put("groupCode", code);
        return new AlertDraft(d.code(), d.severity(), code + ": " + d.message(), details);
    }

    /** Head on the farm-local day; 0 before the herd existed. */
    private long heads(UUID groupId, LocalDate d) {
        List<Long> n = jdbc.queryForList("""
                select g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
                        where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0)
                  from animal_groups g
                 where g.id = ? and (livestock_day(g.farm_id, g.created_at) <= ?
                       or exists (select 1 from livestock_events e where e.group_id = g.id
                                   and livestock_day(e.farm_id, e.observed_at) <= ?))""",
                Long.class, d, groupId, d, d);
        return n.isEmpty() ? 0 : Math.max(0, n.get(0));
    }

    /** Ration lines in force on day d: per feed item the newest plan with valid_from <= d; 0 kg removes a line. */
    private List<Item> plan(UUID farmId, UUID groupId, LocalDate d) {
        return jdbc.query("""
                select distinct on (p.item_id) p.item_id, i.code, p.kg_per_head_day
                  from lvs_ration_plans p join inv_items i on i.id = p.item_id
                 where p.farm_id = ? and p.group_id = ? and p.valid_from <= ?
                 order by p.item_id, p.valid_from desc, p.created_at desc""",
                (rs, n) -> new Item(rs.getString("item_id"), rs.getString("code"),
                        rs.getDouble("kg_per_head_day")), farmId, groupId, d)
                .stream().filter(i -> i.kgPerHeadDay() > 0).toList();
    }

    private record Feed(double kg, boolean unreadable) {}

    /** Logged feed per day. A day without a row has no entry; a row not in kg makes its whole day unreadable. */
    private Map<LocalDate, Feed> feeds(UUID farmId, UUID groupId, LocalDate from, LocalDate to) {
        Map<LocalDate, Feed> out = new HashMap<>();
        jdbc.query("""
                select livestock_day(farm_id, observed_at) as day, sum(quantity) as kg,
                       bool_or(uom is distinct from 'kg' or quantity is null) as unreadable
                  from livestock_events
                 where farm_id = ? and group_id = ? and event_type = 'feeding'
                   and livestock_day(farm_id, observed_at) between ? and ?
                 group by 1""", rs -> {
            out.put(rs.getObject("day", LocalDate.class),
                    new Feed(rs.getDouble("kg"), rs.getBoolean("unreadable")));
        }, farmId, groupId, from, to);
        return out;
    }

    /** Heat of the herd's pen of that day, from the accepted fauna.thi@1 result of the same day. */
    private Heat heat(UUID farmId, UUID groupId, LocalDate d, ModuleRunRecorder.Day day) {
        List<UUID> pen = jdbc.queryForList("""
                select coalesce(
                  (select e.to_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                      and livestock_day(e.farm_id, e.observed_at) <= ? order by e.observed_at desc, e.created_at desc limit 1),
                  (select e.from_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                      and livestock_day(e.farm_id, e.observed_at) > ? order by e.observed_at, e.created_at limit 1),
                  g.pen_id)
                  from animal_groups g where g.id = ? and g.farm_id = ?""", UUID.class, d, d, groupId, farmId);
        if (pen.isEmpty() || pen.get(0) == null) return Heat.UNMEASURED;
        List<Map<String, Object>> rows = jdbc.queryForList("""
                select id, outputs::text as outputs, flags::text as flags from calculation_results
                 where farm_id = ? and module_key = ? and subject_type = 'herd_pen' and subject_id = ?
                   and period_start = ? and is_latest_accepted""", farmId, FaunaThiModule.KEY, pen.get(0),
                java.sql.Timestamp.from(d.atStartOfDay(day.tz()).toInstant()));
        if (rows.isEmpty()) return Heat.UNMEASURED;
        JsonNode flags = tree((String) rows.get(0).get("flags"));
        Set<String> codes = new HashSet<>();
        flags.path("alertCodes").forEach(c -> codes.add(c.asText()));
        Heat heat = codes.contains(FaunaThiModule.CRITICAL) ? Heat.CRITICAL
                : codes.contains(FaunaThiModule.MILD) ? Heat.MILD
                : tree((String) rows.get(0).get("outputs")).hasNonNull("hoursMild") ? Heat.NORMAL : Heat.UNMEASURED;
        day.ref("prior_result", (UUID) rows.get(0).get("id"),
                Map.of("module", FaunaThiModule.KEY, "date", d.toString(), "heat", heat.name()));
        return heat;
    }

    /** Usable stock (not expired, not held by a reservation) of the herd's items against the whole farm's need. */
    private List<Stock> stock(UUID farmId, List<Item> items, LocalDate date, LocalDate today) {
        List<Stock> out = new ArrayList<>();
        for (Item item : items) {
            UUID id = UUID.fromString(item.itemId());
            Double available = jdbc.queryForObject("""
                    select (coalesce((select sum(l.quantity) from inv_ledger l join inv_lots lot on lot.id = l.lot_id
                                       where l.farm_id = ? and l.item_id = i.id
                                         and (lot.expires_on is null or lot.expires_on >= ?)
                                         and not inv_lot_blocked(l.lot_id)), 0)
                          - coalesce((select sum(r.quantity - r.fulfilled_quantity) from inv_reservations r
                                       where r.farm_id = ? and r.item_id = i.id and r.status = 'active'), 0))
                          * u.to_base_factor
                      from inv_items i join uom_definitions u on u.code = i.uom_code where i.id = ?""",
                    Double.class, farmId, today, farmId, id);
            Double need = jdbc.queryForObject("""
                    with plans as (
                        select distinct on (p.group_id) p.group_id, p.kg_per_head_day from lvs_ration_plans p
                         where p.farm_id = ? and p.item_id = ? and p.valid_from <= ?
                         order by p.group_id, p.valid_from desc, p.created_at desc)
                    select coalesce(sum(p.kg_per_head_day * greatest(0, g.initial_head + coalesce(
                             (select sum(livestock_head_delta(e)) from livestock_events e
                               where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= ?), 0))), 0)
                      from plans p join animal_groups g on g.id = p.group_id""",
                    Double.class, farmId, id, date, date);
            out.add(new Stock(item.itemId(), item.itemCode(), available == null ? 0 : available,
                    need == null ? 0 : need));
        }
        return out;
    }

    /** First and last group weighing day of the window. Single-animal weighings are ignored. */
    private Gain gain(UUID farmId, UUID groupId, LocalDate date, RationConfig config) {
        record Weighed(LocalDate on, double avgKg) {}
        List<Weighed> days = jdbc.query("""
                select livestock_day(farm_id, observed_at) as day,
                       coalesce(sum(quantity * head) / sum(head), avg(quantity)) as avg_kg
                  from livestock_events
                 where farm_id = ? and group_id = ? and event_type = 'weighing' and animal_id is null
                   and quantity > 0 and coalesce(uom, 'kg') = 'kg'
                   and livestock_day(farm_id, observed_at) between ? and ?
                 group by 1 order by 1""",
                (rs, n) -> new Weighed(rs.getObject("day", LocalDate.class), rs.getDouble("avg_kg")),
                farmId, groupId, date.minusDays(config.fcrWindowDays() - 1L), date);
        if (days.size() < 2) return null;
        Weighed first = days.get(0), last = days.get(days.size() - 1);
        Map<LocalDate, Feed> feeds = feeds(farmId, groupId, first.on().plusDays(1), last.on());
        boolean everyDay = true;
        double kg = 0;
        for (LocalDate d = first.on().plusDays(1); !d.isAfter(last.on()); d = d.plusDays(1)) {
            Feed feed = feeds.get(d);
            if (feed == null || feed.unreadable()) everyDay = false;
            else kg += feed.kg();
        }
        double meanHeads = (heads(groupId, first.on()) + heads(groupId, last.on())) / 2.0;
        return new Gain(first.on(), last.on(), first.avgKg(), last.avgKg(), meanHeads, kg > 0 ? kg : null, everyDay);
    }

    // ------------------------------------------------------------------ read

    private record Latest(UUID runId, LocalDate date, String status, JsonNode outputs) {}

    /** Every herd of the farm with its latest ration figures and the ration alerts that are open now. */
    public List<GroupAnalyticsDto> analytics(UUID farmId) {
        Map<UUID, Latest> finished = latest(farmId, true), newest = latest(farmId, false);
        Map<UUID, List<String>> alerts = new HashMap<>();
        jdbc.query("""
                select r.subject_id, a.code from anomaly_alerts a join calculation_runs r on r.id = a.opened_by_run_id
                 where a.farm_id = ? and a.status in ('OPEN', 'ACKNOWLEDGED') and r.module = ? order by a.code""", rs -> {
            alerts.computeIfAbsent(rs.getObject("subject_id", UUID.class), k -> new ArrayList<>())
                    .add(rs.getString("code"));
        }, farmId, FaunaRationModule.KEY);
        return jdbc.query("select id from animal_groups where farm_id = ? order by code", (rs, i) -> {
            UUID id = rs.getObject("id", UUID.class);
            // intake and FCR come from a finished day; stock is judged by the newest run
            Latest now = newest.get(id), day = finished.getOrDefault(id, now);
            return new GroupAnalyticsDto(id,
                    day == null ? null : day.runId(), day == null ? null : day.date(),
                    day == null ? null : day.status(),
                    number(day, "expectedFeedKg"), number(day, "actualFeedKg"), number(day, "fcr"),
                    number(now, "runwayDays"), alerts.getOrDefault(id, List.of()));
        }, farmId);
    }

    private Map<UUID, Latest> latest(UUID farmId, boolean finishedOnly) {
        Map<UUID, Latest> out = new HashMap<>();
        jdbc.query("""
                select distinct on (r.subject_id) r.subject_id, r.run_id, c.calc_date, c.status, r.outputs::text as outputs
                  from calculation_results r join calculation_runs c on c.id = r.run_id
                 where r.farm_id = ? and r.module_key = ? and r.subject_type = 'herd'
                   and (not ? or coalesce((r.flags->>'periodClosed')::boolean, false))
                 order by r.subject_id, r.period_start desc, r.created_at desc""", rs -> {
            out.put(rs.getObject("subject_id", UUID.class), new Latest(rs.getObject("run_id", UUID.class),
                    rs.getObject("calc_date", LocalDate.class), rs.getString("status"),
                    tree(rs.getString("outputs"))));
        }, farmId, FaunaRationModule.KEY, finishedOnly);
        return out;
    }

    private JsonNode tree(String text) {
        try {
            return json.readTree(text);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored outputs are not JSON", e);
        }
    }

    private static Double number(Latest l, String key) {
        return l != null && l.outputs().hasNonNull(key) ? l.outputs().get(key).asDouble() : null;
    }
}
