import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { BackupPowerView } from './BackupPowerPanel'
import type { BackupPowerOverview } from '../types/api'

const sampleOverview: BackupPowerOverview = {
  asOfDate: '2026-12-31',
  generatorCount: 2,
  readyCount: 1,
  warningCount: 0,
  criticalCount: 1,
  retiredCount: 0,
  unlinkedCriticalAssetCount: 1,
  unlinkedTotalAssetCount: 1,
  generators: [
    {
      equipmentId: 'g-1',
      code: 'GEN-01',
      name: 'Main Genset',
      location: 'Power house',
      equipmentStatus: 'operational',
      engineHours: 410,
      currentSpec: {
        id: 's-1',
        effectiveFrom: '2026-01-01',
        ratedKva: 60,
        ratedKw: 48,
        fuelConsumptionLPerHr: 12.5,
        dayTankCapacityL: 120,
        fuelItemId: 'fi-1',
        fuelItemCode: 'FUEL-SOLAR',
        fuelItemName: 'Diesel',
        fuelItemUomCode: 'L',
        fuelTankId: null,
        fuelTankCode: null,
        fuelTankName: null,
        targetRuntimeHours: 24,
        drillIntervalDays: 30,
        notes: null,
        createdAt: '2026-01-01T00:00:00Z',
      },
      fuelSource: 'inventory',
      fuelSourceIssue: null,
      inventoryFuelAvailableL: 480,
      tankFuelEstimatedL: null,
      tankReadingAt: null,
      effectiveFuelL: 480,
      standaloneRuntimeHours: 38.4,
      sharedPoolRuntimeHours: 26.7,
      sharedFuelGeneratorCount: 2,
      sharedPoolIncomplete: false,
      fuelStatus: 'ok',
      linkedAssets: [
        {
          id: 'l-1',
          generatorEquipmentId: 'g-1',
          assetType: 'cold_room',
          assetId: 'cr-1',
          assetCode: 'CR-1',
          assetName: 'Milk cold room',
          assetSubtype: 'cold_room',
          backupRole: 'primary',
          estimatedLoadKw: 14.5,
          referenceLoadKw: null,
          effectiveLoadKw: 14.5,
          transferPriority: 1,
          notes: null,
          linkedAt: '2026-01-01T00:00:00Z',
        },
      ],
      knownConnectedLoadKw: 14.5,
      totalConnectedLoadKw: 14.5,
      loadSumIncomplete: false,
      loadUtilizationPct: 30.2,
      overloadWarning: false,
      lastDrill: {
        id: 'd-1',
        generatorEquipmentId: 'g-1',
        generatorCode: 'GEN-01',
        generatorName: 'Main Genset',
        drillAt: '2026-12-20T08:00:00Z',
        outcome: 'pass',
        transferTimeSec: 42,
        durationMin: 30,
        loadTestedKw: 14.5,
        fuelLevelBeforeL: 110,
        fuelLevelAfterL: 103.5,
        testedAssets: [{ assetType: 'cold_room', assetId: 'cr-1', code: 'CR-1', name: 'Milk cold room' }],
        issuesFound: null,
        notes: null,
        recordedBy: 'u-1',
        createdAt: '2026-12-20T08:00:00Z',
      },
      daysSinceLastDrill: 11,
      daysUntilDrillDue: 19,
      drillStatus: 'ok',
      readinessStatus: 'ready',
    },
    {
      equipmentId: 'g-2',
      code: 'GEN-02',
      name: 'Pond Genset',
      location: null,
      equipmentStatus: 'operational',
      engineHours: 100,
      currentSpec: null,
      fuelSource: 'none',
      fuelSourceIssue: null,
      inventoryFuelAvailableL: null,
      tankFuelEstimatedL: null,
      tankReadingAt: null,
      effectiveFuelL: null,
      standaloneRuntimeHours: null,
      sharedPoolRuntimeHours: null,
      sharedFuelGeneratorCount: 0,
      sharedPoolIncomplete: false,
      fuelStatus: 'incomplete',
      linkedAssets: [
        {
          id: 'l-2',
          generatorEquipmentId: 'g-2',
          assetType: 'water_unit',
          assetId: 'wu-1',
          assetCode: 'RAS-1',
          assetName: 'RAS Tank 1',
          assetSubtype: 'ras_tank',
          backupRole: 'primary',
          estimatedLoadKw: 30,
          referenceLoadKw: null,
          effectiveLoadKw: 30,
          transferPriority: 1,
          notes: null,
          linkedAt: '2026-01-01T00:00:00Z',
        },
      ],
      knownConnectedLoadKw: 30,
      totalConnectedLoadKw: 30,
      loadSumIncomplete: false,
      loadUtilizationPct: 120,
      overloadWarning: true,
      lastDrill: null,
      daysSinceLastDrill: null,
      daysUntilDrillDue: null,
      drillStatus: 'never_drilled',
      readinessStatus: 'critical',
    },
  ],
  linkableAssets: [
    {
      assetType: 'pump',
      assetId: 'p-2',
      code: 'P-2',
      name: 'Pump 2',
      subtype: 'pump',
      criticalPriority: true,
      referenceLoadKw: 5.5,
      linked: false,
    },
  ],
  fuelItems: [],
  fuelTanks: [],
  recentDrills: [],
}

describe('BackupPowerView', () => {
  it('renders EN and ID with advisory notice, runtime math, overload warning, missing dashes, and unlinked assets', () => {
    const enHtml = renderToStaticMarkup(
      <BackupPowerView overview={sampleOverview} locale="en" canManage={true} />,
    )
    expect(enHtml).toContain('Record-only readiness tracker')
    expect(enHtml).toContain('GEN-01 · Main Genset')
    expect(enHtml).toContain('38.4 h')
    expect(enHtml).toContain('26.7 h')
    expect(enHtml).toContain('Connected load exceeds rated kW capacity.')
    expect(enHtml).toContain('P-2 · Pump 2')
    expect(enHtml).toContain('—')
    expect(enHtml).toContain('Configure specs')
    expect(enHtml).toContain('Unlink')

    const idHtml = renderToStaticMarkup(
      <BackupPowerView overview={sampleOverview} locale="id" canManage={true} />,
    )
    expect(idHtml).toContain('Pencatatan kesiapan saja')
    expect(idHtml).toContain('Aset belum tertaut')
    expect(idHtml).toContain('Atur spesifikasi')
  })

  it('hides supervisor-only spec, link, and unlink actions from field operators', () => {
    const html = renderToStaticMarkup(
      <BackupPowerView overview={sampleOverview} locale="en" canManage={false} />,
    )
    expect(html).toContain('Log drill')
    expect(html).not.toContain('Configure specs')
    expect(html).not.toContain('Link asset')
    expect(html).not.toContain('Unlink</button>')
  })
})
