import { useState } from 'react'
import { t, type Locale } from '../i18n'
import type { Json, Snapshot, TraceEntry, TraceStepV2, TraceValue } from '../types/api'
import { Badge, KpiCard, Notice } from './ui'
import { formatEnumLabel } from '../lib/format'

const fmt = (v: unknown, unit: string) => (typeof v === 'number' ? `${v} ${unit}` : '—')

export const isTraceV2 = (e: TraceEntry | TraceStepV2): e is TraceStepV2 => 'outputValue' in e

const num = (v: number | null | undefined, unit: string | null | undefined) =>
  typeof v === 'number' && Number.isFinite(v) ? `${v}${unit ? ` ${unit}` : ''}` : '—'

function InputValue({ name, v }: { name: string; v: TraceValue }) {
  return (
    <div>
      <span className="muted">{name}:</span> {num(v.value, v.unit)}
      {v.source && <Badge>{formatEnumLabel(v.source)}</Badge>}
      {v.quality && <Badge>{formatEnumLabel(v.quality)}</Badge>}
    </div>
  )
}

export function Flags({ flags, locale }: { flags: Json; locale: Locale }) {
  const badges: string[] = []
  for (const [k, v] of Object.entries(flags)) {
    if (v === true) badges.push(formatEnumLabel(k, locale))
    else if (typeof v === 'string' && k !== 'stage') badges.push(`${formatEnumLabel(k, locale)}: ${formatEnumLabel(v, locale)}`)
    else if (Array.isArray(v)) v.forEach((x) => badges.push(formatEnumLabel(String(x), locale)))
  }
  return <div>{badges.map((b) => <span key={b} className="badge flag">{b}</span>)}</div>
}

export default function TraceViewer({ snapshot, locale = 'en' }: { snapshot: Snapshot; locale?: Locale }) {
  const o = snapshot.outputs
  const missing = (snapshot.completeness.missing as string[] | undefined) ?? []
  const optionalMissing = (snapshot.completeness.optionalMissing as string[] | undefined) ?? []
  const nonMeasured = (snapshot.completeness.nonMeasured as Record<string, string> | undefined) ?? {}

  return (
    <div className="card">
      <h3 className="mt-0">
        {snapshot.snapshotDate}{' '}
        <Badge tone={snapshot.acceptanceStatus}>{formatEnumLabel(snapshot.acceptanceStatus, locale)}</Badge>
        {snapshot.waterStatus && <Badge tone={snapshot.waterStatus}>{formatEnumLabel(snapshot.waterStatus, locale)}</Badge>}
        {snapshot.latestAccepted && <Badge>{t(locale, 'trace.latestAccepted')}</Badge>}
      </h3>

      {snapshot.acceptanceStatus === 'incomplete' && (
        <Notice tone="warn">
          {t(locale, 'trace.incompleteBannerPrefix')}
          <strong>{missing.join(', ') || t(locale, 'trace.unknown')}</strong>
          {t(locale, 'trace.incompleteBannerSuffix')}
        </Notice>
      )}
      {optionalMissing.length > 0 && (
        <div className="muted">{t(locale, 'trace.optionalMissing', { list: optionalMissing.join(', ') })}</div>
      )}
      {Object.keys(nonMeasured).length > 0 && (
        <div className="muted">
          {t(locale, 'trace.nonMeasured', {
            list: Object.entries(nonMeasured).map(([k, v]) => `${k} (${v})`).join(', '),
          })}
        </div>
      )}

      <Flags flags={snapshot.activeFlags} locale={locale} />

      <div className="three">
        <div className="metric">{t(locale, 'trace.plannedIrrigation')}<strong>{fmt(snapshot.plannedIrrigationMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.actualIrrigation')}<strong>{fmt(snapshot.actualIrrigationMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.effectiveIrrigation')}<strong>{fmt(snapshot.effectiveIrrigationMm, 'mm')}</strong></div>
      </div>

      <div className="kpi-grid">
        {([
          ['trace.opening', snapshot.openingMm], ['trace.etc', o.etcMm], ['trace.rEff', o.effectiveRainMm],
          ['trace.drainage', o.drainageMm], ['trace.advisoryRefill', o.recommendedIrrigationMm], ['trace.closing', snapshot.closingMm],
        ] as [string, unknown][]).map(([key, value]) => <KpiCard key={key} label={t(locale, key)} value={fmt(value, 'mm')} />)}
      </div>
      <p className="muted">{t(locale, 'trace.advisoryNote')}</p>

      <h4>{t(locale, 'trace.heading')}</h4>
      <TraceSteps steps={snapshot.trace} locale={locale} />
    </div>
  )
}

/** The formula steps of a calculation, each expandable to its formula and inputs. */
export function TraceSteps({ steps, locale }: { steps: (TraceEntry | TraceStepV2)[]; locale: Locale }) {
  const [open, setOpen] = useState<Set<number>>(new Set())
  const toggle = (n: number) =>
    setOpen((p) => { const x = new Set(p); if (x.has(n)) x.delete(n); else x.add(n); return x })
  return (
    <>
      {steps.map((step) => {
        if (isTraceV2(step)) {
          const note = step.note ?? ''
          const skipped = note.startsWith('skipped')
          const flagsApplied = step.flagsApplied ?? []
          const inputs = step.inputs ?? {}
          return (
            <div key={step.seq} className={`step ${skipped ? 'skipped' : ''}`}>
              <button className="step-head" onClick={() => toggle(step.seq)}>
                {open.has(step.seq) ? '▾' : '▸'} {step.seq}. {formatEnumLabel(step.step, locale)}: <strong>{num(step.outputValue, step.unit)}</strong>{' '}
                {note && <span className="muted">— {note}</span>}
              </button>
              {flagsApplied.map((f) => <Badge key={f}>{formatEnumLabel(f, locale)}</Badge>)}
              {open.has(step.seq) && (
                <div className="step-body">
                  <div><span className="muted">{t(locale, 'trace.formula')}</span> <code>{step.formula}</code></div>
                  <div className="muted">{t(locale, 'trace.inputs')}</div>
                  {Object.entries(inputs).map(([k, v]) => <InputValue key={k} name={k} v={v} />)}
                </div>
              )}
            </div>
          )
        }
        const skipped = step.note.startsWith('skipped')
        return (
          <div key={step.seq} className={`step ${skipped ? 'skipped' : ''}`}>
            <button className="step-head" onClick={() => toggle(step.seq)}>
              {open.has(step.seq) ? '▾' : '▸'} {step.seq}. {step.step} {step.note && <span className="muted">— {step.note}</span>}
            </button>
            {open.has(step.seq) && (
              <div className="step-body">
                <div><span className="muted">{t(locale, 'trace.formula')}</span> <code>{step.formula}</code></div>
                <div className="muted">{t(locale, 'trace.inputs')}</div><pre>{JSON.stringify(step.inputs, null, 2)}</pre>
                <div className="muted">{t(locale, 'trace.outputs')}</div><pre>{JSON.stringify(step.outputs, null, 2)}</pre>
              </div>
            )}
          </div>
        )
      })}
    </>
  )
}
