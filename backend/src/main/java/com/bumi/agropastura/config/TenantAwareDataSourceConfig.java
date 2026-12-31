package com.bumi.agropastura.config;

import com.bumi.agropastura.security.SecurityProperties;
import com.bumi.agropastura.security.TenantContext;
import org.springframework.beans.BeansException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Defense-in-depth wrapper over the primary DataSource that propagates {@link TenantContext#currentUserId()}
 * to Postgres {@code request.jwt.claim.sub} (and optional {@code bumi.security.db-rls-role}).
 * Always resets session-scoped settings on {@link Connection#close()} so HikariCP pools never leak tenant state.
 */
@Configuration
public class TenantAwareDataSourceConfig {

    private static final Pattern SAFE_ROLE_NAME = Pattern.compile("^[a-z_][a-z0-9_]*$");

    @Bean
    static BeanPostProcessor tenantContextDataSourcePostProcessor(SecurityProperties props) {
        String rlsRole = props.dbRlsRole() == null ? "" : props.dbRlsRole().trim();
        if (!rlsRole.isEmpty() && !SAFE_ROLE_NAME.matcher(rlsRole).matches()) {
            throw new IllegalArgumentException("Invalid bumi.security.db-rls-role: " + rlsRole);
        }
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) throws BeansException {
                if (bean instanceof DataSource ds && !(bean instanceof TenantContextDataSource)) {
                    return new TenantContextDataSource(ds, rlsRole.isEmpty() ? null : rlsRole);
                }
                return bean;
            }
        };
    }

    static final class TenantContextDataSource extends DelegatingDataSource {

        private final String rlsRole;

        TenantContextDataSource(DataSource target, String rlsRole) {
            super(target);
            this.rlsRole = rlsRole;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return wrap(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return wrap(super.getConnection(username, password));
        }

        private Connection wrap(Connection conn) throws SQLException {
            UUID userId = TenantContext.currentUserId();
            if (userId == null) {
                return conn;
            }
            boolean isLocal = !conn.getAutoCommit();
            applyContext(conn, userId.toString(), isLocal);
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        if ("close".equals(method.getName())) {
                            if (!isLocal && !conn.isClosed()) {
                                resetSessionContext(conn);
                            }
                            return method.invoke(conn, args);
                        }
                        try {
                            return method.invoke(conn, args);
                        } catch (java.lang.reflect.InvocationTargetException e) {
                            throw e.getCause();
                        }
                    }
            );
        }

        private void applyContext(Connection conn, String userId, boolean isLocal) throws SQLException {
            if (rlsRole != null) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "select set_config('request.jwt.claim.sub', ?, ?), set_config('role', ?, ?)")) {
                    ps.setString(1, userId);
                    ps.setBoolean(2, isLocal);
                    ps.setString(3, rlsRole);
                    ps.setBoolean(4, isLocal);
                    ps.execute();
                }
            } else {
                try (PreparedStatement ps = conn.prepareStatement("select set_config('request.jwt.claim.sub', ?, ?)")) {
                    ps.setString(1, userId);
                    ps.setBoolean(2, isLocal);
                    ps.execute();
                }
            }
        }

        private void resetSessionContext(Connection conn) {
            String sql = rlsRole != null
                    ? "select set_config('request.jwt.claim.sub', '', false), set_config('role', 'none', false)"
                    : "select set_config('request.jwt.claim.sub', '', false)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.execute();
            } catch (SQLException ignored) {
                // Connection closing anyway; do not mask primary errors.
            }
        }
    }
}
