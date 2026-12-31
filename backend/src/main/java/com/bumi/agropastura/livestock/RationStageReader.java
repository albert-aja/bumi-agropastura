package com.bumi.agropastura.livestock;

import com.bumi.agropastura.care.CareCueConfig;
import com.bumi.agropastura.entity.CalcConfigVersion;
import com.bumi.agropastura.platform.ConfigResolver;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationModule;
import com.bumi.agropastura.engine.modules.fauna.FaunaRationV3Module.Stage;
import com.bumi.agropastura.livestock.LivestockMath.MatingFact;
import com.bumi.agropastura.livestock.MotherCareMath.MotherState;
import com.bumi.agropastura.settings.RuntimeCalcConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** What the ration run and the input forecast need for the pregnancy and lactation feed factors. */
@Component
@RequiredArgsConstructor
public class RationStageReader {

    private static final int MODULE_VERSION = 3;

    private final ConfigResolver configs;
    private final JdbcTemplate jdbc;
    private final MotherCareReader mothers;

    /** A null factor is switched off. */
    public record Factors(Double latePregnancy, Double lactation) {
        public static final Factors NONE = new Factors(null, null);

        public static Factors from(Map<String, Object> config) {
            return new Factors(factor(config, "late_pregnancy_factor"), factor(config, "lactation_factor"));
        }

        /** Outside 1.0 to 2.0 counts as not set. */
        private static Double factor(Map<String, Object> config, String key) {
            return config.get(key) instanceof Number n && n.doubleValue() >= 1.0 && n.doubleValue() <= 2.0
                    ? n.doubleValue() : null;
        }

        public boolean any() {
            return latePregnancy != null || lactation != null;
        }
    }

    public Factors factors(UUID organizationId, LocalDate date) {
        CalcConfigVersion row = configs.resolveVersion(FaunaRationModule.KEY, MODULE_VERSION, date, organizationId);
        return row == null ? Factors.NONE : Factors.from(row.getConfig());
    }

    /** Days before the due date from which a dam counts as late-pregnant, or null when unset. */
    public Integer latePregnancyDays(UUID farmId, LocalDate date) {
        return RuntimeCalcConfig.resolveForFarm(jdbc, "care.cues", date, farmId)
                .map(row -> CareCueConfig.from(row.config(), row.placeholder()).latePregnancyDays())
                .orElse(null);
    }

    public Map<UUID, MotherCareReader.Dam> dams(UUID farmId, LocalDate asOf) {
        return mothers.dams(farmId, asOf, null);
    }

    /**
     * The herd's head counts on one day. A dam that is both late-pregnant and lactating counts once, with the higher
     * factor.
     *
     * @param projectFrom the forecast's first day: a confirmed due date from then on is taken as the birth; null for
     *                    a day that is judged on records alone
     */
    public static Stage stage(Collection<MotherCareReader.Dam> dams, UUID groupId, long heads, LocalDate day,
                              LocalDate projectFrom, Integer latePregnancyDays, Factors factors) {
        int late = 0;
        int lactating = 0;
        for (MotherCareReader.Dam dam : dams) {
            if (!groupId.equals(dam.groupId())) continue;
            MotherState state = expectedState(dam, day, projectFrom);
            boolean isLate = latePregnancyDays != null && state.pregnant() && state.dueOn() != null
                    && !day.isBefore(state.dueOn().minusDays(latePregnancyDays))
                    && !day.isAfter(state.dueOn().plusDays(LivestockMath.DUE_GRACE_DAYS));
            if (isLate && state.lactating()) {
                if (or1(factors.lactation()) > or1(factors.latePregnancy())) isLate = false;
            }
            if (isLate) late++;
            else if (state.lactating()) lactating++;
        }
        return new Stage(heads, late, lactating, factors.latePregnancy(), factors.lactation());
    }

    /** The dam's state on a day: a birth recorded after it has not happened yet, an expected one has. */
    static MotherState expectedState(MotherCareReader.Dam dam, LocalDate day, LocalDate projectFrom) {
        MatingFact m = dam.mating();
        LocalDate born = dam.lastBirthOn();
        if (born != null && born.isAfter(day)) born = null;
        String check = m == null ? null : m.checkResult();
        boolean delivered = m != null && born != null && !born.isBefore(m.bredOn());
        if (m != null && !m.delivered() && !delivered && projectFrom != null && "pregnant".equals(check)
                && m.expectedDueOn() != null && !m.expectedDueOn().isBefore(projectFrom)
                && !day.isBefore(m.expectedDueOn())) {
            born = m.expectedDueOn();
            delivered = true;
        }
        MatingFact onDay = m == null || m.bredOn().isAfter(day) ? null : new MatingFact(m.matingId(), m.damId(),
                m.damTag(), m.species(), m.bredOn(), m.expectedDueOn(), delivered, m.oestrousCycleDays(), check);
        return MotherCareMath.state(onDay, check, born, dam.traits(), day);
    }

    private static double or1(Double factor) {
        return factor == null ? 1.0 : factor;
    }
}
