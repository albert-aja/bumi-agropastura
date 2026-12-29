import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { farmLocalDate } from '../lib/dates'
import { fmtDate, fmtNum } from '../lib/locale'
import {
  MANURE, NEEDS_DIGESTER, RETIRE_FIELDS, VOID_LOG_FIELDS, defaultPeriod, gasReady, lotsFor, manureActions, recordId,
  type ManureAction,
} from '../lib/manure'
import type { Body } from '../lib/forms'
import { atLeast } from '../lib/roles'
import type { BiogasSummary, Digester, Farm, GasLog, LivestockBlock, ManureLot, Pen } from '../types/api'
import { Badge, Button, Card, EmptyState, KpiCard, Modal, Notice, PageHeader, SectionHeader, SegmentedTabs, TableCard } from './ui'
import ApiForm, { type Choices } from './ApiForm'
import BiogasValueCard from './BiogasValueCard'
import { LabelSheet } from './LabelsPanel'

const message = (e: unknown) => (e instanceof Error ? e.message : String(e))

interface Stock { lots: ManureLot[]; digesters: Digester[]; pens: Pen[]; blocks: LivestockBlock[] }
interface Period { key: string; summary: BiogasSummary; logs: GasLog[] }

/** Manure stock, digesters and the gas and electricity log. Mount with `key={farm.id}` so a farm switch starts clean. */
export default function ManurePanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const today = farmLocalDate(farm.timezone)
  const [stock, setStock] = useState<Stock | null>(null)
  const [period, setPeriod] = useState<Period | null>(null)
  const [showUsed, setShowUsed] = useState(false)
  const [picked, setPicked] = useState('')
  const [from, setFrom] = useState(defaultPeriod(today).from)
  const [to, setTo] = useState(today)
  const [action, setAction] = useState<ManureAction>('collect')
  const [voiding, setVoiding] = useState<GasLog | null>(null)
  const [retiring, setRetiring] = useState(false)
  const [labelLot, setLabelLot] = useState<ManureLot | null>(null)
  const [error, setError] = useState('')
  const [periodError, setPeriodError] = useState('')
  const [revision, setRevision] = useState(0)

  const actions = manureActions(farm.role)
  const active = actions.includes(action) ? action : actions[0]
  const canManage = atLeast(farm.role, 'supervisor')
  const digesters = stock?.digesters ?? []
  const digester = digesters.find((d) => d.id === picked) ?? digesters[0]
  const digesterId = digester?.id ?? ''
  const badRange = Boolean(from && to && from > to)
  const periodKey = digesterId && from && to && !badRange ? `${digesterId}:${from}:${to}` : ''
  const shown = period && period.key === periodKey ? period : null

  useEffect(() => {
    let current = true
    setError('')
    Promise.all([api.manureLots(farm.id, !showUsed), api.digesters(farm.id), api.pens(farm.id),
      api.livestockBlocks(farm.id)])
      .then(([lots, found, pens, blocks]) => { if (current) setStock({ lots, digesters: found, pens, blocks }) })
      .catch((e: unknown) => { if (current) { setStock(null); setError(message(e)) } })
    return () => { current = false }
  }, [farm.id, showUsed, revision])

  useEffect(() => {
    if (!periodKey) return
    let current = true
    setPeriodError('')
    Promise.all([api.biogasSummary(farm.id, digesterId, from, to), api.gasLogs(farm.id, digesterId, from, to)])
      .then(([summary, logs]) => { if (current) setPeriod({ key: periodKey, summary, logs }) })
      .catch((e: unknown) => { if (current) { setPeriod(null); setPeriodError(message(e)) } })
    return () => { current = false }
  }, [farm.id, periodKey, revision])

  // only the label prints while this class is on
  useEffect(() => {
    if (!labelLot) return
    document.body.classList.add('printing-label')
    return () => document.body.classList.remove('printing-label')
  }, [labelLot])

  const reload = () => setRevision((n) => n + 1)
  const num = (value: number | null) => fmtNum(value, locale, 4)
  const digesterName = (d: Digester) =>
    `${d.code} · ${d.name}${d.retiredOn ? ` (${t(locale, 'manure.retired')})` : ''}`
  const source = (lot: ManureLot) => {
    const found = lot.digesterId
      ? digesters.find((d) => d.id === lot.digesterId)
      : stock?.pens.find((p) => p.id === lot.penId)
    return found ? `${found.code} · ${found.name}` : '—'
  }
  const left = (lot: ManureLot) => `${num(lot.onHand)} / ${num(lot.quantity)} ${lot.uomCode}`

  const choices: Choices = {
    penId: (stock?.pens ?? []).map((p) => [p.id, `${p.code} · ${p.name}`]),
    lotId: (active ? lotsFor(active, stock?.lots ?? []) : [])
      .map((l) => [l.id, `${l.lotCode} · ${num(l.onHand)} ${l.uomCode}`]),
    blockId: (stock?.blocks ?? []).map((b) => [b.id, `${b.code} · ${b.name}`]),
  }

  const submit = async (body: Body, key: string) => {
    const { lotId, ...rest } = body
    const lot = String(lotId)
    const withId = { id: recordId(key), ...rest }
    if (active === 'collect') await api.manureCollect(farm.id, withId)
    if (active === 'spread') await api.spreadManure(farm.id, lot, withId)
    if (active === 'feed') await api.feedDigester(farm.id, digesterId, { ...withId, lotId })
    if (active === 'digestate') await api.takeDigestate(farm.id, digesterId, withId)
    if (active === 'gas') await api.logGas(farm.id, digesterId, withId)
    if (active === 'digester') await api.createDigester(farm.id, body)
    if (active === 'discard') await api.manureDiscard(farm.id, lot, withId)
    if (active === 'release') await api.manureRelease(farm.id, lot, rest)
    if (active === 'void') await api.manureVoid(farm.id, lot, rest)
    reload()
  }

  const head = (keys: string[]) => <thead><tr>{keys.map((k) => <th key={k}>{t(locale, `manure.col.${k}`)}</th>)}</tr></thead>
  const summary = shown?.summary
  const kpis: [string, number | null | undefined][] = [
    ['gasM3', summary?.gasM3], ['electricityKwh', summary?.electricityKwh], ['fedKg', summary?.fedKg],
    ['fedL', summary?.fedL], ['digestateKg', summary?.digestateKg], ['digestateL', summary?.digestateL],
    ['gasPerFedKg', summary?.gasPerFedKg], ['daysLogged', summary?.daysLogged],
  ]
  const dateField = actions.length > 0 && active
    ? MANURE[active].fields.find((f) => f.kind === 'date')?.key : undefined

  return (
    <section className="page">
      <PageHeader title={t(locale, 'manure.heading')} />
      {error && <Notice tone="error">{error} <Button onClick={reload}>{t(locale, 'sensors.retry')}</Button></Notice>}
      {!stock && !error && <p role="status">{t(locale, 'ui.loading')}</p>}

      <SectionHeader title={t(locale, 'manure.stock')} actions={
        <label className="map-inline-check">
          <input type="checkbox" checked={showUsed} onChange={(e) => setShowUsed(e.target.checked)} />
          {t(locale, 'manure.showUsed')}
        </label>
      } />
      {stock && (stock.lots.length === 0 ? <EmptyState>{t(locale, 'manure.noLots')}</EmptyState> : (
        <TableCard>
          {head(['lot', 'from', 'date', 'left', 'npk', 'status', 'label'])}
          <tbody>
            {stock.lots.map((lot) => (
              <tr key={lot.id}>
                <td>{lot.lotCode}{lot.note && <><br /><span className="muted">{lot.note}</span></>}</td>
                <td>{source(lot)}</td>
                <td>{fmtDate(lot.collectedOn, locale)}</td>
                <td>{left(lot)}<br /><span className="muted">{t(locale, `opt.basis.${lot.basis}`)}</span></td>
                <td>{num(lot.nPct)} / {num(lot.pPct)} / {num(lot.kPct)}</td>
                <td>
                  {lot.kind === 'digestate' && <Badge>{t(locale, 'manure.digestate')}</Badge>}
                  {lot.held && <Badge tone="WARNING">{t(locale, 'manure.held')}</Badge>}
                  {lot.voided && <Badge tone="CRITICAL">{t(locale, 'manure.voided')}</Badge>}
                </td>
                <td>{!lot.voided && <Button onClick={() => setLabelLot(lot)}>{t(locale, 'manure.qr')}</Button>}</td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      ))}

      {stock && <>
        <SectionHeader title={t(locale, 'manure.digesters')} />
        {!digester ? <EmptyState>{t(locale, 'manure.noDigester')}</EmptyState> : <>
          <div className="mb-3 flex flex-wrap items-end gap-3">
            <label>{t(locale, 'manure.digester')}
              <select value={digesterId} onChange={(e) => { setPicked(e.target.value); setVoiding(null); setRetiring(false) }}>
                {digesters.map((d) => <option key={d.id} value={d.id}>{digesterName(d)}</option>)}
              </select>
            </label>
            <label>{t(locale, 'manure.from')}<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} /></label>
            <label>{t(locale, 'manure.to')}<input type="date" value={to} onChange={(e) => setTo(e.target.value)} /></label>
            {canManage && !digester.retiredOn && <Button onClick={() => setRetiring(true)}>{t(locale, 'manure.retire')}</Button>}
          </div>
          <p className="muted">
            {t(locale, 'manure.digesterInfo', { volume: num(digester.volumeM3), days: digester.retentionDays })}
            {digester.retiredOn && ` ${t(locale, 'manure.retiredOn', { date: fmtDate(digester.retiredOn, locale) })}`}
          </p>
          {digester.outputDrop && (
            <p>
              <Badge tone="WARNING">{t(locale, 'biogas.drop.badge', { pct: num(digester.outputDrop.dropPct) })}</Badge>{' '}
              {t(locale, 'biogas.drop.detail', {
                recent: num(digester.outputDrop.recentAvgM3), baseline: num(digester.outputDrop.baselineAvgM3),
              })}
            </p>
          )}
          {badRange && <Notice tone="error">{t(locale, 'manure.badRange')}</Notice>}
          {periodError && <Notice tone="error">{periodError} <Button onClick={reload}>{t(locale, 'sensors.retry')}</Button></Notice>}
          <div className="kpi-grid">
            {kpis.map(([key, value]) => (
              <KpiCard key={key} label={t(locale, `manure.kpi.${key}`)} value={fmtNum(value, locale, 4)} />
            ))}
          </div>
          {shown && (shown.logs.length === 0 ? <EmptyState>{t(locale, 'manure.noLogs')}</EmptyState> : (
            <TableCard>
              {head(['date', 'gas', 'kwh', 'use', 'note', 'status'])}
              <tbody>
                {shown.logs.map((log) => (
                  <tr key={log.id}>
                    <td>{fmtDate(log.loggedOn, locale)}</td>
                    <td>{num(log.gasM3)}</td>
                    <td>{num(log.electricityKwh)}</td>
                    <td>{log.gasUse ? t(locale, `opt.gasUse.${log.gasUse}`) : '—'}</td>
                    <td>{log.note ?? '—'}</td>
                    <td>
                      {log.voided ? <Badge tone="CRITICAL">{t(locale, 'manure.voided')}</Badge>
                        : canManage && <Button onClick={() => setVoiding(log)}>{t(locale, 'manure.action.void')}</Button>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </TableCard>
          ))}
        </>}
      </>}

      {stock && canManage && periodKey && (
        <BiogasValueCard farm={farm} from={from} to={to} today={today} revision={revision} locale={locale} />
      )}

      {stock && active && <>
        <SectionHeader title={t(locale, 'manure.actions')} />
        <SegmentedTabs label={t(locale, 'manure.actions')} value={active} onChange={setAction}
          tabs={actions.map((a) => ({ id: a, label: t(locale, `manure.action.${a}`) }))} />
        <p className="muted my-3">{t(locale, `manure.help.${active}`)}</p>
        {NEEDS_DIGESTER.includes(active) && !digester ? <EmptyState>{t(locale, 'manure.noDigester')}</EmptyState> : (
          <Card className="mb-4">
            {NEEDS_DIGESTER.includes(active) && digester && <p>{t(locale, 'manure.digester')}: {digesterName(digester)}</p>}
            <ApiForm
              key={`${active}:${NEEDS_DIGESTER.includes(active) ? digesterId : ''}`}
              prefix="manure.field"
              fields={MANURE[active].fields}
              initial={dateField ? { [dateField]: today } : undefined}
              choices={choices}
              locale={locale}
              ready={active === 'gas' ? gasReady : undefined}
              confirm={active === 'release' ? () => t(locale, 'ui.confirmReleaseManure') : undefined}
              onSubmit={submit}
            />
          </Card>
        )}
      </>}

      {labelLot && (
        <Modal title={t(locale, 'manure.qr')} closeLabel={t(locale, 'manure.close')} onClose={() => setLabelLot(null)}>
          <LabelSheet type="manure_lot" locale={locale} labels={[{
            id: labelLot.id, title: labelLot.lotCode,
            code: `${source(labelLot)} · ${fmtDate(labelLot.collectedOn, locale)}`,
          }]} />
          <Button variant="primary" onClick={() => window.print()}>{t(locale, 'manure.print')}</Button>
        </Modal>
      )}
      {voiding && (
        <Modal title={t(locale, 'manure.voidLog', { date: fmtDate(voiding.loggedOn, locale) })}
          closeLabel={t(locale, 'manure.close')} onClose={() => setVoiding(null)}>
          <ApiForm key={voiding.id} prefix="manure.field" fields={VOID_LOG_FIELDS} locale={locale}
            onSubmit={async (body) => { await api.voidGasLog(farm.id, voiding.id, body); setVoiding(null); reload() }} />
        </Modal>
      )}
      {retiring && digester && (
        <Modal title={`${t(locale, 'manure.retire')}: ${digester.code}`} closeLabel={t(locale, 'manure.close')}
          onClose={() => setRetiring(false)}>
          <ApiForm prefix="manure.field" fields={RETIRE_FIELDS} initial={{ retiredOn: today }} locale={locale}
            onSubmit={async (body) => { await api.retireDigester(farm.id, digesterId, body); setRetiring(false); reload() }} />
        </Modal>
      )}
    </section>
  )
}
