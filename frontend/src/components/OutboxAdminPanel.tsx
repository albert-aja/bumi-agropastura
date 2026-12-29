import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { fmtDate, localeTag } from '../lib/locale'
import { ui } from '../theme/colors'
import type { Farm, OutboxEvent } from '../types/api'
import { Badge, Button, Card, DataTable, EmptyState, Notice, Pagination, SectionHeader } from './ui'

const STATUS_OPTIONS = ['failed', 'pending', 'published', 'all'] as const
const PAGE_SIZE = 25

function fmtDateTime(iso: string | null | undefined, locale: Locale): string {
  if (!iso) return '—'
  const d = new Date(iso)
  if (Number.isNaN(d.getTime())) return fmtDate(iso, locale)
  return d.toLocaleString(localeTag(locale), { dateStyle: 'medium', timeStyle: 'short' })
}

function statusTone(status: OutboxEvent['status']): 'CRITICAL' | 'WARN' | 'OK' {
  if (status === 'failed') return 'CRITICAL'
  if (status === 'pending') return 'WARN'
  return 'OK'
}

export function OutboxAdminView({
  farm,
  locale,
  items,
  total,
  page,
  status,
  eventType,
  loading = false,
  retryingId = null,
  error = '',
  notice = '',
  onStatusChange,
  onEventTypeChange,
  onPageChange,
  onRefresh,
  onRetry,
}: {
  farm: Farm
  locale: Locale
  items: OutboxEvent[]
  total: number
  page: number
  status: (typeof STATUS_OPTIONS)[number]
  eventType: string
  loading?: boolean
  retryingId?: string | null
  error?: string
  notice?: string
  onStatusChange: (s: (typeof STATUS_OPTIONS)[number]) => void
  onEventTypeChange: (v: string) => void
  onPageChange: (p: number) => void
  onRefresh: () => void
  onRetry: (ev: OutboxEvent) => void
}) {
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE))

  return (
    <div className="space-y-4">
      <SectionHeader title={t(locale, 'outbox.heading')} />
      <p className="muted mb-3">{t(locale, 'outbox.subtitle', { farm: farm.name })}</p>

      <Card className="mb-4">
        <div className="filter-row">
          <label>
            {t(locale, 'outbox.statusLabel')}
            <select
              value={status}
              onChange={(e) => onStatusChange(e.target.value as (typeof STATUS_OPTIONS)[number])}
            >
              {STATUS_OPTIONS.map((opt) => (
                <option key={opt} value={opt}>
                  {t(locale, `outbox.status.${opt}`)}
                </option>
              ))}
            </select>
          </label>
          <label>
            {t(locale, 'outbox.eventTypeLabel')}
            <input
              type="text"
              value={eventType}
              placeholder={t(locale, 'outbox.eventTypePlaceholder')}
              onChange={(e) => onEventTypeChange(e.target.value)}
            />
          </label>
          <Button onClick={onRefresh} disabled={loading}>
            {t(locale, 'outbox.refresh')}
          </Button>
        </div>
      </Card>

      {error && <Notice tone="error">{error}</Notice>}
      {notice && (
        <div
          role="status"
          style={{
            backgroundColor: ui.okSoft,
            color: ui.ok,
            border: `1px solid ${ui.okDot}`,
            borderRadius: '0.5rem',
            padding: '0.625rem 0.875rem',
            fontSize: '0.875rem',
          }}
        >
          {notice}
        </div>
      )}

      {!loading && items.length === 0 ? (
        <EmptyState>{t(locale, 'outbox.empty')}</EmptyState>
      ) : (
        <Card>
          <DataTable>
            <thead>
              <tr>
                <th>{t(locale, 'outbox.colEvent')}</th>
                <th>{t(locale, 'outbox.colTarget')}</th>
                <th>{t(locale, 'outbox.colStatus')}</th>
                <th>{t(locale, 'outbox.colAttempts')}</th>
                <th>{t(locale, 'outbox.colError')}</th>
                <th>{t(locale, 'outbox.colTime')}</th>
                <th>{t(locale, 'outbox.colAction')}</th>
              </tr>
            </thead>
            <tbody>
              {items.map((ev) => (
                <tr key={ev.id}>
                  <td>
                    <div className="font-medium">{ev.eventType}</div>
                    <div className="muted text-xs"><code>{ev.id}</code></div>
                  </td>
                  <td>
                    <div>{ev.aggregateType}</div>
                    <div className="muted text-xs"><code>{ev.aggregateId}</code></div>
                  </td>
                  <td>
                    <Badge tone={statusTone(ev.status)}>
                      {t(locale, `outbox.status.${ev.status}`)}
                    </Badge>
                  </td>
                  <td>{ev.attemptCount}</td>
                  <td style={{ maxWidth: '18rem', wordBreak: 'break-word' }}>
                    {ev.lastError ?? '—'}
                  </td>
                  <td>
                    <div>{fmtDateTime(ev.createdAt, locale)}</div>
                    <div className="muted text-xs">
                      {fmtDateTime(ev.status === 'published' ? ev.publishedAt : ev.nextAttemptAt, locale)}
                    </div>
                  </td>
                  <td>
                    {ev.status === 'failed' ? (
                      <Button
                        variant="primary"
                        disabled={retryingId === ev.id}
                        onClick={() => onRetry(ev)}
                      >
                        {retryingId === ev.id ? t(locale, 'outbox.retrying') : t(locale, 'outbox.retry')}
                      </Button>
                    ) : (
                      <span className="muted">—</span>
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </DataTable>
          {pages > 1 && (
            <div className="mt-3">
              <Pagination page={page} pages={pages} onChange={onPageChange} locale={locale} />
            </div>
          )}
        </Card>
      )}
    </div>
  )
}

export default function OutboxAdminPanel({ farm, locale }: { farm: Farm; locale: Locale }) {
  const [items, setItems] = useState<OutboxEvent[]>([])
  const [total, setTotal] = useState(0)
  const [page, setPage] = useState(1)
  const [status, setStatus] = useState<(typeof STATUS_OPTIONS)[number]>('failed')
  const [eventType, setEventType] = useState('')
  const [loading, setLoading] = useState(false)
  const [retryingId, setRetryingId] = useState<string | null>(null)
  const [err, setErr] = useState('')
  const [notice, setNotice] = useState('')

  const load = useCallback(async () => {
    setLoading(true)
    setErr('')
    try {
      const res = await api.outboxEvents(farm.id, {
        status,
        eventType: eventType.trim() || undefined,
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
  }, [farm.id, status, eventType, page])

  useEffect(() => {
    void load()
  }, [load])

  const handleRetry = async (ev: OutboxEvent) => {
    if (!window.confirm(t(locale, 'outbox.retryConfirm', { eventType: ev.eventType }))) {
      return
    }
    setRetryingId(ev.id)
    setErr('')
    setNotice('')
    try {
      await api.retryOutboxEvent(farm.id, ev.id)
      setNotice(t(locale, 'outbox.retrySuccess'))
      await load()
    } catch (e) {
      setErr(e instanceof Error ? e.message : String(e))
    } finally {
      setRetryingId(null)
    }
  }

  return (
    <OutboxAdminView
      farm={farm}
      locale={locale}
      items={items}
      total={total}
      page={page}
      status={status}
      eventType={eventType}
      loading={loading}
      retryingId={retryingId}
      error={err}
      notice={notice}
      onStatusChange={(s) => { setStatus(s); setPage(1) }}
      onEventTypeChange={(v) => { setEventType(v); setPage(1) }}
      onPageChange={setPage}
      onRefresh={() => void load()}
      onRetry={(ev) => void handleRetry(ev)}
    />
  )
}
