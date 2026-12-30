import {
  Bar,
  CartesianGrid,
  ComposedChart,
  Line,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts'
import { t, type Locale } from '../../i18n'
import { fmtFixed, fmtNum } from '../../lib/locale'
import type { BatteryHour, DewPointDiagnostic, ResidualDiagnostic } from '../../types/api'
import { EmptyState } from '../ui'

const MIN_RUNWAY_SAMPLES = 24
const DEFAULT_BIAS_THRESHOLD_MM = 15

function formatHourTick(iso: string | null, locale: Locale): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return '—'
  return d.toLocaleString(locale === 'id' ? 'id-ID' : 'en-GB', {
    day: 'numeric',
    month: 'short',
    hour: '2-digit',
    minute: '2-digit',
  })
}

export function BatteryDischargeChart({
  series,
  vMin,
  runwayDays,
  slopeVPerDay,
  batteryCurrent,
  locale,
}: {
  series: BatteryHour[]
  vMin: number | null
  runwayDays: number | null
  slopeVPerDay: number | null
  batteryCurrent: boolean
  locale: Locale
}) {
  const valid = series.filter((p) => p.volts != null && Number.isFinite(p.volts))
  const insufficient = valid.length < MIN_RUNWAY_SAMPLES || (slopeVPerDay != null && slopeVPerDay >= 0)
  const runwayText =
    batteryCurrent && runwayDays != null && Number.isFinite(runwayDays) && !insufficient
      ? `${runwayDays < 1 ? '<1' : Math.floor(runwayDays)} ${t(locale, 'diagChart.days')}`
      : '—'
  const slopeText =
    batteryCurrent && slopeVPerDay != null && Number.isFinite(slopeVPerDay)
      ? `${fmtFixed(slopeVPerDay, locale, 3)} V/d`
      : '—'
  const vMinText = vMin != null && Number.isFinite(vMin) ? `${fmtFixed(vMin, locale, 2)} V` : '—'

  const data = series.map((p) => ({
    at: p.at,
    volts: p.volts != null && Number.isFinite(p.volts) ? p.volts : null,
  }))

  const values = data.map((d) => d.volts).filter((v): v is number => v != null)
  if (vMin != null && Number.isFinite(vMin)) values.push(vMin)
  const domainMin = values.length > 0 ? Math.floor((Math.min(...values) - 0.1) * 10) / 10 : 'auto'
  const domainMax = values.length > 0 ? Math.ceil((Math.max(...values) + 0.1) * 10) / 10 : 'auto'

  return (
    <div className="space-y-2">
      <div className="flex flex-wrap gap-4 text-xs tabular-nums">
        <div>
          <span className="muted">{t(locale, 'diagChart.runway')}: </span>
          <strong>{runwayText}</strong>
        </div>
        <div>
          <span className="muted">{t(locale, 'diagChart.slope')}: </span>
          <strong>{slopeText}</strong>
        </div>
        <div>
          <span className="muted">{t(locale, 'diagChart.vMin')}: </span>
          <strong>{vMinText}</strong>
        </div>
      </div>
      {insufficient && (
        <p className="muted text-xs">{t(locale, 'diagChart.insufficientSamples', { min: MIN_RUNWAY_SAMPLES })}</p>
      )}
      {valid.length === 0 ? (
        <EmptyState>{t(locale, 'diagChart.noBatteryData')}</EmptyState>
      ) : (
        <ResponsiveContainer width="100%" height={200}>
          <ComposedChart data={data} margin={{ top: 8, right: 12, bottom: 0, left: -12 }}>
            <CartesianGrid stroke="var(--c-line)" vertical={false} />
            <XAxis
              dataKey="at"
              tickFormatter={(v) => formatHourTick(String(v), locale)}
              minTickGap={36}
              tick={{ fontSize: 11, fill: 'var(--c-muted)' }}
            />
            <YAxis
              domain={[domainMin, domainMax]}
              tickFormatter={(v) => `${fmtNum(v, locale)}V`}
              tick={{ fontSize: 11, fill: 'var(--c-muted)' }}
            />
            <Tooltip
              labelFormatter={(v) => formatHourTick(String(v), locale)}
              formatter={(v) => (v == null ? '—' : `${fmtFixed(Number(v), locale, 2)} V`)}
            />
            {vMin != null && Number.isFinite(vMin) && (
              <ReferenceLine
                y={vMin}
                stroke="var(--c-bad)"
                strokeDasharray="4 4"
                label={{ value: `V_min ${fmtFixed(vMin, locale, 2)}V`, position: 'insideTopRight', fill: 'var(--c-bad)', fontSize: 10 }}
              />
            )}
            <Line
              dataKey="volts"
              name={t(locale, 'devices.colBattery')}
              stroke="var(--c-brand)"
              strokeWidth={2}
              dot={valid.length === 1}
              connectNulls={false}
              isAnimationActive={false}
            />
          </ComposedChart>
        </ResponsiveContainer>
      )}
    </div>
  )
}

