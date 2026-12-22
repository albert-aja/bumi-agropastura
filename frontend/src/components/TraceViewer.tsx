import { useState } from 'react'
import { t, type Locale } from '../i18n'
import type { Json, Snapshot, TraceEntry, TraceStepV2, TraceValue } from '../types/api'

const fmt = (v: unknown, unit: string) => (typeof v === 'number' ? `${v} ${unit}` : '—')

export const isTraceV2 = (e: TraceEntry | TraceStepV2): e is TraceStepV2 => 'outputValue' in e

const num = (v: number | null | undefined, unit: string | null | undefined) =>
  typeof v === 'number' && Number.isFinite(v) ? `${v}${unit ? ` ${unit}` : ''}` : '—'

function InputValue({ name, v }: { name: string; v: TraceValue }) {
  return (
    <div>
      <span className="muted">{name}:</span> {num(v.value, v.unit)}
      {v.source && <span className="badge">{v.source}</span>}
      {v.quality && <span className="badge">{v.quality}</span>}
    </div>
  )
}

function Flags({ flags }: { flags: Json }) {
  const badges: string[] = []
  for (const [k, v] of Object.entries(flags)) {
    if (v === true) badges.push(k)
    else if (typeof v === 'string' && k !== 'stage') badges.push(`${k}: ${v}`)
    else if (Array.isArray(v)) v.forEach((x) => badges.push(String(x)))
  }
  return <div>{badges.map((b) => <span key={b} className="badge flag">{b}</span>)}</div>
}

export default function TraceViewer({ snapshot, locale = 'en' }: { snapshot: Snapshot; locale?: Locale }) {
  const [open, setOpen] = useState<Set<number>>(new Set())
  const o = snapshot.outputs
  const missing = (snapshot.completeness.missing as string[] | undefined) ?? []
  const optionalMissing = (snapshot.completeness.optionalMissing as string[] | undefined) ?? []
  const nonMeasured = (snapshot.completeness.nonMeasured as Record<string, string> | undefined) ?? {}
  const toggle = (n: number) =>
    setOpen((p) => { const x = new Set(p); if (x.has(n)) x.delete(n); else x.add(n); return x })

  return (
    <div className="card">
      <h3 style={{ marginTop: 0 }}>
        {snapshot.snapshotDate}{' '}
        <span className={`badge ${snapshot.acceptanceStatus}`}>{snapshot.acceptanceStatus}</span>
        {snapshot.waterStatus && <span className={`badge ${snapshot.waterStatus}`}>{snapshot.waterStatus}</span>}
        {snapshot.latestAccepted && <span className="badge flag">{t(locale, 'trace.latestAccepted')}</span>}
      </h3>

      {snapshot.acceptanceStatus === 'incomplete' && (
        <div className="warn">
          {t(locale, 'trace.incompleteBannerPrefix')}
          <strong>{missing.join(', ') || t(locale, 'trace.unknown')}</strong>
          {t(locale, 'trace.incompleteBannerSuffix')}
        </div>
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

      <Flags flags={snapshot.activeFlags} />

      <div className="three">
        <div className="metric">{t(locale, 'trace.plannedIrrigation')}<strong>{fmt(snapshot.plannedIrrigationMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.actualIrrigation')}<strong>{fmt(snapshot.actualIrrigationMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.effectiveIrrigation')}<strong>{fmt(snapshot.effectiveIrrigationMm, 'mm')}</strong></div>
      </div>

      <div className="grid">
        <div className="metric">{t(locale, 'trace.opening')}<br /><strong>{fmt(snapshot.openingMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.etc')}<br /><strong>{fmt(o.etcMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.rEff')}<br /><strong>{fmt(o.effectiveRainMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.drainage')}<br /><strong>{fmt(o.drainageMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.advisoryRefill')}<br /><strong>{fmt(o.recommendedIrrigationMm, 'mm')}</strong></div>
        <div className="metric">{t(locale, 'trace.closing')}<br /><strong>{fmt(snapshot.closingMm, 'mm')}</strong></div>
      </div>
      <p className="muted">{t(locale, 'trace.advisoryNote')}</p>

      <h4>{t(locale, 'trace.heading')}</h4>
      {snapshot.trace.map((step) => {
        if (isTraceV2(step)) {
          const note = step.note ?? ''
          const skipped = note.startsWith('skipped')
          const flagsApplied = step.flagsApplied ?? []
          const inputs = step.inputs ?? {}
          return (
            <div key={step.seq} className={`step ${skipped ? 'skipped' : ''}`}>
              <button className="step-head" onClick={() => toggle(step.seq)}>
                {open.has(step.seq) ? '▾' : '▸'} {step.seq}. {step.step}: <strong>{num(step.outputValue, step.unit)}</strong>{' '}
                {note && <span className="muted">— {note}</span>}
              </button>
              {flagsApplied.map((f) => <span key={f} className="badge flag">{f}</span>)}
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
    </div>
  )
}
