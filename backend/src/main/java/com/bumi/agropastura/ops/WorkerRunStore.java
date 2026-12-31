package com.bumi.agropastura.ops;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;

/** Reads and writes {@code worker_runs}, the last outcome of every background worker. */
@Component
public class WorkerRunStore {

    public record Row(String worker, Instant lastSuccessAt, Instant lastFailureAt, String lastError, int failedItems) {}

    private final JdbcTemplate jdbc;

    public WorkerRunStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** A success keeps the last failure on record, and a failure keeps the last success. */
    public void save(String worker, Instant startedAt, Instant finishedAt, boolean ok, String error, String runId,
                     int failedItems) {
        jdbc.update("insert into worker_runs as w (worker, last_started_at, last_success_at, last_failure_at,"
                        + " last_error, last_run_id, failed_items) values (?,?,?,?,?,?,?)"
                        + " on conflict (worker) do update set last_started_at = excluded.last_started_at,"
                        + " last_success_at = coalesce(excluded.last_success_at, w.last_success_at),"
                        + " last_failure_at = coalesce(excluded.last_failure_at, w.last_failure_at),"
                        + " last_error = coalesce(excluded.last_error, w.last_error),"
                        + " last_run_id = excluded.last_run_id, failed_items = excluded.failed_items",
                worker, Timestamp.from(startedAt), ok ? Timestamp.from(finishedAt) : null,
                ok ? null : Timestamp.from(finishedAt), ok ? null : error, runId, failedItems);
    }

    public List<Row> all() {
        return jdbc.query("select worker, last_success_at, last_failure_at, last_error, failed_items from worker_runs",
                (rs, i) -> new Row(rs.getString("worker"), instant(rs, "last_success_at"),
                        instant(rs, "last_failure_at"), rs.getString("last_error"), rs.getInt("failed_items")));
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
