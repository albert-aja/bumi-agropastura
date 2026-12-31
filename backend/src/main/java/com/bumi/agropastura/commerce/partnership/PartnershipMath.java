package com.bumi.agropastura.commerce.partnership;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Pure deterministic calculation helpers for kemitraan (inti-plasma & titip ternak / gaduhan).
 * Preserves strict zero-vs-missing semantics: unpriced inputs keep totals/entitlements {@code null}.
 */
public final class PartnershipMath {

    private static final BigDecimal ZERO_MONEY = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private PartnershipMath() {}

    public record AdvanceLine(UUID id, UUID voidsAdvanceId, BigDecimal totalValueIdr) {}

    public record ReturnLine(
            UUID id,
            UUID voidsReturnId,
            String returnKind,
            BigDecimal grossValueIdr,
            Integer offspringTotalHead,
            Integer offspringPartnerHead,
            Integer offspringOwnerHead
    ) {}

    public record SettlementCalc(
            int advanceCount,
            int returnCount,
            int unpricedItemCount,
            BigDecimal totalAdvancesIdr,
            BigDecimal totalGrossReturnsIdr,
            BigDecimal netProfitIdr,
            BigDecimal partnerShareIdr,
            BigDecimal ownerShareIdr,
            BigDecimal netPartnerEntitlementIdr,
            int offspringTotalHead,
            int offspringPartnerHead,
            int offspringOwnerHead
    ) {}

