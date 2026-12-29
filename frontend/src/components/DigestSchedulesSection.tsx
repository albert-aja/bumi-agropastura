import { useState, type FormEvent } from 'react'
import { Mail, Play, Trash2 } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { fmtDate } from '../lib/locale'
import type { DigestDelivery, DigestSchedule } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, TableCard } from './ui'

export interface NewDigestInput {
  name: string
  format: 'csv' | 'pdf'
  cadence: 'daily' | 'weekly'
  sendHourLocal: number
  dayOfWeek: number | null
  recipientEmails: string[]
  thisFarmOnly: boolean
}

function statusTone(status: string | null): 'ok' | 'warn' | 'bad' | 'neutral' {
  if (status === 'sent') return 'ok'
  if (status === 'skipped_no_smtp') return 'warn'
  if (status === 'failed') return 'bad'
  return 'neutral'
}

/** Pure presentational section for manager+ advisory scheduled email digests. */
export function DigestSchedulesView({
  locale,
  schedules,
  deliveries,
  busy = false,
  error,
  onCreate,
  onToggle,
  onRunNow,
  onDelete,
}: {
  locale: Locale
  schedules: DigestSchedule[]
  deliveries: DigestDelivery[]
  busy?: boolean
  error?: string
  onCreate: (input: NewDigestInput) => void
  onToggle: (s: DigestSchedule) => void
  onRunNow: (scheduleId: string) => void
  onDelete: (scheduleId: string) => void
}) {
  const [name, setName] = useState('')
  const [format, setFormat] = useState<'csv' | 'pdf'>('csv')
  const [cadence, setCadence] = useState<'daily' | 'weekly'>('daily')
  const [hour, setHour] = useState('7')
  const [dayOfWeek, setDayOfWeek] = useState('1')
  const [emails, setEmails] = useState('')
  const [thisFarmOnly, setThisFarmOnly] = useState(false)

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault()
    const parsedEmails = emails.split(',').map((s) => s.trim()).filter(Boolean)
    if (!name.trim() || parsedEmails.length === 0) return
    const h = Math.max(0, Math.min(23, Number(hour) || 0))
    const dow = cadence === 'weekly' ? Math.max(1, Math.min(7, Number(dayOfWeek) || 1)) : null
    onCreate({ name: name.trim(), format, cadence, sendHourLocal: h, dayOfWeek: dow, recipientEmails: parsedEmails, thisFarmOnly })
    setName('')
    setEmails('')
  }

  return (
    <div className="stack">
      <Notice tone="warn">{t(locale, 'h6.digest.notice')}</Notice>
      {error && <Notice tone="error">{error}</Notice>}

      <Card className="mb-4">
        <div className="section-title mb-2 flex items-center gap-2">
          <Mail size={16} aria-hidden="true" />
          <strong>{t(locale, 'h6.digest.title')}</strong>
        </div>
        <form className="flex flex-wrap items-end gap-3" onSubmit={handleSubmit}>
          <label>
            {t(locale, 'h6.digest.name')}
            <input type="text" maxLength={120} value={name} onChange={(e) => setName(e.target.value)} required />
          </label>
          <label>
            {t(locale, 'h6.digest.format')}
            <select value={format} onChange={(e) => setFormat(e.target.value as 'csv' | 'pdf')}>
              <option value="csv">CSV</option>
              <option value="pdf">PDF</option>
            </select>
          </label>
          <label>
            {t(locale, 'h6.digest.cadence')}
            <select value={cadence} onChange={(e) => setCadence(e.target.value as 'daily' | 'weekly')}>
              <option value="daily">{t(locale, 'h6.digest.daily')}</option>
              <option value="weekly">{t(locale, 'h6.digest.weekly')}</option>
            </select>
          </label>
          <label>
            {t(locale, 'h6.digest.hour')}
            <input type="number" min={0} max={23} step={1} value={hour} onChange={(e) => setHour(e.target.value)} />
          </label>
          {cadence === 'weekly' && (
            <label>
              {t(locale, 'h6.digest.dayOfWeek')}
              <input type="number" min={1} max={7} step={1} value={dayOfWeek} onChange={(e) => setDayOfWeek(e.target.value)} />
            </label>
          )}
          <label>
            {t(locale, 'h6.digest.scope')}
            <select value={thisFarmOnly ? 'farm' : 'org'} onChange={(e) => setThisFarmOnly(e.target.value === 'farm')}>
              <option value="org">{t(locale, 'h6.digest.orgWide')}</option>
              <option value="farm">{t(locale, 'h6.digest.thisFarm')}</option>
            </select>
          </label>
          <label>
            {t(locale, 'h6.digest.recipients')}
            <input type="text" value={emails} onChange={(e) => setEmails(e.target.value)} placeholder="ops@example.com" required />
          </label>
          <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'h6.digest.create')}</Button>
        </form>
      </Card>

      {schedules.length === 0 ? (
        <EmptyState>{t(locale, 'h6.digest.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'h6.digest.name')}</th>
              <th>{t(locale, 'h6.digest.format')}</th>
              <th>{t(locale, 'h6.digest.cadence')}</th>
              <th>{t(locale, 'h6.digest.recipients')}</th>
              <th>{t(locale, 'h6.digest.lastStatus')}</th>
              <th>{t(locale, 'h6.digest.lastSent')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {schedules.map((s) => (
              <tr key={s.id}>
                <td>
                  <strong>{s.name}</strong>
                  <div className="muted text-xs">{s.farmName ?? t(locale, 'h6.digest.orgWide')}</div>
                </td>
                <td>{s.format.toUpperCase()}</td>
                <td>
                  {t(locale, s.cadence === 'weekly' ? 'h6.digest.weekly' : 'h6.digest.daily')}
                  {' · '}
                  {String(s.sendHourLocal).padStart(2, '0')}:00
                  {s.dayOfWeek != null ? ` (D${s.dayOfWeek})` : ''}
                </td>
                <td>{s.recipientEmails.join(', ')}</td>
                <td>
                  <Badge tone={statusTone(s.lastDeliveryStatus)}>
                    {s.lastDeliveryStatus ? s.lastDeliveryStatus : '—'}
                  </Badge>
                </td>
                <td>{s.lastSentAt ? fmtDate(s.lastSentAt.slice(0, 10), locale) : '—'}</td>
                <td className="flex gap-2">
                  <Button variant="secondary" disabled={busy} onClick={() => onToggle(s)}>
                    {t(locale, s.enabled ? 'h6.digest.enabled' : 'h6.digest.disabled')}
                  </Button>
                  <Button variant="secondary" icon={Play} disabled={busy} onClick={() => onRunNow(s.id)}>
                    {t(locale, 'h6.digest.runNow')}
                  </Button>
                  <Button variant="secondary" icon={Trash2} disabled={busy} onClick={() => onDelete(s.id)}>
                    {t(locale, 'h6.digest.delete')}
                  </Button>
                </td>
              </tr>
            ))}
          </tbody>
        </TableCard>
      )}

      {deliveries.length > 0 && (
        <Card className="mt-4">
          <strong className="block mb-2">{t(locale, 'h6.digest.deliveries')}</strong>
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'h6.digest.lastSent')}</th>
                <th>{t(locale, 'h6.digest.lastStatus')}</th>
                <th>{t(locale, 'h6.presets.notes')}</th>
              </tr>
            </thead>
            <tbody>
              {deliveries.map((d) => (
                <tr key={d.id}>
                  <td>{d.sentAt.replace('T', ' ').slice(0, 19)} UTC</td>
                  <td><Badge tone={statusTone(d.status)}>{d.status}</Badge></td>
                  <td>{d.errorMessage ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </Card>
      )}
    </div>
  )
}
