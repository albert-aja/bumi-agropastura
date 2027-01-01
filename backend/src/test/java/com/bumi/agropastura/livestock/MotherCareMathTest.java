package com.bumi.agropastura.livestock;

import com.bumi.agropastura.livestock.LivestockMath.MatingFact;
import com.bumi.agropastura.livestock.LivestockService.BreedingTraits;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class MotherCareMathTest {

    static final LocalDate BRED = LocalDate.of(2026, 1, 10);
    static final LocalDate DUE = BRED.plusDays(283);
    static final BreedingTraits TRAITS = new BreedingTraits(283, 21, 60, 305, 90, 45);

    static MatingFact mating(boolean delivered) {
        return new MatingFact(UUID.randomUUID(), UUID.randomUUID(), "C-1", "cattle", BRED, DUE, delivered, 21);
    }

    static MotherCareMath.MotherState state(String check, LocalDate lastBirth, BreedingTraits traits, LocalDate asOf) {
        return MotherCareMath.state(mating(false), check, lastBirth, traits, asOf);
    }

    @Test
    void pregnantNeedsAPregnantCheck() {
        assertThat(state("pregnant", null, TRAITS, BRED).pregnant()).isTrue();
        assertThat(state("pregnant", null, TRAITS, BRED).dueOn()).isEqualTo(DUE);
        assertThat(state("unsure", null, TRAITS, BRED).pregnant()).isFalse();
        assertThat(state("not_pregnant", null, TRAITS, BRED).pregnant()).isFalse();
        assertThat(state(null, null, TRAITS, BRED).pregnant()).isFalse();
        assertThat(MotherCareMath.state(null, null, null, TRAITS, BRED).pregnant()).isFalse();
    }

    @Test
    void birthSinceTheMatingClearsPregnant() {
        assertThat(state("pregnant", BRED.plusDays(280), TRAITS, DUE).pregnant()).isFalse();
        assertThat(MotherCareMath.state(mating(true), "pregnant", null, TRAITS, DUE).pregnant()).isFalse();
        assertThat(state("pregnant", BRED.minusDays(60), TRAITS, BRED).pregnant()).isTrue();
    }

    @Test
    void dryFromDryOffDayOfAPregnantDam() {
        var before = state("pregnant", null, TRAITS, DUE.minusDays(61));
        assertThat(before.dryOffOn()).isEqualTo(DUE.minusDays(60));
        assertThat(before.dry()).isFalse();
        assertThat(state("pregnant", null, TRAITS, DUE.minusDays(60)).dry()).isTrue();
    }

    @Test
    void damIsPregnantAndLactatingUntilDryOff() {
        LocalDate birth = BRED.minusDays(60);
        var both = state("pregnant", birth, TRAITS, BRED.plusDays(10));
        assertThat(both.pregnant()).isTrue();
        assertThat(both.lactating()).isTrue();
        var dried = state("pregnant", birth, TRAITS, DUE.minusDays(60));
        assertThat(dried.lactating()).isFalse();
        assertThat(dried.dry()).isTrue();
    }

    @Test
    void lactationEndsAfterTheLactationDays() {
        assertThat(state(null, BRED, TRAITS, BRED.plusDays(304)).lactating()).isTrue();
        assertThat(state(null, BRED, TRAITS, BRED.plusDays(305)).lactating()).isFalse();
    }

    @Test
    void weaningAndNextBreedingFollowTheBirth() {
        var open = state(null, BRED, TRAITS, BRED);
        assertThat(open.weanOn()).isEqualTo(BRED.plusDays(90));
        assertThat(open.nextBreedingOn()).isEqualTo(BRED.plusDays(45));
        assertThat(state("pregnant", BRED.minusDays(100), TRAITS, BRED).nextBreedingOn()).isNull();
    }

    @Test
    void anUnsetTraitHidesOnlyItsOwnValue() {
        LocalDate birth = BRED.minusDays(60);
        var noDryOff = state("pregnant", birth, new BreedingTraits(283, 21, null, 305, 90, 45), DUE.minusDays(1));
        assertThat(noDryOff.dryOffOn()).isNull();
        assertThat(noDryOff.dry()).isFalse();
        assertThat(noDryOff.weanOn()).isNotNull();
        var noLactation = state(null, birth, new BreedingTraits(283, 21, 60, null, 90, 45), BRED);
        assertThat(noLactation.lactating()).isFalse();
        assertThat(noLactation.weanOn()).isNotNull();
        var noWeaning = state(null, birth, new BreedingTraits(283, 21, 60, 305, null, 45), BRED);
        assertThat(noWeaning.weanOn()).isNull();
        assertThat(noWeaning.lactating()).isTrue();
        var noRebreed = state(null, birth, new BreedingTraits(283, 21, 60, 305, 90, null), BRED);
        assertThat(noRebreed.nextBreedingOn()).isNull();
        assertThat(noRebreed.weanOn()).isNotNull();
    }
}
