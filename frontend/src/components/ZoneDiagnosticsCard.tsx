import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { formatEnumLabel } from '../lib/format'
import { fmtDate } from '../lib/locale'
import type { DiagnosticRun, ZoneDiagnostics, ZoneSummary } from '../types/api'
import { Traceable } from './TraceDrawer'
import { Badge, Card, EmptyState, SectionHeader } from './ui'

function safeJson(raw: string): Record<string, unknown> | null {
  try {
    const parsed = JSON.parse(raw)
    return parsed && typeof parsed === 'object' ? (parsed as Record<string, unknown>) : null
  } catch {
    return null
  }
}

export function summarizeOutputs(run: DiagnosticRun): string {
  const obj = safeJson(run.outputsJson)
  if (!obj) return '—'
  const entries = Object.entries(obj)
    .filter(([, v]) => v != null && (typeof v === 'number' || typeof v === 'string' || typeof v === 'boolean'))
    .slice(0, 4)
  if (entries.length === 0) return '—'
  return entries.map(([k, v]) => `${k}: ${typeof v === 'number' ? Number(v.toFixed(2)) : String(v)}`).join(' · ')
}

function DiagnosticRow({ run, farmId, locale, title }: {
  run: DiagnosticRun; farmId: string; locale: Locale; title: string
}) {
  return (
    <div className="flex flex-wrap items-center justify-between gap-2 py-2 border-b border-[var(--c-line)] last:border-b-0">
      <div>
        <div className="font-medium text-sm">{title}</div>
        <div className="muted text-xs">
          {fmtDate(run.calcDate, locale)} · {summarizeOutputs(run)}
        </div>
      </div>
      <div className="flex flex-wrap items-center gap-2">
        <Badge tone={run.acceptanceStatus === 'accepted' ? 'accepted' : 'incomplete'}>
          {formatEnumLabel(run.acceptanceStatus, locale)}
        </Badge>
        {run.hasPlaceholders && (
          <Badge tone="WARNING">{t(locale, 'diag.placeholder')}</Badge>
        )}
        <Traceable farmId={farmId} runId={run.runId} locale={locale}>
          {t(locale, 'diag.viewTrace')}
        </Traceable>
      </div>
    </div>
  )
}

export default function ZoneDiagnosticsCard({ zone, locale }: { zone: ZoneSummary; locale: Locale }) {
  const [data, setData] = useState<ZoneDiagnostics | null>(null)
  const [err, setErr] = useState(false)

  useEffect(() => {
    let active = true
    setData(null)
    setErr(false)
    api.zoneDiagnostics(zone.farmId, zone.id)
      .then((res) => { if (active) setData(res) })
      .catch(() => { if (active) setErr(true) })
    return () => { active = false }
  }, [zone.farmId, zone.id])

  if (err || !data) return null
  const hasAny = Boolean(data.salinity || data.lines.length > 0 || data.capacity)

  return (
    <Card className="mb-4">
      <SectionHeader title={t(locale, 'diag.heading')} />
      {!hasAny ? (
        <EmptyState>{t(locale, 'diag.empty')}</EmptyState>
      ) : (
        <div>
          {data.salinity && (
            <DiagnosticRow
              run={data.salinity}
              farmId={zone.farmId}
              locale={locale}
              title={t(locale, 'diag.salinity')}
            />
          )}
          {data.lines.map((line) => (
            <DiagnosticRow
              key={line.runId}
              run={line}
              farmId={zone.farmId}
              locale={locale}
              title={`${t(locale, 'diag.line')}${line.subjectLabel ? ` · ${line.subjectLabel}` : ''}`}
            />
          ))}
          {data.capacity && (
            <DiagnosticRow
              run={data.capacity}
              farmId={zone.farmId}
              locale={locale}
              title={t(locale, 'diag.capacity')}
            />
          )}
        </div>
      )}
    </Card>
  )
}