    public static BigDecimal computeAdvanceTotal(BigDecimal quantity, BigDecimal unitValueIdr) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be > 0");
        }
        if (unitValueIdr == null) {
            return null;
        }
        if (unitValueIdr.signum() < 0) {
            throw new IllegalArgumentException("unitValueIdr must be >= 0");
        }
        return quantity.multiply(unitValueIdr).setScale(2, RoundingMode.HALF_UP);
    }

    public static BigDecimal computeBuybackGross(BigDecimal quantity, BigDecimal unitPriceIdr) {
        if (quantity == null || quantity.signum() <= 0) {
            throw new IllegalArgumentException("quantity must be > 0");
        }
        if (unitPriceIdr == null) {
            return null;
        }
        if (unitPriceIdr.signum() < 0) {
            throw new IllegalArgumentException("unitPriceIdr must be >= 0");
        }
        return quantity.multiply(unitPriceIdr).setScale(2, RoundingMode.HALF_UP);
    }

    public static void validateOffspringSplit(int totalHead, int partnerHead, int ownerHead) {
        if (totalHead <= 0) {
            throw new IllegalArgumentException("offspringTotalHead must be > 0");
        }
        if (partnerHead < 0 || ownerHead < 0) {
            throw new IllegalArgumentException("offspring share heads must be >= 0");
        }
        if (partnerHead + ownerHead != totalHead) {
            throw new IllegalArgumentException("offspringPartnerHead + offspringOwnerHead must equal offspringTotalHead");
        }
    }

    public static SettlementCalc computeSettlement(
            String scheme,
            BigDecimal partnerProfitSharePct,
            List<AdvanceLine> advances,
            List<ReturnLine> returns
    ) {
        if (!"inti_plasma".equals(scheme) && !"gaduhan".equals(scheme)) {
            throw new IllegalArgumentException("unsupported scheme: " + scheme);
        }
        if (partnerProfitSharePct != null
                && (partnerProfitSharePct.signum() < 0 || partnerProfitSharePct.compareTo(HUNDRED) > 0)) {
            throw new IllegalArgumentException("partnerProfitSharePct must be between 0 and 100");
        }

        List<AdvanceLine> advList = advances == null ? List.of() : advances;
        List<ReturnLine> retList = returns == null ? List.of() : returns;

        Set<UUID> voidedAdvances = new HashSet<>();
        for (AdvanceLine a : advList) {
            if (a.voidsAdvanceId() != null) {
                voidedAdvances.add(a.voidsAdvanceId());
            }
        }
        List<AdvanceLine> activeAdvances = advList.stream()
                .filter(a -> a.voidsAdvanceId() == null && !voidedAdvances.contains(a.id()))
                .toList();

        Set<UUID> voidedReturns = new HashSet<>();
        for (ReturnLine r : retList) {
            if (r.voidsReturnId() != null) {
                voidedReturns.add(r.voidsReturnId());
            }
        }
        List<ReturnLine> activeReturns = retList.stream()
                .filter(r -> r.voidsReturnId() == null && !voidedReturns.contains(r.id()))
                .toList();

        int unpricedAdvances = 0;
        BigDecimal advSum = ZERO_MONEY;
        for (AdvanceLine a : activeAdvances) {
            if (a.totalValueIdr() == null) {
                unpricedAdvances++;
            } else {
                advSum = advSum.add(a.totalValueIdr());
            }
        }

        int unpricedReturns = 0;
        BigDecimal retSum = ZERO_MONEY;
        int offTotal = 0;
        int offPartner = 0;
        int offOwner = 0;

        String monetaryKind = "inti_plasma".equals(scheme) ? "harvest_buyback" : "profit_split";
        for (ReturnLine r : activeReturns) {
            if ("offspring_split".equals(r.returnKind())) {
                if (r.offspringTotalHead() != null) {
                    int pt = r.offspringPartnerHead() == null ? 0 : r.offspringPartnerHead();
                    int ow = r.offspringOwnerHead() == null ? 0 : r.offspringOwnerHead();
                    offTotal += r.offspringTotalHead();
                    offPartner += pt;
                    offOwner += ow;
                }
            } else if (monetaryKind.equals(r.returnKind())) {
                if (r.grossValueIdr() == null) {
                    unpricedReturns++;
                } else {
                    retSum = retSum.add(r.grossValueIdr());
                }
            }
        }

        int unpricedTotal = unpricedAdvances + unpricedReturns;
        BigDecimal totalAdvances = unpricedAdvances > 0 ? null : advSum.setScale(2, RoundingMode.HALF_UP);
        BigDecimal totalReturns = unpricedReturns > 0 ? null : retSum.setScale(2, RoundingMode.HALF_UP);

        if (unpricedTotal > 0) {
            return new SettlementCalc(
                    activeAdvances.size(),
                    activeReturns.size(),
                    unpricedTotal,
                    totalAdvances,
                    totalReturns,
                    null,
                    null,
                    null,
                    null,
                    offTotal,
                    offPartner,
                    offOwner
            );
        }

        if ("inti_plasma".equals(scheme)) {
            BigDecimal netEntitlement = totalReturns.subtract(totalAdvances).setScale(2, RoundingMode.HALF_UP);
            return new SettlementCalc(
                    activeAdvances.size(),
                    activeReturns.size(),
                    0,
                    totalAdvances,
                    totalReturns,
                    null,
                    null,
                    null,
                    netEntitlement,
                    offTotal,
                    offPartner,
                    offOwner
            );
        }

        // gaduhan / titip ternak
        BigDecimal netProfit = totalReturns.subtract(totalAdvances).setScale(2, RoundingMode.HALF_UP);
        if (partnerProfitSharePct == null) {
            return new SettlementCalc(
                    activeAdvances.size(),
                    activeReturns.size(),
                    0,
                    totalAdvances,
                    totalReturns,
                    netProfit,
                    null,
                    null,
                    null,
                    offTotal,
                    offPartner,
                    offOwner
            );
        }

        BigDecimal partnerShare;
        BigDecimal ownerShare;
        BigDecimal entitlement;
        if (netProfit.signum() > 0) {
            partnerShare = netProfit.multiply(partnerProfitSharePct)
                    .divide(HUNDRED, 2, RoundingMode.HALF_UP);
            ownerShare = netProfit.subtract(partnerShare).setScale(2, RoundingMode.HALF_UP);
            entitlement = partnerShare;
        } else {
            partnerShare = ZERO_MONEY;
            ownerShare = netProfit;
            entitlement = ZERO_MONEY;
        }

        return new SettlementCalc(
                activeAdvances.size(),
                activeReturns.size(),
                0,
                totalAdvances,
                totalReturns,
                netProfit,
                partnerShare,
                ownerShare,
                entitlement,
                offTotal,
                offPartner,
                offOwner
        );
    }
}
