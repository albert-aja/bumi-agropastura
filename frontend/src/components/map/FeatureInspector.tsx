import { fmtFixed, fmtNum } from '../../lib/locale'
import { t, type Locale } from '../../i18n'
import { MousePointerClick, RefreshCw, Spline } from 'lucide-react'
import { formatEnumLabel } from '../../lib/format'
import { TraceButton } from '../TraceDrawer'
import { PanelHead, categoryLabel } from './panelUi'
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
      <PanelHead icon={MousePointerClick} title={t(locale, 'gis.inspector.title')} locale={locale} onClose={onClose} />
      <div className="mb-[6px]">
        <strong>{selected.code ?? selected.subjectId.slice(0, 8)}</strong>
        {selected.name ? ` — ${selected.name}` : ''}
      </div>

      {loading ? (
        <p className="muted">{t(locale, 'gis.inspector.loading')}</p>
      ) : !active ? (
        <p className="muted">{t(locale, 'gis.inspector.empty')}</p>
      ) : (
        <>
          <div className="map-badges">
            <span className="badge flag">{t(locale, `gis.subject.${selected.subjectType}`)}</span>
            {selected.category && <span className="badge OPEN">{categoryLabel(locale, selected.category)}</span>}
            <span className={`badge ${isHistorical ? 'WARNING' : 'OK'}`}>
              {isHistorical ? t(locale, 'gis.inspector.historical') : t(locale, 'gis.inspector.current')} v{active.version}
            </span>
          </div>

          {isHistorical && (
            <button type="button" className="map-btn mb-[8px]" onClick={() => onPreviewVersion(null)}>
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
            <dd>{formatEnumLabel(active.sourceType, locale)}</dd>
            {active.changeReason && (
              <>
                <dt>{t(locale, 'gis.inspector.reason')}</dt>
                <dd>{active.changeReason}</dd>
              </>
            )}
          </dl>

          {showDiscrepancy && (
            <div className="warn">
              <div>{t(locale, 'gis.inspector.discrepancy', { pct: fmtFixed(discrepancy, locale, 1) })}</div>
              {canManage && (
                <button
                  type="button"
                  className="primary mt-[6px] [padding:5px_10px] text-[0.75rem]"
                  disabled={syncingArea}
                  onClick={() => onSyncZoneArea(selected.subjectId)}
                >
                  <RefreshCw size={13} aria-hidden className="inline mr-1" />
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
                <dd>{zoneSummary.cropCode ? `${formatEnumLabel(zoneSummary.cropCode, locale)} (${formatEnumLabel(zoneSummary.stage, locale)})` : t(locale, 'common.none')}</dd>
                <dt>{t(locale, 'gis.inspector.waterStatus')}</dt>
                <dd>
                  {zoneSummary.latestWaterStatus ? (
                    <span className={`badge ${zoneSummary.latestWaterStatus}`}>{formatEnumLabel(zoneSummary.latestWaterStatus, locale)}</span>
                  ) : t(locale, 'common.none')}
                </dd>
                <dt>{t(locale, 'gis.inspector.closingMm')}</dt>
                <dd>{zoneSummary.latestClosingMm !== null ? `${fmtNum(zoneSummary.latestClosingMm, locale)} mm` : t(locale, 'common.none')}</dd>
                <dt>{t(locale, 'gis.inspector.openAlerts')}</dt>
                <dd>{zoneSummary.openAlertCount}</dd>
              </dl>
              <TraceButton farmId={zoneSummary.farmId} runId={zoneSummary.latestRunId} locale={locale} className="map-btn w-[100%] mt-[6px]" />
              <button
                type="button"
                className="primary w-[100%] mt-[6px] [padding:6px_10px] text-[0.8125rem]"
                onClick={() => onOpenFlora(zoneSummary.id)}
              >
                {t(locale, 'gis.inspector.openFlora')}
              </button>
            </div>
          )}

          {canManage && (
            <button
              type="button"
              className="map-btn w-[100%] mt-[8px]"
              onClick={() => onEditGeometry(active.geomType)}
            >
              <Spline size={14} aria-hidden className="inline mr-1" />
              {t(locale, 'gis.inspector.editGeometry')}
            </button>
          )}

          <div className="map-history-box">
            <div className="map-section-title">{t(locale, 'gis.inspector.history', { count: history.length })}</div>
            <p className="muted [margin:0_0_6px] text-[0.75rem]">{t(locale, 'gis.inspector.previewHint')}</p>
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
                      {v.current && <span className="badge OK ml-[6px] text-[0.75rem]">{t(locale, 'gis.inspector.current')}</span>}
                    </div>
                    <div className="meta">{formatEnumLabel(v.sourceType, locale)} · {new Date(v.createdAt).toLocaleDateString(locale === 'id' ? 'id-ID' : 'en-US')}</div>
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
