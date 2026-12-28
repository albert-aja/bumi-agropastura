import { useState } from 'react'
import { t, type Locale } from '../i18n'
import { fmtNum } from '../lib/locale'
import type {
  CarcassAnalysis,
  ColdHeatLoadAnalysis,
  ColdProductProfile,
  ColdRoomSpec,
  ColdRoomSummary,
  ColdStorageAnalysis,
  ColdUnitCostAnalysis,
} from '../types/api'
import { CarcassYieldBody } from './ColdChainLotsCard'
import { Traceable } from './TraceDrawer'
import { Badge, Card, SectionHeader } from './ui'

export type ColdChainTab = 'lots' | 'physics' | 'specs'

export interface ColdChainPanelProps {
  farmId: string
  locale: Locale
  initialTab?: ColdChainTab
  carcass?: CarcassAnalysis | null
  rooms?: ColdRoomSummary[]
  heatLoad?: ColdHeatLoadAnalysis | null
  storage?: ColdStorageAnalysis | null
  unitCost?: ColdUnitCostAnalysis | null
  specs?: ColdRoomSpec[]
  productProfiles?: ColdProductProfile[]
}

const WARN_FLAGS = new Set([
  'AMBIENT_ESTIMATED',
  'DEFROST_CYCLE_NORMAL',
  'HOLD_AGING_WARN',
  'COLD_ROOM_EMPTY',
])

