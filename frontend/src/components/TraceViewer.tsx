import { useState } from 'react'
import type { Json, Snapshot } from '../types/api'

const fmt = (v: unknown, unit: string) => (typeof v === 'number' ? `${v} ${unit}` : '—')

function Flags({ flags }: { flags: Json }) {
  const badges: string[] = []
  for (const [k, v] of Object.entries(flags)) {
    if (v === true) badges.push(k)
    else if (typeof v === 'string' && k !== 'stage') badges.push(`${k}: ${v}`)
    else if (Array.isArray(v)) v.forEach((x) => badges.push(String(x)))
  }
  return <div>{badges.map((b) => <span key={b} className="badge flag">{b}</span>)}</div>
}

export default function TraceViewer({ snapshot }: { snapshot: Snapshot }) {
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
        {snapshot.latestAccepted && <span className="badge flag">latest accepted</span>}
      </h3>

      {snapshot.acceptanceStatus === 'incomplete' && (
        <div className="warn">
          Not calculated — missing: <strong>{missing.join(', ') || 'unknown'}</strong>. No closing storage was
          produced and the previous accepted snapshot is still the reference.
        </div>
      )}
      {optionalMissing.length > 0 && <div className="muted">Optional input missing (check skipped): {optionalMissing.join(', ')}</div>}
      {Object.keys(nonMeasured).length > 0 && (
        <div className="muted">Not measured: {Object.entries(nonMeasured).map(([k, v]) => `${k} (${v})`).join(', ')}</div>
      )}

      <Flags flags={snapshot.activeFlags} />

      <div className="three">
        <div className="metric">Planned irrigation<strong>{fmt(snapshot.plannedIrrigationMm, 'mm')}</strong></div>
        <div className="metric">Actual irrigation<strong>{fmt(snapshot.actualIrrigationMm, 'mm')}</strong></div>
        <div className="metric">Effective irrigation<strong>{fmt(snapshot.effectiveIrrigationMm, 'mm')}</strong></div>
      </div>

      <div className="grid">
        <div className="metric">Opening<br /><strong>{fmt(snapshot.openingMm, 'mm')}</strong></div>
        <div className="metric">ETc<br /><strong>{fmt(o.etcMm, 'mm')}</strong></div>
        <div className="metric">R_eff<br /><strong>{fmt(o.effectiveRainMm, 'mm')}</strong></div>
        <div className="metric">Drainage<br /><strong>{fmt(o.drainageMm, 'mm')}</strong></div>
        <div className="metric">Advisory refill<br /><strong>{fmt(o.recommendedIrrigationMm, 'mm')}</strong></div>
        <div className="metric">Closing<br /><strong>{fmt(snapshot.closingMm, 'mm')}</strong></div>
      </div>
      <p className="muted">Recommendations are advisory only; nothing here controls pumps or valves.</p>

      <h4>Calculation trace</h4>
      {snapshot.trace.map((t) => {
        const skipped = t.note.startsWith('skipped')
        return (
          <div key={t.seq} className={`step ${skipped ? 'skipped' : ''}`}>
            <button className="step-head" onClick={() => toggle(t.seq)}>
              {open.has(t.seq) ? '▾' : '▸'} {t.seq}. {t.step} {t.note && <span className="muted">— {t.note}</span>}
            </button>
            {open.has(t.seq) && (
              <div className="step-body">
                <div><span className="muted">Formula:</span> <code>{t.formula}</code></div>
                <div className="muted">Inputs</div><pre>{JSON.stringify(t.inputs, null, 2)}</pre>
                <div className="muted">Outputs</div><pre>{JSON.stringify(t.outputs, null, 2)}</pre>
              </div>
            )}
          </div>
        )
      })}
    </div>
  )
}
