import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { farmTodayIso } from '../lib/farmDate'
import type {
  BioconversionBatch,
  BioconversionEvent,
  Farm,
  InvItem,
  SubstrateClimateReading,
  SubstrateProfile,
  SubstrateUnit,
} from '../types/api'
import {
  Badge,
  Button,
  Card,
  EmptyState,
  Notice,
  SectionHeader,
  TableCard,
} from './ui'

const UNIT_TYPES = ['tray_rack', 'biopod', 'mushroom_house', 'bunker'] as const
const EVENT_TYPES = [
  'substrate_feed',
  'harvest_primary',
  'harvest_byproduct',
  'contamination_discard',
  'close',
] as const

export const fmtNum = (val: number | null | undefined, digits = 2) =>
  val === null || val === undefined || Number.isNaN(val) ? '—' : val.toFixed(digits)

export function QaHoldNotice({ locale }: { locale: Locale }) {
  return <Notice tone="warn">{t(locale, 'bioconv.qaHoldNotice')}</Notice>
}

export function BatchTable({
  batches,
  selectedBatchId,
  onSelect,
  locale,
}: {
  batches: BioconversionBatch[]
  selectedBatchId?: string
  onSelect?: (id: string) => void
  locale: Locale
}) {
  if (batches.length === 0) return <EmptyState>{t(locale, 'bioconv.batchesEmpty')}</EmptyState>
  return (
    <TableCard>
      <thead>
        <tr>
          <th>{t(locale, 'bioconv.colCode')}</th>
          <th>{t(locale, 'bioconv.colProfile')}</th>
          <th>{t(locale, 'bioconv.colUnit')}</th>
          <th>{t(locale, 'bioconv.colStatus')}</th>
          <th>{t(locale, 'bioconv.colInputKg')}</th>
          <th>{t(locale, 'bioconv.colPrimaryKg')}</th>
          <th>{t(locale, 'bioconv.colByproductKg')}</th>
          <th>{t(locale, 'bioconv.colRatio')}</th>
        </tr>
      </thead>
      <tbody>
        {batches.map((b) => (
          <tr
            key={b.id}
            className={selectedBatchId === b.id ? 'cursor-pointer font-medium' : 'cursor-pointer'}
            onClick={() => onSelect?.(b.id)}
          >
            <td>{b.batchCode}</td>
            <td>{b.profileCode}</td>
            <td>{b.unitCode}</td>
            <td><Badge tone={b.status === 'active' ? 'OK' : 'flag'}>{b.status}</Badge></td>
            <td>{fmtNum(b.totalSubstrateInputKg, 2)}</td>
            <td>{fmtNum(b.primaryHarvestKg, 2)}</td>
            <td>{fmtNum(b.byproductHarvestKg, 2)}</td>
            <td>{fmtNum(b.conversionRatio, 3)}</td>
          </tr>
        ))}
      </tbody>
    </TableCard>
  )
}

