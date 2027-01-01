package com.bumi.agropastura.company;

import com.bumi.agropastura.ops.WorkerRun;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * Hourly check for due advisory CSV/PDF email digest schedules.
 * Guarded by a PostgreSQL session advisory lock so multiple backend instances cannot race
 * or double-send the same digest window.
 */
@Slf4j
@Component
public class OrgDigestScheduler {

    /** Deterministic 64-bit advisory lock key ("BUMIDIGS"). */
    static final long DIGEST_LOCK_KEY = 0x4255_4D49_4449_4753L;

    private final OrgDigestService service;
    private final DataSource dataSource;

    @Autowired
    public OrgDigestScheduler(OrgDigestService service, JdbcTemplate jdbc) {
        this(service, jdbc.getDataSource());
    }

    public OrgDigestScheduler(OrgDigestService service, DataSource dataSource) {
        this.service = service;
        this.dataSource = dataSource;
    }

    @Scheduled(cron = "0 5 * * * *")
    public void checkDueDigests() {
        try {
            if (!tryRunDueSchedules()) {
                log.info("Org digest scheduler skipped: lock held by another instance");
            }
        } catch (Exception ex) {
            WorkerRun.failed(ex);
            log.warn("Org digest scheduler run failed", ex);
        }
    }

    /**
     * Attempts to acquire the cluster-wide digest advisory lock on a dedicated connection
     * without holding a database transaction open across SMTP I/O.
     *
     * @return {@code true} if this instance acquired the lock and ran due schedules;
     *         {@code false} if another instance already holds the lock.
     */
    public boolean tryRunDueSchedules() throws SQLException {
        if (dataSource == null) {
            throw new IllegalStateException("DataSource is required for distributed digest lock");
        }
        try (Connection conn = dataSource.getConnection()) {
            boolean acquired = tryAdvisoryLock(conn, DIGEST_LOCK_KEY);
            if (!acquired) {
                return false;
            }
            try {
                int count = service.runDueSchedules();
                if (count > 0) {
                    log.info("Executed {} due org digest schedule(s)", count);
                }
                return true;
            } finally {
                releaseAdvisoryLock(conn, DIGEST_LOCK_KEY);
            }
        }
    }

    private static boolean tryAdvisoryLock(Connection conn, long key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("select pg_try_advisory_lock(?)")) {
            ps.setLong(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    private static void releaseAdvisoryLock(Connection conn, long key) {
        try (PreparedStatement ps = conn.prepareStatement("select pg_advisory_unlock(?)")) {
            ps.setLong(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && !rs.getBoolean(1)) {
                    log.warn("Org digest advisory lock {} was not held on release", key);
                }
            }
        } catch (SQLException ex) {
            log.warn("Failed to release org digest advisory lock {}", key, ex);
        }
    }
}
