package com.bumi.agropastura.forage;

import com.bumi.agropastura.forage.ForageMath.HerdNeed;
import com.bumi.agropastura.forage.ForageMath.Result;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ForageMathTest {

    private static final HerdNeed GOATS = new HerdNeed(20, new BigDecimal("1.2"));
    private static final HerdNeed SHEEP = new HerdNeed(10, new BigDecimal("2.1"));

    @Test
    void daysForOneHerd() {
        Result r = days("1500", "600", "5000", GOATS);

        assertThat(r.usableKgDm()).isEqualByComparingTo("450");
        assertThat(r.dailyNeedKgDm()).isEqualByComparingTo("24");
        assertThat(r.daysLeft()).isEqualByComparingTo("18.7");
        assertThat(r.missing()).isNull();
    }

    @Test
    void twoHerdsShareThePaddock() {
        Result r = days("1500", "600", "5000", GOATS, SHEEP);

        assertThat(r.dailyNeedKgDm()).isEqualByComparingTo("45");
        assertThat(r.daysLeft()).isEqualByComparingTo("10.0");
    }

    @Test
    void oneUnknownNeedMakesItUnknown() {
        assertUnknown(days("1500", "600", "5000", GOATS, new HerdNeed(10, null)), "NO_NEED");
    }

    @Test
    void grassBelowMinimumIsZeroDays() {
        Result r = days("500", "600", "5000", GOATS);

        assertThat(r.usableKgDm()).isEqualByComparingTo("0");
        assertThat(r.daysLeft()).isEqualByComparingTo("0");
        assertThat(r.missing()).isNull();
    }

    @Test
    void noAreaIsUnknown() {
        assertUnknown(days("1500", "600", null, GOATS), "NO_AREA");
    }

    @Test
    void theFirstMissingInputIsNamed() {
        assertUnknown(days(null, null, null), "NO_MEASUREMENT");
        assertUnknown(days("1500", null, null), "NO_MIN_RESIDUAL");
        assertUnknown(days("1500", "600", null), "NO_AREA");
        assertUnknown(days("1500", "600", "5000"), "NO_HERD");
    }

    @Test
    void anEmptyHerdEatsNothing() {
        assertUnknown(days("1500", "600", "5000", new HerdNeed(0, new BigDecimal("1.2"))), "NO_HERD");
        assertThat(days("1500", "600", "5000", GOATS, new HerdNeed(0, null)).daysLeft()).isEqualByComparingTo("18.7");
    }

    @Test
    void passedDaysAreSubtractedButNeverBelowZero() {
        assertThat(ForageMath.afterDays(new BigDecimal("18.7"), 3)).isEqualByComparingTo("15.7");
        assertThat(ForageMath.afterDays(new BigDecimal("2.0"), 3)).isEqualByComparingTo("0");
        assertThat(ForageMath.afterDays(null, 3)).isNull();
    }

    private static void assertUnknown(Result r, String missing) {
        assertThat(r.daysLeft()).isNull();
        assertThat(r.missing()).isEqualTo(missing);
    }

    private static Result days(String forage, String minimum, String area, HerdNeed... herds) {
        return ForageMath.daysLeft(number(forage), number(minimum), number(area), List.of(herds));
    }

    private static BigDecimal number(String s) {
        return s == null ? null : new BigDecimal(s);
    }
}