export function CondensationRiskChart({
  data,
  locale,
}: {
  data: DewPointDiagnostic
  locale: Locale
}) {
  const margin = data.marginC != null && Number.isFinite(data.marginC) ? data.marginC : 1.0
  const chartRows = data.hours.map((h) => ({
    hourStart: h.hourStart,
    minTempC: h.minTempC != null && Number.isFinite(h.minTempC) ? h.minTempC : null,
    dewPointC: h.dewPointC != null && Number.isFinite(h.dewPointC) ? h.dewPointC : null,
    riskTemp: h.risk === true && h.minTempC != null && Number.isFinite(h.minTempC) ? h.minTempC : null,
    depressionC: h.depressionC,
  }))
  const hasPoints = chartRows.some((r) => r.minTempC != null || r.dewPointC != null)

  return (
    <div id="diag-dewpoint" className="space-y-2 py-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <strong className="text-sm">{t(locale, 'diagChart.condensationTitle')}</strong>
        <div className="flex flex-wrap gap-3 text-xs tabular-nums">
          <span>
            <span className="muted">{t(locale, 'diagChart.riskHours')}: </span>
            <strong>{data.riskHours != null ? data.riskHours : '—'}</strong>
          </span>
          <span>
            <span className="muted">{t(locale, 'diagChart.minDepression')}: </span>
            <strong>
              {data.minDepressionC != null && Number.isFinite(data.minDepressionC)
                ? `${fmtFixed(data.minDepressionC, locale, 2)} °C`
                : '—'}
            </strong>
          </span>
          <span>
            <span className="muted">{t(locale, 'diagChart.margin')}: </span>
            <strong>{fmtFixed(margin, locale, 1)} °C</strong>
          </span>
        </div>
      </div>
      <p className="muted text-xs">{t(locale, 'diagChart.condensationNote', { margin: fmtFixed(margin, locale, 1) })}</p>
      {!hasPoints ? (
        <EmptyState>{t(locale, 'diagChart.noDewPointData')}</EmptyState>
      ) : (
        <ResponsiveContainer width="100%" height={200}>
          <ComposedChart data={chartRows} margin={{ top: 8, right: 12, bottom: 0, left: -12 }}>
            <CartesianGrid stroke="var(--c-line)" vertical={false} />
            <XAxis
              dataKey="hourStart"
              tickFormatter={(v) => formatHourTick(String(v), locale)}
              minTickGap={36}
              tick={{ fontSize: 11, fill: 'var(--c-muted)' }}
            />
            <YAxis
              tickFormatter={(v) => `${fmtNum(v, locale)}°`}
              tick={{ fontSize: 11, fill: 'var(--c-muted)' }}
              domain={['auto', 'auto']}
            />
            <Tooltip
              labelFormatter={(v) => formatHourTick(String(v), locale)}
              formatter={(v) => (v == null ? '—' : `${fmtFixed(Number(v), locale, 2)} °C`)}
            />
            <Line
              dataKey="minTempC"
              name={t(locale, 'diagChart.tMin')}
              stroke="var(--c-warn)"
              strokeWidth={2}
              dot={false}
              connectNulls={false}
              isAnimationActive={false}
            />
            <Line
              dataKey="dewPointC"
              name={t(locale, 'diagChart.dewPoint')}
              stroke="var(--c-water)"
              strokeWidth={2}
              strokeDasharray="4 4"
              dot={false}
              connectNulls={false}
              isAnimationActive={false}
            />
            <Line
              dataKey="riskTemp"
              name={t(locale, 'diagChart.riskPoint')}
              stroke="none"
              dot={{ r: 4, fill: 'var(--c-bad)', stroke: 'var(--c-bad)' }}
              activeDot={{ r: 5 }}
              connectNulls={false}
              isAnimationActive={false}
            />
          </ComposedChart>
        </ResponsiveContainer>
      )}
    </div>
  )
}

