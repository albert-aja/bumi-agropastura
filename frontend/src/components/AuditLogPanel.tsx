import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { downloadCsv } from '../lib/csv'
import { farmTodayIso } from '../lib/farmDate'
import { fmtDate, localeTag } from '../lib/locale'
import type { AuditLogEntry, Farm } from '../types/api'
import OutboxAdminPanel from './OutboxAdminPanel'
import { Badge, Button, Card, DataTable, EmptyState, Notice, Pagination, SectionHeader } from './ui'

function fmtDateTime(iso: string | null | undefined, locale: Locale): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return fmtDate(iso, locale)
  return d.toLocaleString(localeTag(locale), { dateStyle: 'medium', timeStyle: 'short' })
}

const ENTITY_TYPES = [
  'alert_transition',
  'fertilizer_transition',
  'inventory_ledger',
  'lot_hold',
  'aqua_profile_change',
  'loss_decision',
  'calculation_run',
  'irrigation_approval',
  'module_change',
  'team_change',
] as const

const PAGE_SIZE = 25

export default function AuditLogPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [tab, setTab] = useState<'audit' | 'outbox'>('audit')
  const [items, setItems] = useState<AuditLogEntry[]>([])
  const [total, setTotal] = useState(0)
  const [page, setPage] = useState(1)
  const [entityType, setEntityType] = useState('')
  const [action, setAction] = useState('')
  const [actorId, setActorId] = useState('')
  const [from, setFrom] = useState('')
  const [to, setTo] = useState('')
  const [expandedId, setExpandedId] = useState<string | null>(null)
  const [loading, setLoading] = useState(false)
  const [err, setErr] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setErr('')
    try {
      const res = await api.auditLog(farm.id, {
        from: from || undefined,
        to: to || undefined,
        actorId: actorId.trim() || undefined,
        entityType: entityType || undefined,
        action: action.trim() || undefined,
        limit: PAGE_SIZE,
        offset: (page - 1) * PAGE_SIZE,
      })
      setItems(res.items)
      setTotal(res.total)
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
      setItems([])
      setTotal(0)
    } finally {
      setLoading(false)
    }
  }, [farm.id, from, to, actorId, entityType, action, page])

  useEffect(() => { void load() }, [load])

  const resetFilters = () => {
    setEntityType('')
    setAction('')
    setActorId('')
    setFrom('')
    setTo('')
    setPage(1)
  }

  const today = farmTodayIso(farm.timezone)

  const exportCsv = () => {
    downloadCsv(
      `audit-log-${farm.code}-${today}.csv`,
      items.map((entry) => ({
        [t(locale, 'audit.colTime')]: fmtDateTime(entry.occurredAt, locale),
        [t(locale, 'audit.colType')]: t(locale, `audit.type.${entry.entityType}`),
        [t(locale, 'audit.colAction')]: entry.action,
        [t(locale, 'audit.colActor')]: entry.actorEmail ?? (entry.actorType === 'system' ? t(locale, 'audit.system') : (entry.actorUserId ?? '—')),
        [t(locale, 'audit.colDetail')]: entry.detail ?? '—',
        [t(locale, 'audit.colReason')]: entry.reason ?? '—',
        [t(locale, 'audit.entityId')]: entry.entityId,
        [t(locale, 'audit.fromValue')]: entry.fromValue ?? '—',
        [t(locale, 'audit.toValue')]: entry.toValue ?? '—',
      })),
    )
  }

  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE))

  return (
    <section className="page">
      <div className="flex gap-2 mb-4" role="tablist">
        <Button
          role="tab"
          aria-selected={tab === 'audit'}
          variant={tab === 'audit' ? 'primary' : 'secondary'}
          onClick={() => setTab('audit')}
        >
          {t(locale, 'outbox.tabAudit')}
        </Button>
        <Button
          role="tab"
          aria-selected={tab === 'outbox'}
          variant={tab === 'outbox' ? 'primary' : 'secondary'}
          onClick={() => setTab('outbox')}
        >
          {t(locale, 'outbox.tabOutbox')}
        </Button>
      </div>
      {tab === 'outbox' ? (
        <OutboxAdminPanel farm={farm} locale={locale} />
      ) : (
        <>
      <SectionHeader title={t(locale, 'audit.heading')} />
      <p className="muted mb-3">{t(locale, 'audit.subtitle', { farm: farm.name })}</p>

      <Card className="mb-4">
        <div className="filter-row">
          <label>
            {t(locale, 'audit.entityType')}
            <select value={entityType} onChange={(e) => { setEntityType(e.target.value); setPage(1) }}>
              <option value="">{t(locale, 'audit.allTypes')}</option>
              {ENTITY_TYPES.map((et) => (
                <option key={et} value={et}>{t(locale, `audit.type.${et}`)}</option>
              ))}
            </select>
          </label>
          <label>
            {t(locale, 'audit.action')}
            <input
              type="text"
              value={action}
              placeholder={t(locale, 'audit.actionPlaceholder')}
              onChange={(e) => { setAction(e.target.value); setPage(1) }}
            />
          </label>
          <label>
            {t(locale, 'audit.actorId')}
            <input
              type="text"
              value={actorId}
              placeholder={t(locale, 'audit.actorPlaceholder')}
              onChange={(e) => { setActorId(e.target.value); setPage(1) }}
            />
          </label>
          <label>
            {t(locale, 'workspace.fromDate')}
            <input type="date" value={from} max={today} onChange={(e) => { setFrom(e.target.value); setPage(1) }} />
          </label>
          <label>
            {t(locale, 'workspace.toDate')}
            <input type="date" value={to} max={today} onChange={(e) => { setTo(e.target.value); setPage(1) }} />
          </label>
          <Button onClick={resetFilters}>{t(locale, 'audit.reset')}</Button>
          <Button disabled={items.length === 0} onClick={exportCsv}>{t(locale, 'audit.exportCsv')}</Button>
        </div>
      </Card>

      {err && <Notice tone="error">{err}</Notice>}

      {!loading && items.length === 0 ? (
        <EmptyState>{t(locale, 'audit.empty')}</EmptyState>
      ) : (
        <Card>
          <DataTable>
            <thead>
              <tr>
                <th>{t(locale, 'audit.colTime')}</th>
                <th>{t(locale, 'audit.colType')}</th>
                <th>{t(locale, 'audit.colAction')}</th>
                <th>{t(locale, 'audit.colActor')}</th>
                <th>{t(locale, 'audit.colDetail')}</th>
                <th>{t(locale, 'audit.colReason')}</th>
              </tr>
            </thead>
            <tbody>
              {items.map((entry) => {
                const open = expandedId === entry.id
                return (
                  <tr
                    key={`${entry.entityType}:${entry.id}`}
                    className="cursor-pointer"
                    onClick={() => setExpandedId(open ? null : entry.id)}
                  >
                    <td>{fmtDateTime(entry.occurredAt, locale)}</td>
                    <td><Badge tone="INFO">{t(locale, `audit.type.${entry.entityType}`)}</Badge></td>
                    <td>
                      {entry.action}
                      {open && (
                        <div className="muted text-xs mt-1">
                          <div>{t(locale, 'audit.entityId')}: <code>{entry.entityId}</code></div>
                          {entry.fromValue != null && <div>{t(locale, 'audit.fromValue')}: {entry.fromValue}</div>}
                          {entry.toValue != null && <div>{t(locale, 'audit.toValue')}: {entry.toValue}</div>}
                        </div>
                      )}
                    </td>
                    <td>{entry.actorEmail ?? (entry.actorType === 'system' ? t(locale, 'audit.system') : (entry.actorUserId ?? '—'))}</td>
                    <td>{entry.detail ?? '—'}</td>
                    <td>{entry.reason ?? '—'}</td>
                  </tr>
                )
              })}
            </tbody>
          </DataTable>
          {pages > 1 && (
            <div className="mt-3">
              <Pagination page={page} pages={pages} onChange={setPage} locale={locale} />
            </div>
          )}
        </Card>
      )}
        </>
      )}
    </section>
  )
}
