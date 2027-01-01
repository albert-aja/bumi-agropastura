import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { atLeast } from '../lib/roles'
import { locationReady, planReady, soilTestReady, SETUP, type SetupAction } from '../lib/setup'
import type { Farm, IrrigationLine, SoilTest, ZoneAttribute, ZoneSummary } from '../types/api'
import { Button, Card, EmptyState, Notice, SegmentedTabs, TableCard } from './ui'
import ApiForm, { type Choices } from './ApiForm'
import AssetLifecycleCard from './AssetLifecycleCard'
import CropTreatmentForm from './CropTreatmentForm'
import FarmProvinceField from './FarmProvinceField'
import IrrigationPlans from './IrrigationPlans'
import OnboardingImportCard from './OnboardingImportCard'

export default function SetupPanel({ farms, zones, locale, onSaved, start, onOpenWizard, onAddFarm }: {
  farms: Farm[]
  zones: ZoneSummary[]
  locale: Locale
  onSaved: () => void
  /** where a link from another page wants to land */
  start?: { farmId: string; action: SetupAction }
  onOpenWizard?: (farm: Farm) => void
  onAddFarm?: () => void
}) {
  const [farmId, setFarmId] = useState(start?.farmId ?? '')
  const [action, setAction] = useState<SetupAction>(start?.action ?? 'event')
  const [zoneId, setZoneId] = useState('')
  const [lines, setLines] = useState<IrrigationLine[]>([])
  const [history, setHistory] = useState<ZoneAttribute[]>([])
  const [soilHistory, setSoilHistory] = useState<SoilTest[]>([])
  const [saved, setSaved] = useState(0)
  const [err, setErr] = useState('')
  const [powerChoices, setPowerChoices] = useState<Choices>({})
  const [powerError, setPowerError] = useState('')
  const [opsMsg, setOpsMsg] = useState('')
  const [opsErr, setOpsErr] = useState('')
  const farm = farms.find((f) => f.id === (farmId || farms[0]?.id))
  const id = farm?.id ?? ''
  const actions = (Object.keys(SETUP) as SetupAction[]).filter((a) => atLeast(farm?.role, SETUP[a].role))
  const active = actions.includes(action) ? action : actions[0]

  useEffect(() => {
    let current = true
    setLines([]); setErr(''); setZoneId('')
    if (id) api.irrigationLines(id).then((l) => { if (current) setLines(l) })
      .catch((e: unknown) => { if (current) setErr(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [id])

  useEffect(() => {
    let current = true
    setHistory([])
    if (id && zoneId && active === 'attributes') {
      api.zoneAttributes(id, zoneId).then((h) => { if (current) setHistory(h) }).catch(() => {})
    }
    return () => { current = false }
  }, [id, zoneId, active, saved])

  useEffect(() => {
    let current = true
    setSoilHistory([])
    if (id && zoneId && active === 'soilTest') {
      api.soilTests(id, zoneId).then((rows) => { if (current) setSoilHistory(rows) }).catch(() => {})
    }
    return () => { current = false }
  }, [id, zoneId, active, saved])

  useEffect(() => {
    let current = true
    setPowerChoices({}); setPowerError('')
    if (!id || (active !== 'powerLimit' && active !== 'powerLoad')) return
    Promise.all([api.powerSupplies(id), active === 'powerLoad' ? api.pumps(id) : []])
      .then(([supplies, pumps]) => {
        if (current) setPowerChoices({
          supplyId: supplies.map((s) => [s.id, `${s.code} · ${s.name}`]),
          pumpId: pumps.map((p) => [p.id, `${p.code} · ${p.name}`]),
        })
      })
      .catch((e: unknown) => { if (current) setPowerError(e instanceof Error ? e.message : String(e)) })
    return () => { current = false }
  }, [id, active])

  const eligibleLines = active === 'lineAttributes' ? lines : lines.filter((l) => l.zoneId === zoneId)
  const choices: Choices = {
    ...powerChoices,
    zoneId: zones.filter((z) => z.farmId === id).map((z): [string, string] => [z.id, `${z.code} · ${z.name}`]),
    irrigationLineId: [...new Map(eligibleLines.map((l) => [l.lineId, `${l.code} · ${l.name}`])).entries()],
  }

  return (
    <section className="page">
      <h2>{t(locale, 'setup.heading')}</h2>
      <div className="mb-3 flex flex-wrap items-end gap-3">
        {farms.length > 1 && <label>{t(locale, 'gis.farm')}
          <select value={id} onChange={(e) => setFarmId(e.target.value)}>
            {farms.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
          </select>
        </label>}
        {farm && atLeast(farm.role, 'manager') && onOpenWizard && (
          <Button type="button" variant="secondary" onClick={() => onOpenWizard(farm)}>
            {t(locale, 'wizard.openButton')}
          </Button>
        )}
        {farm?.role === 'owner' && onAddFarm && (
          <Button type="button" variant="secondary" onClick={onAddFarm}>
            {t(locale, 'wizard.addFarmButton')}
          </Button>
        )}
      </div>
      {err && <Notice tone="error">{err}</Notice>}
      {powerError && <Notice tone="error">{powerError}</Notice>}
      {!active ? <p>{t(locale, 'form.noAccess')}</p> : (
        <>
          <SegmentedTabs label={t(locale, 'setup.heading')} value={active} onChange={(a) => { setAction(a); setZoneId('') }}
            tabs={actions.map((a) => ({ id: a, label: t(locale, `setup.action.${a}`) }))} />
          <p className="muted my-3">{t(locale, `setup.help.${active}`)}</p>
          {active === 'location' && farm && (
            <>
              <p className="muted">
                {t(locale, 'setup.current', {
                  lat: farm.latitude ?? '—', lon: farm.longitude ?? '—', elevation: farm.elevationM ?? '—',
                })}
              </p>
              <FarmProvinceField farm={farm} locale={locale} onSaved={onSaved} />
            </>
          )}
          <Card className="mb-4">
          {active === 'treatment' && farm ? (
            <CropTreatmentForm
              key={`${id}:treatment`}
              farmId={id}
              organizationId={farm.organizationId}
              zones={zones.filter((z) => z.farmId === id)}
              locale={locale}
              initialZoneId={zoneId}
              onZoneChange={(z) => setZoneId(z)}
              onSaved={() => {
                setSaved((n) => n + 1)
                onSaved()
              }}
            />
          ) : (
            <ApiForm
              key={`${id}:${active}`}
              prefix="setup.field"
              fields={SETUP[active].fields}
              locale={locale}
              choices={choices}
              initial={zoneId ? { zoneId } : {}}
              ready={active === 'location' ? locationReady : active === 'soilTest' ? soilTestReady : active === 'plan' ? (body) =>
                planReady(body) && (!body.irrigationLineId || choices.irrigationLineId.some(([line]) => line === body.irrigationLineId))
                : undefined}
              onValues={(v) => setZoneId(v.zoneId ?? '')}
              onSubmit={async (body, key) => {
                await api.setup(id, active, body, key)
                setSaved((n) => n + 1)
                onSaved()
              }}
            />
          )}
          </Card>
          {active === 'plan' && (
            <IrrigationPlans key={id} farmId={id} locale={locale} revision={saved} zoneId={zoneId}
              zones={choices.zoneId} lines={lines} onCancelled={onSaved} />
          )}
          {soilHistory.length > 0 && active === 'soilTest' && (
            <>
              <h3>{t(locale, 'setup.soilHistory')}</h3>
              <TableCard className="bench-table">
                <thead>
                  <tr>{['sampleDate', 'ecEDsM', 'availableN', 'availableP', 'availableK', 'organicN', 'quality'].map((k) =>
                    <th key={k}>{t(locale, `setup.field.${k}`)}</th>)}</tr>
                </thead>
                <tbody>
                  {soilHistory.map((s) => (
                    <tr key={s.id}>
                      <td>{s.sampleDate}</td>
                      <td>{s.ecEDsM ?? '—'}</td>
                      <td>{s.availableNKgHa ?? '—'}</td>
                      <td>{s.availablePKgHa ?? '—'}</td>
                      <td>{s.availableKKgHa ?? '—'}</td>
                      <td>{s.organicNKgHa ?? '—'}</td>
                      <td>{s.quality}</td>
                    </tr>
                  ))}
                </tbody>
              </TableCard>
            </>
          )}
          {history.length > 0 && (
            <>
              <h3>{t(locale, 'setup.history')}</h3>
              <TableCard className="bench-table">
                <thead>
                  <tr>{['effectiveFrom', 'exposureIndex', 'fCover', 'notes'].map((k) => <th key={k}>{t(locale, `setup.field.${k}`)}</th>)}</tr>
                </thead>
                <tbody>
                  {history.map((h) => (
                    <tr key={h.id}><td>{h.effectiveFrom}</td><td>{h.exposureIndex}</td><td>{h.fCover}</td><td>{h.notes ?? '—'}</td></tr>
                  ))}
                </tbody>
              </TableCard>
            </>
          )}
        </>
      )}
      {farm && atLeast(farm.role, 'supervisor') && (
        <div className="mt-6 space-y-4">
          {opsMsg && <p role="status" className="m-0"><strong>{opsMsg}</strong></p>}
          {opsErr && <Notice tone="error">{opsErr}</Notice>}
          {atLeast(farm.role, 'manager') && (
            <Card>
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div>
                  <h3 className="m-0">{t(locale, 'batchActivate.heading')}</h3>
                  <p className="muted m-0">{t(locale, 'batchActivate.help')}</p>
                </div>
                <div className="flex flex-wrap gap-2">
                  <Button
                    type="button"
                    variant="secondary"
                    onClick={() => {
                      setOpsMsg(''); setOpsErr('')
                      api.activateDueBatches(id)
                        .then((r) => {
                          setOpsMsg(t(locale, 'batchActivate.result', { activated: r.activatedCount, skipped: r.skippedConflictCount }))
                          onSaved()
                        })
                        .catch((e: unknown) => setOpsErr(e instanceof Error ? e.message : String(e)))
                    }}
                  >
                    {t(locale, 'batchActivate.action')}
                  </Button>
                  {farm.role === 'owner' && (
                    <Button
                      type="button"
                      variant="secondary"
                      onClick={() => {
                        setOpsMsg(''); setOpsErr('')
                        api.provisionDemoFarm(farm.organizationId)
                          .then((r) => {
                            setOpsMsg(t(locale, 'demoFarm.created', { name: r.name }))
                            onSaved()
                          })
                          .catch((e: unknown) => setOpsErr(e instanceof Error ? e.message : String(e)))
                      }}
                    >
                      {t(locale, 'demoFarm.create')}
                    </Button>
                  )}
                </div>
              </div>
            </Card>
          )}
          <AssetLifecycleCard
            farmId={id}
            locale={locale}
            canEdit={atLeast(farm.role, 'manager')}
            onChanged={onSaved}
          />
          {atLeast(farm.role, 'manager') && (
            <OnboardingImportCard
              farmId={id}
              locale={locale}
              canImport={atLeast(farm.role, 'manager')}
              onImported={onSaved}
            />
          )}
        </div>
      )}
    </section>
  )
}
