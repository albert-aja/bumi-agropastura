package com.bumi.agropastura.gis.service;

import com.bumi.agropastura.gis.dto.GisDtos.HydraulicAlertDto;
import com.bumi.agropastura.gis.entity.HydraulicEdge;
import com.bumi.agropastura.gis.entity.HydraulicNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Date;
import java.time.LocalDate;
import java.util.*;

/**
 * Places live hydraulic alerts on the network of a farm, using explicit links only: a line alert goes to the edges of
 * that irrigation line, a capacity alert to the nodes of the pumps it names. Read-only.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HydraulicAlertProjector {

    public record Projection(Map<UUID, List<HydraulicAlertDto>> nodes, Map<UUID, List<HydraulicAlertDto>> edges) {}

    private record Live(HydraulicAlertDto dto, UUID zoneId, JsonNode details) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public Projection project(UUID farmId, List<HydraulicNode> nodes, List<HydraulicEdge> edges) {
        Projection out = new Projection(new HashMap<>(), new HashMap<>());
        for (Live a : live(farmId)) {
            switch (a.dto().code()) {
                case "PUMP_CAPACITY_EXCEEDED", "POWER_CAP_EXCEEDED" -> {
                    Set<UUID> pumps = pumps(farmId, a);
                    for (HydraulicNode n : nodes) {
                        if ("pump".equals(n.getNodeKind()) && "pumps".equals(n.getLinkedTable())
                                && pumps.contains(n.getLinkedId())) put(out.nodes(), n.getId(), a.dto());
                    }
                }
                default -> line(a, nodes, edges, out);
            }
        }
        return out;
    }

    private void line(Live a, List<HydraulicNode> nodes, List<HydraulicEdge> edges, Projection out) {
        Set<String> lines = new HashSet<>();
        if (a.details().hasNonNull("lineId")) lines.add(a.details().get("lineId").asText());
        a.details().path("lineIds").forEach(id -> lines.add(id.asText()));

        Set<UUID> ends = new HashSet<>();
        for (HydraulicEdge e : edges) {
            if (e.getLinkedIrrigationLineId() == null || !lines.contains(e.getLinkedIrrigationLineId().toString()))
                continue;
            put(out.edges(), e.getId(), a.dto());
            ends.add(e.getFromNodeId());
            ends.add(e.getToNodeId());
        }
        // a zone's own suspicion marks that zone only; a line alert marks every zone intake the line reaches
        for (HydraulicNode n : nodes) {
            if (!"zones".equals(n.getLinkedTable())) continue;
            if (a.zoneId() != null ? a.zoneId().equals(n.getLinkedId()) : ends.contains(n.getId()))
                put(out.nodes(), n.getId(), a.dto());
        }
    }

    /** Pump alerts name pumps as "P-1+P-2"; power alerts name a supply, whose pumps are read from their versions. */
    private Set<UUID> pumps(UUID farmId, Live a) {
        Set<UUID> ids = new HashSet<>();
        for (JsonNode row : a.details().path("exceeded")) {
            if (row.hasNonNull("pumps")) {
                for (String code : row.get("pumps").asText().split("\\+")) {
                    ids.addAll(jdbc.queryForList("select id from pumps where farm_id = ? and code = ?", UUID.class,
                            farmId, code));
                }
            }
            if (row.hasNonNull("supply")) {
                ids.addAll(jdbc.queryForList("""
                        select v.pump_id from (select distinct on (pump_id) pump_id, power_supply_id
                                               from pump_power_versions where farm_id = ? and effective_from <= ?
                                               order by pump_id, effective_from desc, seq desc) v
                        join power_supplies s on s.id = v.power_supply_id where s.code = ?""", UUID.class,
                        farmId, Date.valueOf(a.dto().lastSeenDate()), row.get("supply").asText()));
            }
        }
        return ids;
    }

    private List<Live> live(UUID farmId) {
        return jdbc.query("""
                select id, zone_id, code, severity, status, message, last_seen_date, details::text as details
                from anomaly_alerts
                where farm_id = ? and status in ('OPEN', 'ACKNOWLEDGED')
                  and code in ('CLOGGED_LINE', 'PIPE_BURST_LEAK', 'SUSPECT_CLOG_OR_LEAK',
                               'PUMP_CAPACITY_EXCEEDED', 'POWER_CAP_EXCEEDED')
                order by last_seen_date desc, code""", (rs, i) -> new Live(
                new HydraulicAlertDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("severity"),
                        rs.getString("status"), rs.getString("message"),
                        rs.getObject("last_seen_date", LocalDate.class)),
                rs.getObject("zone_id", UUID.class), details(rs.getString("details"))), farmId);
    }

    private JsonNode details(String text) {
        try {
            return text == null ? json.createObjectNode() : json.readTree(text);
        } catch (JsonProcessingException e) {
            log.warn("unreadable alert details", e);
            return json.createObjectNode();
        }
    }

    private static void put(Map<UUID, List<HydraulicAlertDto>> map, UUID key, HydraulicAlertDto alert) {
        map.computeIfAbsent(key, k -> new ArrayList<>()).add(alert);
    }
}
