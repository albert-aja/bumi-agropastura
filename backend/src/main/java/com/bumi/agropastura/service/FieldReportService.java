package com.bumi.agropastura.service;

import com.bumi.agropastura.dto.FieldOpsDtos.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.ZoneOffset;
import java.util.*;

/** Configurable field reports and inspections. Templates are versioned and never edited in place. */
@Service
@RequiredArgsConstructor
public class FieldReportService {

    private static final TypeReference<List<TemplateFieldDto>> FIELDS = new TypeReference<>() {};
    private static final TypeReference<Map<String, Object>> ANSWERS = new TypeReference<>() {};
    private static final int MAX_TEXT = 2000;

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final AttachmentService attachments;

    /**
     * Latest version per code, where an organization's own template hides the global one with the same code;
     * {@code all} returns every version the organization can see.
     */
    public List<TemplateDto> templates(UUID organizationId, boolean all) {
        return jdbc.query("select " + (all ? "" : "distinct on (code) ") + "* from field_report_templates"
                        + " where organization_id is null or organization_id = ?"
                        + " order by code, organization_id nulls last, version desc",
                (rs, i) -> new TemplateDto(rs.getObject("id", UUID.class), rs.getString("code"), rs.getInt("version"),
                        rs.getString("kind"), rs.getString("name_en"), rs.getString("name_id"),
                        read(rs.getString("fields"), FIELDS), rs.getObject("organization_id") == null),
                organizationId);
    }

    @Transactional
    public UUID createTemplate(UUID organizationId, TemplateRequest r, UUID user) {
        Set<String> keys = new HashSet<>();
        for (TemplateFieldDto f : r.fields()) {
            if (!keys.add(f.key())) throw new IllegalArgumentException("duplicate field key: " + f.key());
            if (f.type().equals("choice") && (f.options() == null || f.options().isEmpty())) {
                throw new IllegalArgumentException("choice field needs options: " + f.key());
            }
            if (f.optionLabels() != null
                    && (!f.type().equals("choice") || !f.options().containsAll(f.optionLabels().keySet()))) {
                throw new IllegalArgumentException("option labels must name options of a choice field: " + f.key());
            }
        }
        Integer version = jdbc.queryForObject("select coalesce(max(version), 0) + 1 from field_report_templates"
                + " where organization_id = ? and code = ?", Integer.class, organizationId, r.code());
        UUID id = UUID.randomUUID();
        jdbc.update("insert into field_report_templates (id, organization_id, code, version, kind, name_en, name_id,"
                        + " fields, created_by) values (?,?,?,?,?,?,?,?::jsonb,?)",
                id, organizationId, r.code(), version, r.kind(), r.nameEn(), r.nameId(), write(r.fields()), user);
        return id;
    }

    /** The report id comes from the device: sending the same report again is a no-op. */
    @Transactional
    public UUID submit(UUID farmId, UUID organizationId, FieldReportRequest r, UUID user) {
        List<UUID> existing = jdbc.queryForList("select farm_id from field_reports where id = ?", UUID.class, r.id());
        if (!existing.isEmpty()) {
            Integer same = jdbc.queryForObject("select count(*) from field_reports where id = ? and farm_id = ?"
                            + " and reported_by = ? and template_id = ? and answers = ?::jsonb",
                    Integer.class, r.id(), farmId, user, r.templateId(), write(r.answers()));
            if (same != null && same == 1) return r.id();
            throw new ResponseStatusException(HttpStatus.CONFLICT, "report id already used with different content");
        }
        if ((r.latitude() == null) != (r.longitude() == null)) {
            throw new IllegalArgumentException("latitude and longitude go together");
        }
        List<List<TemplateFieldDto>> template = jdbc.query("select fields from field_report_templates"
                        + " where id = ? and (organization_id is null or organization_id = ?)",
                (rs, i) -> read(rs.getString("fields"), FIELDS), r.templateId(), organizationId);
        if (template.isEmpty()) throw new AccessDeniedException("access denied");
        validate(template.get(0), r.answers());
        if (r.workOrderId() != null) {
            Integer n = jdbc.queryForObject("select count(*) from work_orders where id = ? and farm_id = ?",
                    Integer.class, r.workOrderId(), farmId);
            if (n == null || n == 0) throw new AccessDeniedException("access denied");
        }
        jdbc.update("insert into field_reports (id, farm_id, zone_id, work_order_id, template_id, answers, latitude,"
                        + " longitude, accuracy_m, observed_at, reported_by) values (?,?,?,?,?,?::jsonb,?,?,?,?,?)",
                r.id(), farmId, r.zoneId(), r.workOrderId(), r.templateId(), write(r.answers()), r.latitude(),
                r.longitude(), r.accuracyM(), WorkOrderService.deviceTime(r.observedAt()), user);
        return r.id();
    }

