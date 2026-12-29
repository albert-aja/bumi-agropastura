import { renderToStaticMarkup } from 'react-dom/server'
import { describe, expect, it } from 'vitest'
import { RoleDashboardView } from './RoleDashboardSection'
import type { ManagerDashboard, OwnerDashboard, PenHeatCard, SupervisorDashboard } from '../types/api'

const penHeat: PenHeatCard[] = [{
  penId: 'p1', penCode: 'PEN-A', penName: 'North Barn', calcDate: '2026-12-26',
  thiStatus: 'accepted', maxThi: 81.2, meanThi: 75.4, hoursMild: 4, hoursCritical: 1,
  totalHeads: 24, stockingUtilization: 0.92, heatAlertActive: true,
}]

const ownerIncomplete: OwnerDashboard = {
  organizationId: 'o1', from: '2026-12-01', to: '2026-12-26', currency: 'IDR',
  farmCount: 2, totalLotsInPeriod: 8, totalWeightKg: 1200, totalQuarantinedLots: 1,
  totalIncomeIdr: 5000000, knownTotalCostIdr: 2000000, totalCostIdr: null, marginIdr: null,
  incomplete: true, totalOverBudgetCount: 1, totalCriticalAlerts: 2, totalHeatStressPens: 1,
  farms: [{
    farmId: 'f1', farmCode: 'F1', farmName: 'Estate Alpha', lotsInPeriod: 8, lotsWeightKg: 1200,
    quarantinedLots: 1, totalIncomeIdr: 5000000, knownTotalCostIdr: 2000000, totalCostIdr: null, marginIdr: null,
    incomplete: true, missingReasons: ['unpriced_equipment_logs'], overBudgetCount: 1, criticalAlerts: 2, heatStressPens: 1,
  }],
}

const managerDash: ManagerDashboard = {
  farmId: 'f1', from: '2026-12-01', to: '2026-12-26',
  finance: {
    enabled: true, currency: 'IDR', totalIncomeIdr: 5000000, knownTotalCostIdr: 3000000,
    totalCostIdr: 3000000, marginIdr: 2000000, marginPct: 40, incomplete: false,
    missingReasons: [], activeBudgets: 2, overBudgetCount: 1, incompleteBudgets: 0,
  },
  lotsInPeriod: 6, lotsWeightKg: 950, quarantinedLots: 0,
  activeWorkers: 12, attendanceEntries: 120, incompleteWorkerRates: 0,
  equipmentUnits: 5, breakdownsInPeriod: 1, unpricedEquipmentLogs: 0,
  openWorkOrders: 4, overdueWorkOrders: 1, openQuarantineHolds: 0,
  criticalAlerts: 1, warningAlerts: 2, penHeat,
}

const supervisorDash: SupervisorDashboard = {
  farmId: 'f1', date: '2026-12-26',
  activeWorkers: 10, presentToday: 8, halfDayToday: 1, absentToday: 1, leaveToday: 0,
  openWorkOrders: 3, overdueWorkOrders: 1, highPriorityWorkOrders: 1,
  upcomingWorkOrders: [{ id: 'w1', title: 'Inspect drip lines', priority: 'high', status: 'assigned', dueDate: '2026-12-25', zoneCode: 'Z1' }],
  lotsLast7d: 4, quarantinedLots: 0, downEquipmentCount: 1, activeReservationsCount: 2, openQuarantineHolds: 0,
  criticalAlerts: 1, warningAlerts: 1, infoAlerts: 0, penHeat,
  machineMaintenancePrompts: [], lowStockItems: [],
}

describe('RoleDashboardView', () => {
  it('renders Owner org rollup with incomplete margin warning', () => {
    const html = renderToStaticMarkup(
      <RoleDashboardView locale="en" tab="owner" owner={ownerIncomplete} manager={null} supervisor={null} />,
    )
    expect(html).toContain('Estate Alpha')
    expect(html).toContain('Incomplete')
  })

  it('renders Manager dashboard with pen heat stress card', () => {
    const html = renderToStaticMarkup(
      <RoleDashboardView locale="en" tab="manager" owner={null} manager={managerDash} supervisor={null} />,
    )
    expect(html).toContain('2,000,000')
    expect(html).toContain('PEN-A')
    expect(html).toContain('Heat alert')
  })

  it('renders Supervisor view in Indonesian with zero money figures', () => {
    const html = renderToStaticMarkup(
      <RoleDashboardView locale="id" tab="supervisor" owner={null} manager={null} supervisor={supervisorDash} />,
    )
    expect(html).toContain('Inspect drip lines')
    expect(html).toContain('Peringatan panas')
    expect(html).not.toContain('IDR')
  })
})
