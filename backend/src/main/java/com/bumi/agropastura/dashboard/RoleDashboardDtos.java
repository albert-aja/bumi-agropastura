package com.bumi.agropastura.dashboard;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Read-only DTOs for role-based Owner, Manager, and Supervisor dashboards (including pen heat stress). */
public final class RoleDashboardDtos {
    private RoleDashboardDtos() {}

    public record PenHeatCardDto(
            UUID penId,
            String penCode,
            String penName,
            LocalDate calcDate,
            String thiStatus,
            Double maxThi,
            Double meanThi,
            Integer hoursMild,
            Integer hoursCritical,
            Integer totalHeads,
            Double stockingUtilization,
            boolean heatAlertActive
    ) {}

    public record WorkOrderBriefDto(
            UUID id,
            String title,
            String priority,
            String status,
            LocalDate dueDate,
            String zoneCode
    ) {}

    public record SupervisorDashboardDto(
            UUID farmId,
            LocalDate date,
            int activeWorkers,
            int presentToday,
            int halfDayToday,
            int absentToday,
            int leaveToday,
            int openWorkOrders,
            int overdueWorkOrders,
            int highPriorityWorkOrders,
            List<WorkOrderBriefDto> upcomingWorkOrders,
            int lotsLast7d,
            int quarantinedLots,
            int downEquipmentCount,
            int activeReservationsCount,
            int openQuarantineHolds,
            int criticalAlerts,
            int warningAlerts,
            int infoAlerts,
            List<PenHeatCardDto> penHeat
    ) {}

    public record ManagerFinanceBlockDto(
            boolean enabled,
            String currency,
            BigDecimal totalIncomeIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            BigDecimal marginPct,
            boolean incomplete,
            List<String> missingReasons,
            int activeBudgets,
            int overBudgetCount,
            int incompleteBudgets
    ) {}

    public record ManagerDashboardDto(
            UUID farmId,
            LocalDate from,
            LocalDate to,
            ManagerFinanceBlockDto finance,
            int lotsInPeriod,
            BigDecimal lotsWeightKg,
            int quarantinedLots,
            int activeWorkers,
            int attendanceEntries,
            int incompleteWorkerRates,
            int equipmentUnits,
            int breakdownsInPeriod,
            int unpricedEquipmentLogs,
            int openWorkOrders,
            int overdueWorkOrders,
            int openQuarantineHolds,
            int criticalAlerts,
            int warningAlerts,
            List<PenHeatCardDto> penHeat
    ) {}

    public record OwnerFarmRowDto(
            UUID farmId,
            String farmCode,
            String farmName,
            int lotsInPeriod,
            BigDecimal lotsWeightKg,
            int quarantinedLots,
            BigDecimal totalIncomeIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            boolean incomplete,
            List<String> missingReasons,
            int overBudgetCount,
            int criticalAlerts,
            int heatStressPens
    ) {}

    public record OwnerDashboardDto(
            UUID organizationId,
            LocalDate from,
            LocalDate to,
            String currency,
            int farmCount,
            int totalLotsInPeriod,
            BigDecimal totalWeightKg,
            int totalQuarantinedLots,
            BigDecimal totalIncomeIdr,
            BigDecimal knownTotalCostIdr,
            BigDecimal totalCostIdr,
            BigDecimal marginIdr,
            boolean incomplete,
            int totalOverBudgetCount,
            int totalCriticalAlerts,
            int totalHeatStressPens,
            List<OwnerFarmRowDto> farms
    ) {}
}
