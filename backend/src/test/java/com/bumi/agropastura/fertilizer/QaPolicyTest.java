package com.bumi.agropastura.fertilizer;

import com.bumi.agropastura.fertilizer.entity.QaLog;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class QaPolicyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 26);
    private static final FertilizerPolicy DEFAULT = FertilizerPolicy.DEFAULT;

    private static BigDecimal dec(Integer v) {
        return v == null ? null : BigDecimal.valueOf(v);
    }

    private static QaLog log(int days, Integer temp, Integer moisture, Integer cn) {
        QaLog l = new QaLog();
        l.setCuringDays(days);
        l.setTemperatureC(dec(temp));
        l.setMoisturePct(dec(moisture));
        l.setCnRatio(dec(cn));
        return l;
    }

    @Test
    void defaultsKeepTodaysRules() {
        assertThat(QaPolicy.blocker(DEFAULT, "solid", log(20, 32, 35, 18), false, TODAY))
                .contains("curing time too short");
        assertThat(QaPolicy.blocker(DEFAULT, "solid", log(21, 40, 50, 25), false, TODAY)).isEmpty();
        assertThat(QaPolicy.blocker(DEFAULT, "liquid", log(14, null, null, null), false, TODAY)).isEmpty();
    }

    @Test
    void stricterPolicyBlocks() {
        FertilizerPolicy strict = new FertilizerPolicy(null, 60, 14, dec(40), dec(50), dec(25), dec(30), dec(15));
        assertThat(QaPolicy.blocker(strict, "solid", log(40, 32, 35, 18), false, TODAY))
                .contains("curing time too short");
    }

    @Test
    void nitrogenLossFollowsTheForm() {
        assertThat(DEFAULT.nLossPct("solid")).isEqualByComparingTo("30");
        assertThat(DEFAULT.nLossPct("liquid")).isEqualByComparingTo("15");
    }
}
