package com.bumi.agropastura.service;

import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Fed;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.NutrientInput;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.NutrientSpec;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV2Module.Tolerances;
import com.bumi.agropastura.engine.modules.telemetry.TelemetryModule;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.mapper.FarmMapper;
import com.bumi.agropastura.platform.ConfigResolver;
import java.math.BigDecimal;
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
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV3Module;
import com.bumi.agropastura.livestock.MotherCareReader;
import com.bumi.agropastura.livestock.RationStageReader;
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
    private final ConfigResolver configs;
    private final FarmMapper farms;
    private final RationStageReader stages;

    @Override
    public String subjectType(String moduleKey) {
        return FaunaRationModule.KEY.equals(moduleKey) ? FaunaRationTrigger.SUBJECT : null;
    }

    @Override
    public ModuleRunRecorder.Outcome run(String key, UUID farmId, UUID groupId, LocalDate date, String idempotencyKey,
                                         UUID requestedBy) {
        return recorder.run(new ModuleRunRecorder.Request(key, farmId, FaunaRationTrigger.SUBJECT, groupId, date,
                idempotencyKey, requestedBy, false, version(farmId, groupId, date)),
                day -> prepare(farmId, groupId, day));
    }

    /**
     * 3 when a pregnancy or lactation feed factor is set; otherwise 2 when any feed item planned or fed on the day has
     * a nutrient spec, else the wet-kg version 1.
     */
    private int version(UUID farmId, UUID groupId, LocalDate date) {
        if (factors(farmId, date).any()) return 3;
        return hasSpecs(farmId, groupId, date) ? 2 : 1;
    }

    private RationStageReader.Factors factors(UUID farmId, LocalDate date) {
        return stages.factors(farms.selectById(farmId).getOrganizationId(), date);
    }

    private boolean hasSpecs(UUID farmId, UUID groupId, LocalDate date) {
        Set<String> items = new HashSet<>();
        plan(farmId, groupId, date).forEach(i -> items.add(i.itemId()));
        fed(farmId, groupId, date).forEach(f -> items.add(f.itemId()));
        return !specs(farmId, items, date).isEmpty();
    }

    private ModuleRunRecorder.Prepared prepare(UUID farmId, UUID groupId, ModuleRunRecorder.Day day) {
        List<Map<String, Object>> group = jdbc.queryForList(
                "select code, species from animal_groups where id = ? and farm_id = ?", groupId, farmId);
        if (group.isEmpty()) throw new IllegalStateException("herd " + groupId + " is not on farm " + farmId);
        String code = (String) group.get(0).get("code");
        String species = (String) group.get(0).get("species");
        LocalDate date = day.date();
        var profile = profiles.profileOn(farmId, groupId, date);
        int moduleVersion = day.config().getModuleVersion();
        boolean staged = moduleVersion == 3;
        boolean dryMatter = moduleVersion == 2 || staged && hasSpecs(farmId, groupId, date);
        CalcConfigVersion rationRow = day.config();
        if (moduleVersion > 1) {
            // version 2 adds only the deficit tolerances: everything else stays in the version 1 config
            rationRow = configs.resolveVersion(FaunaRationModule.KEY, 1, date,
                    farms.selectById(farmId).getOrganizationId());
            day.ref("calc_config_version", rationRow.getId(),
                    Map.of("version", rationRow.getVersion(), "moduleVersion", 1));
        }
        RationConfig config = RationConfig.from(rationRow.getConfig());

        Map<LocalDate, Feed> feeds = feeds(farmId, groupId, date.minusDays(config.windowDays() - 1L), date);
        // the feed factors of version 3; dams are read per day, so a birth inside the window counts from its day
        RationStageReader.Factors factors = staged
                ? RationStageReader.Factors.from(day.config().getConfig()) : RationStageReader.Factors.NONE;
        Integer lateDays = staged ? stages.latePregnancyDays(farmId, date) : null;
        FaunaRationV3Module.Stage stageToday = null;
        // loaded once for the whole window: one query each, not one per day
        LocalDate from = date.minusDays(config.windowDays() - 1L);
        List<PlanRow> plans = planRows(farmId, groupId, date);
        Map<LocalDate, Long> heads = heads(groupId, from, date);
        Map<LocalDate, Heat> heats = heats(farmId, groupId, from, date, day);
        List<DayInput> window = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(date); d = d.plusDays(1)) {
            Feed feed = feeds.get(d);
            double perHead = planOn(plans, d).stream().mapToDouble(Item::kgPerHeadDay).sum();
            long head = heads.getOrDefault(d, 0L);
            double stageFactor = 1.0;
            if (staged) {
                Collection<MotherCareReader.Dam> dams = stages.dams(farmId, d).values();
                FaunaRationV3Module.Stage stage = RationStageReader.stage(dams, groupId, head, d, null, lateDays,
                        factors);
                stageFactor = stage.factor();
                if (d.equals(date)) stageToday = stage;
            }
            window.add(new DayInput(d, head, perHead, heats.getOrDefault(d, Heat.UNMEASURED),
                    feed == null || feed.unreadable() ? null : feed.kg(),
                    feed != null && feed.unreadable() ? "a feeding of this day is not logged in kg" : null,
                    stageFactor));
        }

        List<Item> items = planOn(plans, date);
        LocalDate today = LocalDate.now(clock.withZone(day.tz()));
        List<Stock> stock = null;
        String skip = null;
        if (date.isBefore(today.minusDays(1))) skip = "stock is today's balance: not judged on a backdated day";
        else if (!modules.isEnabled(day.farm().getOrganizationId(), "inventory")) skip = "inventory module is off";
        else stock = stock(farmId, items, date, today);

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

        RationInput input = new RationInput(species, heads.getOrDefault(date, 0L), day.closed(), window, items, stock, skip,
                gain(farmId, groupId, date, config), config, thresholdKey, harvestMode, noFeedReason);
        NutrientInput nutrients = dryMatter ? nutrients(farmId, groupId, items, day) : null;
        TelemetryModule module = staged ? new FaunaRationV3Module(input, nutrients, stageToday)
                : dryMatter ? new FaunaRationV2Module(input, nutrients) : new FaunaRationModule(input);
        // the module lists only the codes it could decide, so an open day may clear one (stock is live)
        return new ModuleRunRecorder.Prepared(module, new ModuleRunRecorder.AlertScope(null, true, false, false,
                Set.of(), d -> withHerd(d, groupId, code),
                c -> FaunaRationTrigger.SUBJECT + ":" + groupId + ":" + c), null);
    }

    private NutrientInput nutrients(UUID farmId, UUID groupId, List<Item> items, ModuleRunRecorder.Day day) {
        List<Fed> fed = fed(farmId, groupId, day.date());
        Set<String> ids = new HashSet<>();
        items.forEach(i -> ids.add(i.itemId()));
        fed.forEach(f -> ids.add(f.itemId()));
        Map<String, NutrientSpec> out = new HashMap<>();
        specs(farmId, ids, day.date()).forEach((item, s) -> {
            out.put(item, s.spec());
            day.ref("feed_nutrient_spec", s.id(), Map.of("itemId", item, "effectiveFrom", s.from().toString()));
        });
        Boolean unlinked = jdbc.queryForObject("""
                select exists (select 1 from livestock_events
                     where farm_id = ? and group_id = ? and event_type = 'feeding' and item_id is null
                       and livestock_day(farm_id, observed_at) = ?)""", Boolean.class, farmId, groupId, day.date());
        return new NutrientInput(out, fed, Boolean.TRUE.equals(unlinked), Tolerances.from(day.config().getConfig()));
    }

    /** Wet kg per feed item of the day's feedings that name one. */
    private List<Fed> fed(UUID farmId, UUID groupId, LocalDate date) {
        return jdbc.query("""
                select e.item_id, i.code, sum(e.quantity) as kg
                  from livestock_events e join inv_items i on i.id = e.item_id
                 where e.farm_id = ? and e.group_id = ? and e.event_type = 'feeding' and e.uom = 'kg'
                   and e.quantity is not null and livestock_day(e.farm_id, e.observed_at) = ?
                 group by e.item_id, i.code order by i.code""",
                (rs, n) -> new Fed(rs.getString("item_id"), rs.getString("code"), rs.getDouble("kg")),
                farmId, groupId, date);
    }

    private record DatedSpec(UUID id, LocalDate from, NutrientSpec spec) {}

    /** Per item the newest spec in force on the day. */
    private Map<String, DatedSpec> specs(UUID farmId, Set<String> itemIds, LocalDate date) {
        Map<String, DatedSpec> out = new HashMap<>();
        for (String itemId : itemIds) {
            jdbc.query("""
                    select id, effective_from, dry_matter_pct, crude_protein_pct, metabolizable_energy_mj_kg, tdn_pct
                      from feed_nutrient_specs
                     where farm_id = ? and inv_item_id = ? and effective_from <= ?
                     order by effective_from desc limit 1""", rs -> {
                out.put(itemId, new DatedSpec(rs.getObject("id", UUID.class),
                        rs.getObject("effective_from", LocalDate.class),
                        new NutrientSpec(figure(rs.getBigDecimal("dry_matter_pct")),
                                figure(rs.getBigDecimal("crude_protein_pct")),
                                figure(rs.getBigDecimal("metabolizable_energy_mj_kg")),
                                figure(rs.getBigDecimal("tdn_pct")))));
            }, farmId, UUID.fromString(itemId), date);
        }
        return out;
    }

    private static Double figure(BigDecimal v) {
        return v == null ? null : v.doubleValue();
    }

    private static AlertDraft withHerd(AlertDraft d, UUID groupId, String code) {
        Map<String, Object> details = new LinkedHashMap<>(d.details());
        details.put("groupId", groupId.toString());
        details.put("groupCode", code);
        return new AlertDraft(d.code(), d.severity(), code + ": " + d.message(), details);
    }

    /** Head on the farm-local day; 0 before the herd existed. */
    private long heads(UUID groupId, LocalDate d) {
        return heads(groupId, d, d).getOrDefault(d, 0L);
    }

    /** Head count of each day. Days before the herd existed are absent. */
    private Map<LocalDate, Long> heads(UUID groupId, LocalDate from, LocalDate to) {
        Map<LocalDate, Long> out = new HashMap<>();
        jdbc.query("""
                select d.day, g.initial_head + coalesce((select sum(livestock_head_delta(e)) from livestock_events e
                           where e.group_id = g.id and livestock_day(e.farm_id, e.observed_at) <= d.day), 0) as heads
                  from animal_groups g
                 cross join (select s::date as day
                               from generate_series(?::date, ?::date, interval '1 day') s) d
                 where g.id = ? and (livestock_day(g.farm_id, g.created_at) <= d.day
                        or exists (select 1 from livestock_events e where e.group_id = g.id
                                      and livestock_day(e.farm_id, e.observed_at) <= d.day))""", rs -> {
            out.put(rs.getObject("day", LocalDate.class), Math.max(0, rs.getLong("heads")));
        }, from, to, groupId);
        return out;
    }

    /** Ration lines in force on day d: per feed item the newest plan with valid_from <= d; 0 kg removes a line. */
    private record PlanRow(LocalDate validFrom, Item item) {}

    /** Every plan row in force up to {@code to}, per item newest first. */
    private List<PlanRow> planRows(UUID farmId, UUID groupId, LocalDate to) {
        return jdbc.query("""
                select p.item_id, i.code, p.kg_per_head_day, p.valid_from
                  from lvs_ration_plans p join inv_items i on i.id = p.item_id
                 where p.farm_id = ? and p.group_id = ? and p.valid_from <= ?
                 order by p.item_id, p.valid_from desc, p.created_at desc""",
                (rs, n) -> new PlanRow(rs.getObject("valid_from", LocalDate.class),
                        new Item(rs.getString("item_id"), rs.getString("code"), rs.getDouble("kg_per_head_day"))),
                farmId, groupId, to);
    }

    /** Per item the newest row in force on the day; items stopped with zero kg are left out. */
    private static List<Item> planOn(List<PlanRow> rows, LocalDate d) {
        Map<String, Item> newest = new LinkedHashMap<>();
        for (PlanRow row : rows) {
            if (!row.validFrom().isAfter(d)) newest.putIfAbsent(row.item().itemId(), row.item());
        }
        return newest.values().stream().filter(i -> i.kgPerHeadDay() > 0).toList();
    }

    private List<Item> plan(UUID farmId, UUID groupId, LocalDate d) {
        return planOn(planRows(farmId, groupId, d), d);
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
    /** An accepted pen heat result, by its own id for the provenance. */
    private record PenHeat(UUID resultId, Heat heat) {}

    /** The heat of each day in the pen the herd was in that day. Days with no result are absent. */
    private Map<LocalDate, Heat> heats(UUID farmId, UUID groupId, LocalDate from, LocalDate to,
                                       ModuleRunRecorder.Day day) {
        Map<LocalDate, UUID> pens = new LinkedHashMap<>();
        jdbc.query("""
                select d.day, coalesce(
                    (select e.to_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                       and livestock_day(e.farm_id, e.observed_at) <= d.day
                      order by e.observed_at desc, e.created_at desc limit 1),
                    (select e.from_pen_id from livestock_events e where e.group_id = g.id and e.event_type = 'movement'
                       and livestock_day(e.farm_id, e.observed_at) > d.day
                      order by e.observed_at, e.created_at limit 1),
                    g.pen_id) as pen_id
                  from animal_groups g
                 cross join (select s::date as day
                               from generate_series(?::date, ?::date, interval '1 day') s) d
                 where g.id = ? and g.farm_id = ?
                 order by d.day""", rs -> {
            UUID pen = rs.getObject("pen_id", UUID.class);
            if (pen != null) pens.put(rs.getObject("day", LocalDate.class), pen);
        }, from, to, groupId, farmId);
        if (pens.isEmpty()) return Map.of();

        Set<UUID> penIds = new LinkedHashSet<>(pens.values());
        List<Object> args = new ArrayList<>();
        args.add(farmId);
        args.add(FaunaThiModule.KEY);
        args.addAll(penIds);
        args.add(java.sql.Timestamp.from(from.atStartOfDay(day.tz()).toInstant()));
        args.add(java.sql.Timestamp.from(to.atStartOfDay(day.tz()).toInstant()));
        Map<String, PenHeat> results = new HashMap<>();
        jdbc.query("select id, subject_id, period_start, outputs::text as outputs, flags::text as flags"
                + " from calculation_results where farm_id = ? and module_key = ? and subject_type = 'herd_pen'"
                + " and subject_id in (" + String.join(",", Collections.nCopies(penIds.size(), "?")) + ")"
                + " and period_start between ? and ? and is_latest_accepted", rs -> {
            String key = rs.getObject("subject_id", UUID.class) + "@" + rs.getTimestamp("period_start").toInstant();
            results.putIfAbsent(key, new PenHeat(rs.getObject("id", UUID.class),
                    heatOf(rs.getString("outputs"), rs.getString("flags"))));
        }, args.toArray());

        Map<LocalDate, Heat> out = new HashMap<>();
        pens.forEach((d, pen) -> {
            PenHeat found = results.get(pen + "@" + d.atStartOfDay(day.tz()).toInstant());
            if (found == null) return;
            day.ref("prior_result", found.resultId(),
                    Map.of("module", FaunaThiModule.KEY, "date", d.toString(), "heat", found.heat().name()));
            out.put(d, found.heat());
        });
        return out;
    }

    private Heat heatOf(String outputsJson, String flagsJson) {
        JsonNode flags = tree(flagsJson);
        Set<String> codes = new HashSet<>();
        flags.path("alertCodes").forEach(c -> codes.add(c.asText()));
        return codes.contains(FaunaThiModule.CRITICAL) ? Heat.CRITICAL
                : codes.contains(FaunaThiModule.MILD) ? Heat.MILD
                : tree(outputsJson).hasNonNull("hoursMild") ? Heat.NORMAL : Heat.UNMEASURED;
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

    private record Latest(UUID runId, LocalDate date, String status, JsonNode outputs, int moduleVersion) {}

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
            boolean tdn = day != null && "TDN".equals(day.outputs().path("energyBasis").asText(null));
            return new GroupAnalyticsDto(id,
                    day == null ? null : day.runId(), day == null ? null : day.date(),
                    day == null ? null : day.status(),
                    number(day, "expectedFeedKg"), number(day, "actualFeedKg"), number(day, "fcr"),
                    number(now, "runwayDays"), alerts.getOrDefault(id, List.of()),
                    day == null ? null : day.moduleVersion(),
                    number(day, "dmiKg"), number(day, "targetDmiKg"), number(day, "cpKg"), number(day, "targetCpKg"),
                    number(day, "cpPctDm"), day == null ? null : day.outputs().path("energyBasis").asText(null),
                    number(day, tdn ? "tdnKg" : "meMj"), number(day, tdn ? "targetTdnKg" : "targetMeMj"));
        }, farmId);
    }

    private Map<UUID, Latest> latest(UUID farmId, boolean finishedOnly) {
        Map<UUID, Latest> out = new HashMap<>();
        jdbc.query("""
                select distinct on (r.subject_id) r.subject_id, r.run_id, c.calc_date, c.status, c.module_version, r.outputs::text as outputs
                  from calculation_results r join calculation_runs c on c.id = r.run_id
                 where r.farm_id = ? and r.module_key = ? and r.subject_type = 'herd'
                   and (not ? or coalesce((r.flags->>'periodClosed')::boolean, false))
                 order by r.subject_id, r.period_start desc, r.created_at desc""", rs -> {
            out.put(rs.getObject("subject_id", UUID.class), new Latest(rs.getObject("run_id", UUID.class),
                    rs.getObject("calc_date", LocalDate.class), rs.getString("status"),
                    tree(rs.getString("outputs")), rs.getInt("module_version")));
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
