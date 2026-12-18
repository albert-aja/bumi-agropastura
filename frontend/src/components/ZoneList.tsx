import type { ZoneSummary } from '../types/api'

export default function ZoneList({ zones, selectedId, onSelect }: {
  zones: ZoneSummary[]
  selectedId: string | null
  onSelect: (id: string) => void
}) {
  return (
    <div>
      <h3 className="pane-title">Zones</h3>
      {zones.length === 0 && <p className="muted" style={{ padding: 14 }}>No zones visible to you.</p>}
      {zones.map((z) => (
        <div key={z.id} className={`zone ${z.id === selectedId ? 'sel' : ''}`} onClick={() => onSelect(z.id)}>
          <strong>{z.code}</strong> — {z.name}{' '}
          {z.latestWaterStatus && <span className={`badge ${z.latestWaterStatus}`}>{z.latestWaterStatus}</span>}
          {z.openAlertCount > 0 && <span className="badge CRITICAL">{z.openAlertCount} alert{z.openAlertCount > 1 ? 's' : ''}</span>}
          <div className="meta">
            {z.farmName} · {z.cropCode ?? 'no active batch'}{z.stage ? ` (${z.stage})` : ''} · {z.soilCode} · {z.areaM2} m²
          </div>
          <div className="meta">
            {z.latestClosingMm == null
              ? 'no accepted snapshot yet'
              : `${z.latestClosingMm} mm on ${z.latestSnapshotDate} (FC ${z.fieldCapacityMm} / WP ${z.wiltingPointMm})`}
          </div>
        </div>
      ))}
    </div>
  )
}
