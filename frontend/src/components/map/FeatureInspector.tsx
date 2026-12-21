import { t, type Locale } from '../../i18n'
import type { FeatureVersion, ZoneSummary } from '../../types/api'
import { formatArea, formatCoords, formatDistance, type SelectedFeatureRef } from './mapGeometry'

interface FeatureInspectorProps {
  locale: Locale
  selected: SelectedFeatureRef
  history: FeatureVersion[]
  loading: boolean
  zoneSummary: ZoneSummary | null
  canManage: boolean
  syncingArea: boolean
  previewVersionId: string | null
  onClose: () => void
  onOpenFlora: (zoneId: string) => void
  onSyncZoneArea: (zoneId: string) => void
  onEditGeometry: (geomTypeHint: string) => void
  onPreviewVersion: (version: FeatureVersion | null) => void
}

export default function FeatureInspector({
  locale,
  selected,
  history,
  loading,
  zoneSummary,
  canManage,
  syncingArea,
  previewVersionId,
  onClose,
  onOpenFlora,
  onSyncZoneArea,
  onEditGeometry,
  onPreviewVersion,
}: FeatureInspectorProps) {
  const current = history.find((v) => v.current) ?? history[0] ?? null
  const active = previewVersionId ? history.find((v) => v.id === previewVersionId) ?? current : current
  const isHistorical = Boolean(active && current && active.id !== current.id)
  const discrepancy = current?.areaDiscrepancyPct ?? null
  const showDiscrepancy = selected.subjectType === 'zone' && discrepancy !== null && Math.abs(discrepancy) >= 1

  return (
    <div className="map-drawer-card">
      <div className="map-drawer-head">
        <div>
          <div className="map-section-title" style={{ marginBottom: 2 }}>{t(locale, 'gis.inspector.title')}</div>
          <strong>{selected.code ?? selected.subjectId.slice(0, 8)}</strong>
          {selected.name ? ` — ${selected.name}` : ''}
        </div>
        <button type="button" className="map-btn" onClick={onClose} aria-label={t(locale, 'common.close')}>
          ×
        </button>
      </div>

      {loading ? (
        <p className="muted">{t(locale, 'gis.inspector.loading')}</p>
      ) : !active ? (
        <p className="muted">{t(locale, 'gis.inspector.empty')}</p>
      ) : (
        <>
          <div className="map-badges">
            <span className="badge flag">{t(locale, `gis.subject.${selected.subjectType}`)}</span>
            {selected.category && <span className="badge OPEN">{selected.category}</span>}
            <span className={`badge ${isHistorical ? 'WARNING' : 'OK'}`}>
              {isHistorical ? t(locale, 'gis.inspector.historical') : t(locale, 'gis.inspector.current')} v{active.version}
            </span>
          </div>

          {isHistorical && (
            <button type="button" className="map-btn" style={{ marginBottom: 8 }} onClick={() => onPreviewVersion(null)}>
              {t(locale, 'gis.inspector.returnCurrent')}
            </button>
          )}

          <dl className="map-kv">
            {active.areaM2 !== null && (
              <>
                <dt>{t(locale, 'gis.inspector.area')}</dt>
                <dd>{formatArea(active.areaM2, locale)}</dd>
              </>
            )}
            {active.perimeterM !== null && (
              <>
                <dt>{t(locale, 'gis.inspector.perimeter')}</dt>
                <dd>{formatDistance(active.perimeterM, locale)}</dd>
              </>
            )}
            {active.lengthM !== null && (
              <>
                <dt>{t(locale, 'gis.inspector.length')}</dt>
                <dd>{formatDistance(active.lengthM, locale)}</dd>
              </>
            )}
            <dt>{t(locale, 'gis.inspector.centroid')}</dt>
            <dd>{formatCoords(active.centroidLon, active.centroidLat)}</dd>
            <dt>{t(locale, 'gis.inspector.sourceSrid')}</dt>
            <dd>EPSG:{active.sourceSrid}</dd>
            <dt>{t(locale, 'gis.inspector.calcSrid')}</dt>
            <dd>{active.calcSrid ? `EPSG:${active.calcSrid}` : t(locale, 'common.none')}</dd>
            <dt>{t(locale, 'gis.inspector.sourceType')}</dt>
            <dd>{active.sourceType}</dd>
            {active.changeReason && (
              <>
                <dt>{t(locale, 'gis.inspector.reason')}</dt>
                <dd>{active.changeReason}</dd>
              </>
            )}
          </dl>

          {showDiscrepancy && (
            <div className="warn">
              <div>{t(locale, 'gis.inspector.discrepancy', { pct: discrepancy.toFixed(1) })}</div>
              {canManage && (
                <button
                  type="button"
                  className="primary"
                  style={{ marginTop: 6, padding: '5px 10px', fontSize: 12 }}
                  disabled={syncingArea}
                  onClick={() => onSyncZoneArea(selected.subjectId)}
                >
                  {syncingArea ? t(locale, 'gis.inspector.syncing') : t(locale, 'gis.inspector.syncArea')}
                </button>
              )}
            </div>
          )}

          {selected.subjectType === 'zone' && zoneSummary && (
            <div className="map-flora-box">
              <div className="map-section-title">{t(locale, 'gis.inspector.floraSection')}</div>
              <dl className="map-kv">
                <dt>{t(locale, 'gis.inspector.zoneAreaDb')}</dt>
                <dd>{formatArea(zoneSummary.areaM2, locale)}</dd>
                <dt>{t(locale, 'gis.inspector.crop')}</dt>
                <dd>{zoneSummary.cropCode ? `${zoneSummary.cropCode} (${zoneSummary.stage ?? '—'})` : t(locale, 'common.none')}</dd>
                <dt>{t(locale, 'gis.inspector.waterStatus')}</dt>
                <dd>
                  {zoneSummary.latestWaterStatus ? (
                    <span className={`badge ${zoneSummary.latestWaterStatus}`}>{zoneSummary.latestWaterStatus}</span>
                  ) : t(locale, 'common.none')}
                </dd>
                <dt>{t(locale, 'gis.inspector.closingMm')}</dt>
                <dd>{zoneSummary.latestClosingMm !== null ? `${zoneSummary.latestClosingMm} mm` : t(locale, 'common.none')}</dd>
                <dt>{t(locale, 'gis.inspector.openAlerts')}</dt>
                <dd>{zoneSummary.openAlertCount}</dd>
              </dl>
              <button
                type="button"
                className="primary"
                style={{ width: '100%', marginTop: 6, padding: '6px 10px', fontSize: 13 }}
                onClick={() => onOpenFlora(zoneSummary.id)}
              >
                {t(locale, 'gis.inspector.openFlora')}
              </button>
            </div>
          )}

          {canManage && (
            <button
              type="button"
              className="map-btn"
              style={{ width: '100%', marginTop: 8 }}
              onClick={() => onEditGeometry(active.geomType)}
            >
              {t(locale, 'gis.inspector.editGeometry')}
            </button>
          )}

          <div className="map-history-box">
            <div className="map-section-title">{t(locale, 'gis.inspector.history', { count: history.length })}</div>
            <p className="muted" style={{ margin: '0 0 6px', fontSize: 12 }}>{t(locale, 'gis.inspector.previewHint')}</p>
            <div className="map-history-list">
              {history.map((v) => {
                const isSelected = active.id === v.id
                return (
                  <button
                    key={v.id}
                    type="button"
                    className={`map-history-item${isSelected ? ' on' : ''}`}
                    onClick={() => onPreviewVersion(v.current ? null : v)}
                  >
                    <div>
                      <strong>v{v.version}</strong>
                      {v.current && <span className="badge OK" style={{ marginLeft: 6, fontSize: 10 }}>{t(locale, 'gis.inspector.current')}</span>}
                    </div>
                    <div className="meta">{v.sourceType} · {new Date(v.createdAt).toLocaleDateString(locale === 'id' ? 'id-ID' : 'en-US')}</div>
                  </button>
                )
              })}
            </div>
          </div>
        </>
      )}
    </div>
  )
}