export function ColdChainPanel({
  farmId,
  locale,
  initialTab = 'physics',
  carcass,
  rooms = [],
  heatLoad,
  storage,
  unitCost,
  specs = [],
  productProfiles = [],
}: ColdChainPanelProps) {
  const [tab, setTab] = useState<ColdChainTab>(initialTab)

  const fmtUnit = (v: number | null | undefined, unit: string) =>
    v == null ? '—' : `${fmtNum(v, locale)} ${unit}`

  const flagTone = (f: string) => (WARN_FLAGS.has(f) ? 'warn' : 'bad')

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <SectionHeader title={t(locale, 'cold.panel.title')} />
        <div className="flex flex-wrap gap-2" role="tablist">
          {(['lots', 'physics', 'specs'] as const).map((k) => (
            <button
              key={k}
              type="button"
              role="tab"
              aria-selected={tab === k}
              className={`px-3 py-1.5 rounded text-sm border ${tab === k ? 'font-semibold' : 'opacity-80'}`}
              onClick={() => setTab(k)}
            >
              {t(locale, `cold.tab.${k}`)}
            </button>
          ))}
        </div>
      </div>

      {tab === 'lots' && (
        carcass
          ? <CarcassYieldBody farmId={farmId} analysis={carcass} locale={locale} />
          : <Card><div className="text-sm opacity-80">{t(locale, 'cold.empty')}</div></Card>
      )}

      {tab === 'physics' && (
        <div className="space-y-4">
          {rooms.length === 0 && !heatLoad && !storage && (
            <Card><div className="text-sm opacity-80">{t(locale, 'cold.room.empty')}</div></Card>
          )}

          {heatLoad && (
            <Card>
              <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
                <SectionHeader title={t(locale, 'cold.qDaily')} />
                <div className="flex flex-wrap gap-1">
                  {heatLoad.placeholder && <Badge tone="warn">{t(locale, 'cold.spec.placeholder')}</Badge>}
                  {heatLoad.flags.map((f) => <Badge key={f} tone={flagTone(f)}>{t(locale, `cold.flag.${f}`)}</Badge>)}
                </div>
              </div>
              {heatLoad.incomplete ? <Badge tone="warn">{t(locale, 'cold.incomplete')}</Badge> : (
                <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.qTrans')}</div>
                    <div>{fmtUnit(heatLoad.qTransW, 'W')}</div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.qInf')}</div>
                    <div>{fmtUnit(heatLoad.qInfW, 'W')}</div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.qEquip')}</div>
                    <div>{fmtUnit(heatLoad.qEquipW, 'W')}</div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.qProductDay')}</div>
                    <div>{fmtUnit(heatLoad.qProductDayKwh, 'kWh')}</div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.requiredW')}</div>
                    <div className="font-semibold">
                      <Traceable farmId={farmId} runId={heatLoad.runId} locale={locale}>
                        {fmtUnit(heatLoad.requiredCapacityW, 'W')}
                      </Traceable>
                    </div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.peakW')}</div>
                    <div>{fmtUnit(heatLoad.peakPulldownW, 'W')}</div>
                  </div>
                </div>
              )}
            </Card>
          )}

          {storage && (
            <Card>
              <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
                <SectionHeader title={t(locale, 'cold.mkt')} />
                <div className="flex flex-wrap gap-1">
                  {storage.flags.map((f) => <Badge key={f} tone={flagTone(f)}>{t(locale, `cold.flag.${f}`)}</Badge>)}
                </div>
              </div>
              <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5">
                <div>
                  <div className="kpi-label">{t(locale, 'cold.mkt')}</div>
                  <div className="font-semibold">
                    <Traceable farmId={farmId} runId={storage.runId} locale={locale}>
                      {fmtUnit(storage.mktC, '°C')}
                    </Traceable>
                  </div>
                </div>
                <div>
                  <div className="kpi-label">{t(locale, 'cold.defrostHours')}</div>
                  <div>{fmtUnit(storage.defrostExcursionHours, 'h')}</div>
                </div>
                <div>
                  <div className="kpi-label">{t(locale, 'cold.nonDefrostHours')}</div>
                  <div>{fmtUnit(storage.nonDefrostExcursionHours, 'h')}</div>
                </div>
                <div>
                  <div className="kpi-label">{t(locale, 'cold.doorOpen')}</div>
                  <div>{fmtUnit(storage.doorOpenTotalMin, 'min')}</div>
                </div>
                <div>
                  <div className="kpi-label">{t(locale, 'cold.shrinkToday')}</div>
                  <div>{fmtUnit(storage.totalShrinkKg, 'kg')}</div>
                </div>
              </div>
            </Card>
          )}

          {unitCost && (
            <Card>
              <div className="flex flex-wrap items-start justify-between gap-2 mb-3">
                <SectionHeader title={t(locale, 'cold.dailyCost')} />
                <div className="flex flex-wrap gap-1">
                  {unitCost.flags.map((f) => <Badge key={f} tone={flagTone(f)}>{t(locale, `cold.flag.${f}`)}</Badge>)}
                </div>
              </div>
              {unitCost.incomplete ? <Badge tone="warn">{t(locale, 'cold.incomplete')}</Badge> : (
                <div className="grid grid-cols-2 gap-3 sm:grid-cols-3">
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.dailyCost')}</div>
                    <div className="font-semibold">
                      <Traceable farmId={farmId} runId={unitCost.runId} locale={locale}>
                        {unitCost.totalDailyCost == null ? '—' : `${fmtNum(unitCost.totalDailyCost, locale)} ${unitCost.currency}`}
                      </Traceable>
                    </div>
                  </div>
                  <div>
                    <div className="kpi-label">{t(locale, 'cold.costPerKgDay')}</div>
                    <div>
                      {unitCost.avgCostPerKgDay == null ? '—' : `${fmtNum(unitCost.avgCostPerKgDay, locale)} ${unitCost.currency}`}
                    </div>
                  </div>
                </div>
              )}
            </Card>
          )}
        </div>
      )}

      {tab === 'specs' && (
        <div className="space-y-4">
          {specs.map((s) => (
            <Card key={s.id}>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="font-medium">{`v${s.version} · ${s.effectiveFrom}`}</div>
                {s.placeholder && <Badge tone="warn">{t(locale, 'cold.spec.placeholder')}</Badge>}
              </div>
              <div className="text-sm opacity-80 mt-1">
                {`${fmtNum(s.volumeM3, locale)} m³ · ${fmtNum(s.designTempC, locale)} °C`}
              </div>
            </Card>
          ))}
          {productProfiles.map((p) => (
            <Card key={p.versionId}>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="font-medium">{`${p.name} (${p.code})`}</div>
                {p.placeholder && <Badge tone="warn">{t(locale, 'cold.placeholder')}</Badge>}
              </div>
            </Card>
          ))}
        </div>
      )}
    </div>
  )
}