    public List<FieldReportDto> recent(UUID farmId) {
        return recentPage(farmId, 100, 0).items();
    }

    public com.bumi.agropastura.dto.PageResponse<FieldReportDto> recentPage(UUID farmId, int limit, int offset) {
        int safeLimit = com.bumi.agropastura.dto.PageResponse.clampLimit(limit);
        int safeOffset = com.bumi.agropastura.dto.PageResponse.clampOffset(offset);
        Long totalObj = jdbc.queryForObject("select count(*) from field_reports where farm_id = ?", Long.class, farmId);
        long total = totalObj == null ? 0L : totalObj;
        Map<UUID, List<AttachmentRefDto>> photos = attachments.refs(farmId, "field_report");
        List<FieldReportDto> items = jdbc.query(
                "select * from field_reports where farm_id = ? order by created_at desc, id desc limit ? offset ?",
                (rs, i) -> new FieldReportDto(rs.getObject("id", UUID.class),
                        rs.getObject("template_id", UUID.class), rs.getObject("zone_id", UUID.class),
                        rs.getObject("work_order_id", UUID.class), read(rs.getString("answers"), ANSWERS),
                        (Double) rs.getObject("latitude"), (Double) rs.getObject("longitude"),
                        (Double) rs.getObject("accuracy_m"),
                        rs.getTimestamp("observed_at").toInstant().atOffset(ZoneOffset.UTC),
                        rs.getObject("reported_by", UUID.class),
                        rs.getTimestamp("created_at").toInstant().atOffset(ZoneOffset.UTC),
                        photos.getOrDefault(rs.getObject("id", UUID.class), List.of())),
                farmId, safeLimit, safeOffset);
        return com.bumi.agropastura.dto.PageResponse.of(items, safeLimit, safeOffset, total);
    }

    /** Blank stays missing: an absent answer is never turned into 0 or false. */
    static void validate(List<TemplateFieldDto> fields, Map<String, Object> answers) {
        Set<String> known = new HashSet<>();
        for (TemplateFieldDto f : fields) {
            known.add(f.key());
            Object v = answers.get(f.key());
            if (v == null || (v instanceof String s && s.isBlank())) {
                if (f.required()) throw new IllegalArgumentException("missing answer: " + f.key());
                continue;
            }
            boolean ok = switch (f.type()) {
                case "text" -> v instanceof String s && s.length() <= MAX_TEXT;
                case "number" -> v instanceof Number;
                case "boolean" -> v instanceof Boolean;
                case "choice" -> f.options() != null && f.options().contains(v);
                default -> false;
            };
            if (!ok) throw new IllegalArgumentException("invalid answer: " + f.key());
        }
        for (String key : answers.keySet()) {
            if (!known.contains(key)) throw new IllegalArgumentException("unknown field: " + key);
        }
    }

    private <T> T read(String value, TypeReference<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("stored JSON is invalid", e);
        }
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("cannot serialize", e);
        }
    }
}