export function ProbeBiasChart({
  data,
  locale,
}: {
  data: ResidualDiagnostic
  locale: Locale
}) {
  const chartRows = data.days.map((d) => ({
    date: d.date,
    measuredMm: d.measuredMm != null && Number.isFinite(d.measuredMm) ? d.measuredMm : null,
    predictedMm: d.predictedMm != null && Number.isFinite(d.predictedMm) ? d.predictedMm : null,
    residualMm: d.residualMm != null && Number.isFinite(d.residualMm) ? d.residualMm : null,
  }))
  const hasPoints = chartRows.some((r) => r.measuredMm != null || r.predictedMm != null)

  return (
    <div id="diag-residual" className="space-y-2 py-2">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <strong className="text-sm">{t(locale, 'diagChart.residualTitle')}</strong>
        <div className="flex flex-wrap gap-3 text-xs tabular-nums">
          <span>
            <span className="muted">{t(locale, 'diagChart.bias')}: </span>
            <strong>
              {data.biasMm != null && Number.isFinite(data.biasMm)
                ? `${fmtFixed(data.biasMm, locale, 2)} mm`
                : '—'}
            </strong>
          </span>
          <span>
            <span className="muted">{t(locale, 'diagChart.noise')}: </span>
            <strong>
              {data.noiseMm != null && Number.isFinite(data.noiseMm)
                ? `${fmtFixed(data.noiseMm, locale, 2)} mm`
                : '—'}
            </strong>
          </span>
          <span>
            <span className="muted">{t(locale, 'diagChart.pairedDays')}: </span>
            <strong>
              {data.pairedDays != null
                ? `${data.pairedDays}${data.windowDays != null ? ` / ${data.windowDays}` : ''}`
                : '—'}
            </strong>
          </span>
        </div>
      </div>
      {!hasPoints ? (
        <EmptyState>{t(locale, 'diagChart.noResidualData')}</EmptyState>
      ) : (
        <div className="space-y-2">
          <ResponsiveContainer width="100%" height={180}>
            <ComposedChart data={chartRows} margin={{ top: 8, right: 12, bottom: 0, left: -12 }}>
              <CartesianGrid stroke="var(--c-line)" vertical={false} />
              <XAxis dataKey="date" minTickGap={24} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} />
              <YAxis tickFormatter={(v) => `${fmtNum(v, locale)}`} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} />
              <Tooltip formatter={(v) => (v == null ? '—' : `${fmtFixed(Number(v), locale, 2)} mm`)} />
              <Line
                dataKey="measuredMm"
                name={t(locale, 'diagChart.measuredMm')}
                stroke="var(--c-water)"
                strokeWidth={2}
                dot={false}
                connectNulls={false}
                isAnimationActive={false}
              />
              <Line
                dataKey="predictedMm"
                name={t(locale, 'diagChart.predictedMm')}
                stroke="var(--c-brand)"
                strokeWidth={2}
                strokeDasharray="4 4"
                dot={false}
                connectNulls={false}
                isAnimationActive={false}
              />
            </ComposedChart>
          </ResponsiveContainer>
          <ResponsiveContainer width="100%" height={130}>
            <ComposedChart data={chartRows} margin={{ top: 4, right: 12, bottom: 0, left: -12 }}>
              <CartesianGrid stroke="var(--c-line)" vertical={false} />
              <XAxis dataKey="date" minTickGap={24} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} />
              <YAxis tickFormatter={(v) => `${fmtNum(v, locale)}`} tick={{ fontSize: 11, fill: 'var(--c-muted)' }} />
              <Tooltip formatter={(v) => (v == null ? '—' : `${fmtFixed(Number(v), locale, 2)} mm`)} />
              <ReferenceLine y={0} stroke="var(--c-muted)" />
              <ReferenceLine
                y={DEFAULT_BIAS_THRESHOLD_MM}
                stroke="var(--c-bad)"
                strokeDasharray="4 4"
                label={{ value: `+${DEFAULT_BIAS_THRESHOLD_MM} mm`, position: 'insideTopRight', fill: 'var(--c-bad)', fontSize: 10 }}
              />
              <ReferenceLine
                y={-DEFAULT_BIAS_THRESHOLD_MM}
                stroke="var(--c-bad)"
                strokeDasharray="4 4"
                label={{ value: `−${DEFAULT_BIAS_THRESHOLD_MM} mm`, position: 'insideBottomRight', fill: 'var(--c-bad)', fontSize: 10 }}
              />
              <Bar
                dataKey="residualMm"
                name={t(locale, 'diagChart.residualMm')}
                fill="var(--c-warn)"
                isAnimationActive={false}
              />
            </ComposedChart>
          </ResponsiveContainer>
        </div>
      )}
    </div>
  )
}