export default function BioconversionPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [tab, setTab] = useState<'units' | 'batches'>('batches')
  const [profiles, setProfiles] = useState<SubstrateProfile[]>([])
  const [units, setUnits] = useState<SubstrateUnit[]>([])
  const [batches, setBatches] = useState<BioconversionBatch[]>([])
  const [items, setItems] = useState<InvItem[]>([])
  const [selectedUnitId, setSelectedUnitId] = useState<string>('')
  const [climate, setClimate] = useState<SubstrateClimateReading[]>([])
  const [selectedBatchId, setSelectedBatchId] = useState<string>('')
  const [events, setEvents] = useState<BioconversionEvent[]>([])
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)

  // Unit form
  const [unitCode, setUnitCode] = useState('')
  const [unitName, setUnitName] = useState('')
  const [unitType, setUnitType] = useState<string>('tray_rack')
  const [unitCap, setUnitCap] = useState('')

  // Climate form
  const [tempC, setTempC] = useState('')
  const [rhPct, setRhPct] = useState('')
  const [co2Ppm, setCo2Ppm] = useState('')
  const [moisturePct, setMoisturePct] = useState('')

  // Batch form
  const [batchCode, setBatchCode] = useState('')
  const [batchUnitId, setBatchUnitId] = useState('')
  const [batchProfileVerId, setBatchProfileVerId] = useState('')
  const [batchStart, setBatchStart] = useState(() => farmTodayIso(farm.timezone))
  const [batchInputKg, setBatchInputKg] = useState('')
  const [batchSource, setBatchSource] = useState('')
  const [batchUnitCount, setBatchUnitCount] = useState('')

  // Event form
  const [eventType, setEventType] = useState<string>('harvest_primary')
  const [eventDate, setEventDate] = useState(() => farmTodayIso(farm.timezone))
  const [eventQty, setEventQty] = useState('')
  const [eventOutputType, setEventOutputType] = useState('')
  const [eventInvItemId, setEventInvItemId] = useState('')
  const [eventNotes, setEventNotes] = useState('')

  const loadAll = useCallback(async () => {
    setError('')
    try {
      const [p, u, b, inv] = await Promise.all([
        api.bioconversionProfiles(farm.id),
        api.bioconversionUnits(farm.id),
        api.bioconversionBatches(farm.id),
        api.invItems(farm.id).catch(() => [] as InvItem[]),
      ])
      setProfiles(p)
      setUnits(u)
      setBatches(b)
      setItems(inv)
      if (!batchProfileVerId && p[0]?.latestVersionId) setBatchProfileVerId(p[0].latestVersionId)
      if (!batchUnitId && u[0]?.id) setBatchUnitId(u[0].id)
      if (!selectedUnitId && u[0]?.id) setSelectedUnitId(u[0].id)
      if (!selectedBatchId && b[0]?.id) setSelectedBatchId(b[0].id)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    }
  }, [farm.id, batchProfileVerId, batchUnitId, selectedUnitId, selectedBatchId])

  useEffect(() => { void loadAll() }, [loadAll])

  useEffect(() => {
    if (!selectedUnitId) { setClimate([]); return }
    api.bioconversionClimate(farm.id, selectedUnitId)
      .then(setClimate)
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)))
  }, [farm.id, selectedUnitId])

  useEffect(() => {
    if (!selectedBatchId) { setEvents([]); return }
    api.bioconversionEvents(farm.id, selectedBatchId)
      .then(setEvents)
      .catch((e: unknown) => setError(e instanceof Error ? e.message : String(e)))
  }, [farm.id, selectedBatchId])

  const submitUnit = async () => {
    if (!unitCode.trim() || !unitName.trim()) { setError(t(locale, 'bioconv.errorRequired')); return }
    setBusy(true); setError(''); setNotice('')
    try {
      const created = await api.createBioconversionUnit(farm.id, {
        code: unitCode.trim(),
        name: unitName.trim(),
        unitType,
        capacityUnits: unitCap.trim() ? Number(unitCap) : null,
      })
      setUnits((prev) => [...prev, created])
      setSelectedUnitId(created.id)
      setBatchUnitId(created.id)
      setUnitCode(''); setUnitName(''); setUnitCap('')
      setNotice(t(locale, 'bioconv.saved'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally { setBusy(false) }
  }

  const submitClimate = async () => {
    if (!selectedUnitId) { setError(t(locale, 'bioconv.errorRequired')); return }
    if (!tempC.trim() && !rhPct.trim() && !co2Ppm.trim() && !moisturePct.trim()) {
      setError(t(locale, 'bioconv.errorClimateEmpty'))
      return
    }
    setBusy(true); setError(''); setNotice('')
    try {
      const created = await api.recordBioconversionClimate(farm.id, selectedUnitId, {
        measuredAt: new Date().toISOString(),
        tempC: tempC.trim() ? Number(tempC) : null,
        rhPct: rhPct.trim() ? Number(rhPct) : null,
        co2Ppm: co2Ppm.trim() ? Number(co2Ppm) : null,
        substrateMoisturePct: moisturePct.trim() ? Number(moisturePct) : null,
      }, crypto.randomUUID())
      setClimate((prev) => [created, ...prev])
      setTempC(''); setRhPct(''); setCo2Ppm(''); setMoisturePct('')
      setNotice(t(locale, 'bioconv.saved'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally { setBusy(false) }
  }

  const submitBatch = async () => {
    if (!batchCode.trim() || !batchUnitId || !batchProfileVerId) {
      setError(t(locale, 'bioconv.errorRequired'))
      return
    }
    setBusy(true); setError(''); setNotice('')
    try {
      const created = await api.createBioconversionBatch(farm.id, {
        substrateUnitId: batchUnitId,
        profileVersionId: batchProfileVerId,
        batchCode: batchCode.trim(),
        startedOn: batchStart,
        substrateInputKg: batchInputKg.trim() ? Number(batchInputKg) : null,
        substrateSourceNotes: batchSource.trim() || null,
        unitCount: batchUnitCount.trim() ? Number(batchUnitCount) : null,
      }, crypto.randomUUID())
      setBatches((prev) => [created, ...prev])
      setSelectedBatchId(created.id)
      setBatchCode(''); setBatchInputKg(''); setBatchSource(''); setBatchUnitCount('')
      setNotice(t(locale, 'bioconv.saved'))
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally { setBusy(false) }
  }

  const submitEvent = async () => {
    if (!selectedBatchId) { setError(t(locale, 'bioconv.errorRequired')); return }
    setBusy(true); setError(''); setNotice('')
    try {
      const created = await api.recordBioconversionEvent(farm.id, selectedBatchId, {
        eventType,
        occurredOn: eventDate,
        quantityKg: eventQty.trim() ? Number(eventQty) : null,
        outputType: eventOutputType.trim() || null,
        invItemId: eventInvItemId || null,
        notes: eventNotes.trim() || null,
      }, crypto.randomUUID())
      setEvents((prev) => [created, ...prev])
      setEventQty(''); setEventOutputType(''); setEventInvItemId(''); setEventNotes('')
      setNotice(t(locale, 'bioconv.saved'))
      const refreshed = await api.bioconversionBatches(farm.id)
      setBatches(refreshed)
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e))
    } finally { setBusy(false) }
  }

  return (
    <section className="page space-y-4">
      <SectionHeader
        title={t(locale, 'bioconv.title')}
        description={t(locale, 'bioconv.subtitle')}
      />
      <QaHoldNotice locale={locale} />
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <Badge tone="OK">{notice}</Badge>}

      <div className="flex flex-wrap gap-2">
        <Button variant={tab === 'batches' ? 'primary' : 'secondary'} onClick={() => setTab('batches')}>
          {t(locale, 'bioconv.tabBatches')}
        </Button>
        <Button variant={tab === 'units' ? 'primary' : 'secondary'} onClick={() => setTab('units')}>
          {t(locale, 'bioconv.tabUnits')}
        </Button>
      </div>

      {tab === 'units' && (
        <div className="space-y-4">
          <Card>
            <h3 className="font-semibold mb-3">{t(locale, 'bioconv.unitCreateTitle')}</h3>
            <div className="grid gap-3 md:grid-cols-4">
              <label className="field">
                <span>{t(locale, 'bioconv.unitCode')}</span>
                <input value={unitCode} onChange={(e) => setUnitCode(e.target.value)} placeholder="BSF-RACK-02" />
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.unitName')}</span>
                <input value={unitName} onChange={(e) => setUnitName(e.target.value)} />
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.unitType')}</span>
                <select value={unitType} onChange={(e) => setUnitType(e.target.value)}>
                  {UNIT_TYPES.map((u) => (
                    <option key={u} value={u}>{t(locale, `bioconv.unitType.${u}`)}</option>
                  ))}
                </select>
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.unitCapacity')}</span>
                <input type="number" min="1" value={unitCap} onChange={(e) => setUnitCap(e.target.value)} />
              </label>
            </div>
            <div className="mt-3">
              <Button variant="primary" disabled={busy} onClick={() => void submitUnit()}>
                {t(locale, 'bioconv.unitAdd')}
              </Button>
            </div>
          </Card>

          {units.length === 0 ? (
            <EmptyState>{t(locale, 'bioconv.unitsEmpty')}</EmptyState>
          ) : (
            <TableCard>
              <thead>
                <tr>
                  <th>{t(locale, 'bioconv.colCode')}</th>
                  <th>{t(locale, 'bioconv.colName')}</th>
                  <th>{t(locale, 'bioconv.colType')}</th>
                  <th>{t(locale, 'bioconv.colCapacity')}</th>
                </tr>
              </thead>
              <tbody>
                {units.map((u) => (
                  <tr
                    key={u.id}
                    className={selectedUnitId === u.id ? 'cursor-pointer font-medium' : 'cursor-pointer'}
                    onClick={() => setSelectedUnitId(u.id)}
                  >
                    <td>{u.code}</td>
                    <td>{u.name}</td>
                    <td>{t(locale, `bioconv.unitType.${u.unitType}`)}</td>
                    <td>{u.capacityUnits ?? '—'}</td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          )}

          {units.length > 0 && (
            <Card>
              <h3 className="font-semibold mb-3">{t(locale, 'bioconv.climateTitle')}</h3>
              <div className="grid gap-3 md:grid-cols-5">
                <label className="field">
                  <span>{t(locale, 'bioconv.climateUnit')}</span>
                  <select value={selectedUnitId} onChange={(e) => setSelectedUnitId(e.target.value)}>
                    {units.map((u) => (
                      <option key={u.id} value={u.id}>{u.code} — {u.name}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.climateTemp')}</span>
                  <input type="number" step="0.1" value={tempC} onChange={(e) => setTempC(e.target.value)} />
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.climateRh')}</span>
                  <input type="number" step="0.1" value={rhPct} onChange={(e) => setRhPct(e.target.value)} />
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.climateCo2')}</span>
                  <input type="number" step="1" value={co2Ppm} onChange={(e) => setCo2Ppm(e.target.value)} />
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.climateMoisture')}</span>
                  <input type="number" step="0.1" value={moisturePct} onChange={(e) => setMoisturePct(e.target.value)} />
                </label>
              </div>
              <div className="mt-3 mb-4">
                <Button variant="primary" disabled={busy} onClick={() => void submitClimate()}>
                  {t(locale, 'bioconv.climateSave')}
                </Button>
              </div>
              {climate.length === 0 ? (
                <EmptyState>{t(locale, 'bioconv.climateEmpty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'bioconv.colMeasuredAt')}</th>
                      <th>{t(locale, 'bioconv.climateTemp')}</th>
                      <th>{t(locale, 'bioconv.climateRh')}</th>
                      <th>{t(locale, 'bioconv.climateCo2')}</th>
                      <th>{t(locale, 'bioconv.climateMoisture')}</th>
                      <th>{t(locale, 'bioconv.colFlags')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {climate.map((c) => (
                      <tr key={c.id}>
                        <td>{new Date(c.measuredAt).toLocaleString(locale)}</td>
                        <td>{fmtNum(c.tempC, 1)}</td>
                        <td>{fmtNum(c.rhPct, 1)}</td>
                        <td>{fmtNum(c.co2Ppm, 0)}</td>
                        <td>{fmtNum(c.substrateMoisturePct, 1)}</td>
                        <td>
                          {c.advisoryFlags.length === 0 ? (
                            <Badge tone="OK">{t(locale, 'bioconv.flagInBand')}</Badge>
                          ) : (
                            <div className="flex flex-wrap gap-1">
                              {c.advisoryFlags.map((f) => (
                                <Badge key={f} tone="STRESS">{t(locale, `bioconv.flag.${f}`)}</Badge>
                              ))}
                            </div>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}
            </Card>
          )}
        </div>
      )}

      {tab === 'batches' && (
        <div className="space-y-4">
          <Card>
            <h3 className="font-semibold mb-1">{t(locale, 'bioconv.batchCreateTitle')}</h3>
            {profiles.some((p) => p.isPlaceholder) && (
              <p className="muted text-xs mb-3">{t(locale, 'bioconv.placeholderNote')}</p>
            )}
            <div className="grid gap-3 md:grid-cols-3">
              <label className="field">
                <span>{t(locale, 'bioconv.batchCode')}</span>
                <input value={batchCode} onChange={(e) => setBatchCode(e.target.value)} placeholder="BC-BSF-02" />
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.batchProfile')}</span>
                <select value={batchProfileVerId} onChange={(e) => setBatchProfileVerId(e.target.value)}>
                  {profiles.map((p) => (
                    <option key={p.id} value={p.latestVersionId ?? ''}>{p.code} — {p.name}</option>
                  ))}
                </select>
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.colUnit')}</span>
                <select value={batchUnitId} onChange={(e) => setBatchUnitId(e.target.value)}>
                  {units.map((u) => (
                    <option key={u.id} value={u.id}>{u.code} — {u.name}</option>
                  ))}
                </select>
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.batchStartedOn')}</span>
                <input type="date" value={batchStart} onChange={(e) => setBatchStart(e.target.value)} />
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.batchInputKg')}</span>
                <input type="number" step="0.1" min="0" value={batchInputKg} onChange={(e) => setBatchInputKg(e.target.value)} />
              </label>
              <label className="field">
                <span>{t(locale, 'bioconv.batchUnitCount')}</span>
                <input type="number" min="1" value={batchUnitCount} onChange={(e) => setBatchUnitCount(e.target.value)} />
              </label>
            </div>
            <div className="mt-3 flex flex-wrap items-end gap-3">
              <label className="field flex-1 min-w-56">
                <span>{t(locale, 'bioconv.batchSource')}</span>
                <input value={batchSource} onChange={(e) => setBatchSource(e.target.value)} />
              </label>
              <Button variant="primary" disabled={busy || units.length === 0} onClick={() => void submitBatch()}>
                {t(locale, 'bioconv.batchStart')}
              </Button>
            </div>
          </Card>

          <BatchTable
            batches={batches}
            selectedBatchId={selectedBatchId}
            onSelect={setSelectedBatchId}
            locale={locale}
          />

          {selectedBatchId && (
            <Card>
              <h3 className="font-semibold mb-3">{t(locale, 'bioconv.eventTitle')}</h3>
              <div className="grid gap-3 md:grid-cols-3">
                <label className="field">
                  <span>{t(locale, 'bioconv.eventType')}</span>
                  <select value={eventType} onChange={(e) => setEventType(e.target.value)}>
                    {EVENT_TYPES.map((ev) => (
                      <option key={ev} value={ev}>{t(locale, `bioconv.eventType.${ev}`)}</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.eventDate')}</span>
                  <input type="date" value={eventDate} onChange={(e) => setEventDate(e.target.value)} />
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.eventQtyKg')}</span>
                  <input type="number" step="0.1" min="0" value={eventQty} onChange={(e) => setEventQty(e.target.value)} />
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.eventOutputType')}</span>
                  <input value={eventOutputType} onChange={(e) => setEventOutputType(e.target.value)} placeholder="fresh_larvae / frass" />
                </label>
                <label className="field">
                  <span>{t(locale, eventType === 'substrate_feed' ? 'bioconv.eventDrawItem' : 'bioconv.eventInvItem')}</span>
                  <select value={eventInvItemId} onChange={(e) => setEventInvItemId(e.target.value)}>
                    <option value="">
                      {t(locale, eventType === 'substrate_feed' ? 'bioconv.eventNoDraw' : 'bioconv.eventNoItem')}
                    </option>
                    {items.map((it) => (
                      <option key={it.id} value={it.id}>{it.code} — {it.name} ({it.category})</option>
                    ))}
                  </select>
                </label>
                <label className="field">
                  <span>{t(locale, 'bioconv.eventNotes')}</span>
                  <input value={eventNotes} onChange={(e) => setEventNotes(e.target.value)} />
                </label>
              </div>
              <div className="mt-3 mb-4">
                <Button variant="primary" disabled={busy} onClick={() => void submitEvent()}>
                  {t(locale, 'bioconv.eventSave')}
                </Button>
              </div>
              {events.length === 0 ? (
                <EmptyState>{t(locale, 'bioconv.eventsEmpty')}</EmptyState>
              ) : (
                <TableCard>
                  <thead>
                    <tr>
                      <th>{t(locale, 'bioconv.eventDate')}</th>
                      <th>{t(locale, 'bioconv.eventType')}</th>
                      <th>{t(locale, 'bioconv.eventQtyKg')}</th>
                      <th>{t(locale, 'bioconv.eventOutputType')}</th>
                      <th>{t(locale, 'bioconv.colLot')}</th>
                      <th>{t(locale, 'bioconv.colStock')}</th>
                      <th>{t(locale, 'bioconv.eventNotes')}</th>
                    </tr>
                  </thead>
                  <tbody>
                    {events.map((e) => (
                      <tr key={e.id}>
                        <td>{e.occurredOn}</td>
                        <td>{t(locale, `bioconv.eventType.${e.eventType}`)}</td>
                        <td>{fmtNum(e.quantityKg, 2)}</td>
                        <td>{e.outputType ?? '—'}</td>
                        <td>
                          {e.traceLotCode ?? '—'}
                          {e.qaHoldApplied && (
                            <span className="ml-2">
                              <Badge tone="STRESS">{t(locale, 'bioconv.qaHoldBadge')}</Badge>
                            </span>
                          )}
                        </td>
                        <td>
                          {e.stockStatus ? (
                            <>
                              <Badge tone={e.stockStatus === 'posted' ? 'OK' : 'STRESS'}>
                                {t(locale, `bioconv.stock.${e.stockStatus}`)}
                              </Badge>
                              {e.stockStatus === 'short' && ` ${fmtNum(e.issuedKg, 2)} / ${fmtNum(e.requestedKg, 2)} kg`}
                              {e.heldStockPresent && <div className="text-xs">{t(locale, 'bioconv.stock.held')}</div>}
                            </>
                          ) : '—'}
                        </td>
                        <td>{e.notes ?? '—'}</td>
                      </tr>
                    ))}
                  </tbody>
                </TableCard>
              )}
            </Card>
          )}
        </div>
      )}
    </section>
  )
}
