import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { X } from 'lucide-react'
import { FocusTrap, CardTable } from '../ui'
import type { ImportSummary } from '../../types/api'
import { ASSET_CATEGORIES, IMPORT_TARGET_TYPES } from './mapGeometry'

interface ImportWizardModalProps {
  locale: Locale
  farmId: string
  canManage: boolean
  open: boolean
  onClose: () => void
  onCommittedOrReverted: () => void
  zoneSoils?: [string, string][]
}

export default function ImportWizardModal({
  locale,
  farmId,
  canManage,
  open,
  onClose,
  onCommittedOrReverted,
  zoneSoils,
}: ImportWizardModalProps) {
  const [tab, setTab] = useState<'upload' | 'history'>('upload')
  const [file, setFile] = useState<File | null>(null)
  const [targetType, setTargetType] = useState<string>(zoneSoils ? 'zone' : 'spatial_asset')
  const [sourceSrid, setSourceSrid] = useState('')
  const [uploading, setUploading] = useState(false)
  const [staged, setStaged] = useState<ImportSummary | null>(null)

  const [codeField, setCodeField] = useState('code')
  const [nameField, setNameField] = useState('name')
  const [categoryField, setCategoryField] = useState('category')
  const [defaultCategory, setDefaultCategory] = useState('warehouse')
  const [linkExisting, setLinkExisting] = useState(Boolean(zoneSoils))
  const [updateExisting, setUpdateExisting] = useState(false)
  const [changeReason, setChangeReason] = useState('')
  const [zoneSoilId, setZoneSoilId] = useState(zoneSoils?.[0]?.[0] ?? '')
  const [committing, setCommitting] = useState(false)

  const [history, setHistory] = useState<ImportSummary[]>([])
  const [loadingHistory, setLoadingHistory] = useState(false)
  const [revertingId, setRevertingId] = useState<string | null>(null)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const loadHistory = async () => {
    setLoadingHistory(true)
    try {
      setHistory(await api.gisImports(farmId))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally {
      setLoadingHistory(false)
    }
  }

  useEffect(() => {
    if (!open) return
    setError('')
    setNotice('')
    void loadHistory()
  }, [open, farmId]) // eslint-disable-line react-hooks/exhaustive-deps

  if (!open) return null

  const handleUpload = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!file) return
    setError('')
    setNotice('')
    setUploading(true)
    try {
      const sridNum = sourceSrid.trim() ? Number(sourceSrid.trim()) : undefined
      const res = await api.gisUploadImport(farmId, file, targetType, sridNum)
      setStaged(res)
      if (res.format === 'shapefile') {
        setCodeField('CODE')
        setNameField('NAME')
      } else {
        setCodeField('code')
        setNameField('name')
      }
      await loadHistory()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setUploading(false)
    }
  }

  const handleCommit = async () => {
    if (!staged) return
    if (zoneSoils && !zoneSoilId) return
    setError('')
    setNotice('')
    setCommitting(true)
    try {
      const key = typeof crypto !== 'undefined' && 'randomUUID' in crypto ? crypto.randomUUID() : `imp-${Date.now()}`
      const res = await api.gisCommitImport(farmId, staged.id, key, {
        codeField: codeField.trim() || undefined,
        nameField: nameField.trim() || undefined,
        categoryField: categoryField.trim() || undefined,
        linkExistingByCode: zoneSoils ? true : linkExisting,
        updateExistingGeometry: updateExisting,
        defaultCategory: defaultCategory || undefined,
        changeReason: changeReason.trim() || undefined,
        newZoneSoilProfileVersionId: zoneSoils ? zoneSoilId : undefined,
      })
      setStaged(res)
      setNotice(t(locale, 'gis.import.committedMsg'))
      await loadHistory()
      onCommittedOrReverted()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setCommitting(false)
    }
  }

  const handleRevert = async (importId: string) => {
    setError('')
    setNotice('')
    setRevertingId(importId)
    try {
      await api.gisRevertImport(farmId, importId)
      setNotice(t(locale, 'gis.import.revertedMsg'))
      await loadHistory()
      onCommittedOrReverted()
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    } finally {
      setRevertingId(null)
    }
  }

  const previewRows = staged?.previewFeatures.slice(0, 5) ?? []

  return (
    <div className="map-modal-backdrop">
      <FocusTrap onClose={onClose} className="map-modal" role="dialog" aria-modal="true" aria-label={t(locale, 'gis.import.title')}>
        <div className="map-drawer-head">
          <h3 className="m-[0]">{t(locale, 'gis.import.title')}</h3>
          <button type="button" className="map-icon-btn" onClick={onClose} aria-label={t(locale, 'common.close')}>
            <X size={15} aria-hidden />
          </button>
        </div>

        <div className="tabs mt-[10px]">
          <button type="button" className={tab === 'upload' ? 'on' : ''} onClick={() => setTab('upload')}>
            {t(locale, 'gis.import.tabUpload')}
          </button>
          <button type="button" className={tab === 'history' ? 'on' : ''} onClick={() => setTab('history')}>
            {t(locale, 'gis.import.tabHistory')}
          </button>
        </div>

        {error && <div className="error">{error}</div>}
        {notice && <div className="map-notice">{notice}</div>}

        {tab === 'upload' && (
          <>
            {!canManage ? (
              <p className="warn">{t(locale, 'gis.import.managerOnly')}</p>
            ) : (
              <form className="map-import-form" onSubmit={(e) => void handleUpload(e)}>
                <p className="muted m-[0] text-[0.75rem]">{t(locale, 'gis.import.formatsHint')}</p>
                <div className="grid">
                  <label>
                    {t(locale, 'gis.import.file')}
                    <input
                      type="file"
                      accept=".geojson,.json,.csv,.gpkg,.kml,.zip"
                      onChange={(e) => setFile(e.target.files?.[0] ?? null)}
                    />
                  </label>
                  <label>
                    {t(locale, 'gis.import.targetType')}
                    <select value={zoneSoils ? 'zone' : targetType} disabled={Boolean(zoneSoils)} onChange={(e) => setTargetType(e.target.value)}>
                      {IMPORT_TARGET_TYPES.map((tt) => (
                        <option key={tt} value={tt}>{t(locale, `gis.subject.${tt}`)}</option>
                      ))}
                    </select>
                  </label>
                  <label>
                    {t(locale, 'gis.import.sourceSrid')} ({t(locale, 'common.optional')})
                    <input
                      type="number"
                      value={sourceSrid}
                      placeholder={t(locale, 'gis.import.sourceSridPlaceholder')}
                      onChange={(e) => setSourceSrid(e.target.value)}
                    />
                  </label>
                </div>
                <div>
                  <button type="submit" className="primary" disabled={!file || uploading}>
                    {uploading ? t(locale, 'gis.import.uploading') : t(locale, 'gis.import.uploadBtn')}
                  </button>
                </div>
              </form>
            )}

            {staged && (
              <div className="map-staged-box">
                <div className="map-section-title">{t(locale, 'gis.import.summary')}</div>
                <div className="grid">
                  <div className="metric"><div className="muted">{t(locale, 'gis.import.format')}</div><strong>{staged.format.toUpperCase()}</strong></div>
                  <div className="metric"><div className="muted">{t(locale, 'gis.import.detectedSrid')}</div><strong>{staged.detectedSrid ? `EPSG:${staged.detectedSrid}` : '—'}</strong></div>
                  <div className="metric"><div className="muted">{t(locale, 'gis.import.total')}</div><strong>{staged.featureCount}</strong></div>
                  <div className="metric"><div className="muted">{t(locale, 'gis.import.valid')}</div><strong>{staged.validCount}</strong></div>
                  <div className="metric"><div className="muted">{t(locale, 'gis.import.errors')}</div><strong>{staged.errorCount}</strong></div>
                </div>

                {staged.validationReport.length > 0 && (
                  <div className="warn mt-[10px]">
                    <strong>{t(locale, 'gis.import.issues', { count: staged.validationReport.length })}</strong>
                    <ul className="[margin:4px_0_0] [padding-left:18px] text-[0.75rem]">
                      {staged.validationReport.slice(0, 8).map((iss, idx) => (
                        <li key={idx}>#{iss.featureIndex + 1} [{iss.code}] {iss.message}</li>
                      ))}
                    </ul>
                  </div>
                )}

                {previewRows.length > 0 && (
                  <div className="mt-[10px]">
                    <div className="map-section-title">{t(locale, 'gis.import.preview', { count: previewRows.length })}</div>
                    <CardTable>
                      <thead>
                        <tr><th>#</th><th>{t(locale, 'gis.import.colGeom')}</th><th>{t(locale, 'gis.import.colProps')}</th></tr>
                      </thead>
                      <tbody>
                        {previewRows.map((row, idx) => (
                          <tr key={idx}>
                            <td>{idx + 1}</td>
                            <td>{String(row.geomType ?? '—')}</td>
                            <td className="text-[0.75rem]">{JSON.stringify(row.properties ?? {})}</td>
                          </tr>
                        ))}
                      </tbody>
                    </CardTable>
                  </div>
                )}

                {staged.status === 'validated' && staged.validCount > 0 && canManage && (
                  <div className="mt-[12px]">
                    <div className="map-section-title">{t(locale, 'gis.import.mapping')}</div>
                    <div className="grid">
                      <label>
                        {t(locale, 'gis.import.codeField')}
                        <input value={codeField} onChange={(e) => setCodeField(e.target.value)} />
                      </label>
                      <label>
                        {t(locale, 'gis.import.nameField')}
                        <input value={nameField} onChange={(e) => setNameField(e.target.value)} />
                      </label>
                      <label>
                        {t(locale, 'gis.import.categoryField')}
                        <input value={categoryField} onChange={(e) => setCategoryField(e.target.value)} />
                      </label>
                      <label>
                        {t(locale, 'gis.import.defaultCategory')}
                        <select value={defaultCategory} onChange={(e) => setDefaultCategory(e.target.value)}>
                          {ASSET_CATEGORIES.map((c) => (
                            <option key={c} value={c}>{t(locale, `gis.category.${c}`)}</option>
                          ))}
                        </select>
                      </label>
                      {zoneSoils && (
                        <label>
                          {t(locale, 'wizard.field.soilProfileVersionId')}
                          <select value={zoneSoilId} onChange={(e) => setZoneSoilId(e.target.value)}>
                            {zoneSoils.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
                          </select>
                        </label>
                      )}
                      <label>
                        {t(locale, 'gis.tool.changeReason')}
                        <input value={changeReason} onChange={(e) => setChangeReason(e.target.value)} />
                      </label>
                    </div>
                    <div className="map-checkbox-row">
                      <label className="map-inline-check">
                        <input
                          type="checkbox"
                          checked={zoneSoils ? true : linkExisting}
                          disabled={Boolean(zoneSoils)}
                          onChange={(e) => setLinkExisting(e.target.checked)}
                        />
                        <span>{t(locale, 'gis.import.linkExisting')}</span>
                      </label>
                      <label className="map-inline-check">
                        <input type="checkbox" checked={updateExisting} onChange={(e) => setUpdateExisting(e.target.checked)} />
                        <span>{t(locale, 'gis.import.updateExisting')}</span>
                      </label>
                    </div>
                    <button type="button" className="primary mt-[10px]" disabled={committing || (Boolean(zoneSoils) && !zoneSoilId)} onClick={() => void handleCommit()}>
                      {committing ? t(locale, 'gis.import.committing') : t(locale, 'gis.import.commitBtn')}
                    </button>
                  </div>
                )}
              </div>
            )}
          </>
        )}

        {tab === 'history' && (
          loadingHistory ? (
            <p className="muted">{t(locale, 'common.loading')}</p>
          ) : history.length === 0 ? (
            <p className="muted">{t(locale, 'gis.import.noHistory')}</p>
          ) : (
            <CardTable>
              <thead>
                <tr>
                  <th>{t(locale, 'gis.import.colFile')}</th>
                  <th>{t(locale, 'gis.import.format')}</th>
                  <th>{t(locale, 'gis.import.colStatus')}</th>
                  <th>{t(locale, 'gis.import.colCounts')}</th>
                  <th>{t(locale, 'gis.import.colDate')}</th>
                  <th>{t(locale, 'gis.import.colAction')}</th>
                </tr>
              </thead>
              <tbody>
                {history.map((imp) => (
                  <tr key={imp.id}>
                    <td>{imp.fileName}</td>
                    <td>{imp.format.toUpperCase()}</td>
                    <td>
                      <span className={`badge ${imp.status === 'committed' ? 'OK' : imp.status === 'rolled_back' ? 'WARNING' : 'OPEN'}`}>
                        {t(locale, `gis.import.status.${imp.status}`)}
                      </span>
                    </td>
                    <td>{imp.validCount} / {imp.featureCount}</td>
                    <td>{new Date(imp.createdAt).toLocaleString(locale === 'id' ? 'id-ID' : 'en-US')}</td>
                    <td>
                      {canManage && imp.status === 'committed' ? (
                        <button
                          type="button"
                          className="map-btn"
                          disabled={revertingId === imp.id}
                          onClick={() => void handleRevert(imp.id)}
                        >
                          {revertingId === imp.id ? t(locale, 'gis.import.reverting') : t(locale, 'gis.import.revertBtn')}
                        </button>
                      ) : '—'}
                    </td>
                  </tr>
                ))}
              </tbody>
            </CardTable>
          )
        )}
      </FocusTrap>
    </div>
  )
}
