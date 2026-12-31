import { t, type Locale, type TranslationKey } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import type { MilestoneEstimate } from '../../types/api'
import { Badge, EmptyState, TableCard } from './index'

function statusTone(status: MilestoneEstimate['status']): 'bad' | 'warn' | 'ok' | 'info' | 'neutral' {
  switch (status) {
    case 'overdue':
      return 'bad'
    case 'due_soon':
      return 'warn'
    case 'ready':
      return 'ok'
    case 'upcoming':
      return 'info'
    default:
      return 'neutral'
  }
}

function daysText(m: MilestoneEstimate, locale: Locale): string {
  if (m.estimatedDate == null || m.daysRemaining == null) {
    return m.missingReason
      ? t(locale, `milestone.missing.${m.missingReason}` as TranslationKey)
      : '—'
  }
  if (m.daysRemaining < 0) {
    return t(locale, 'milestone.daysOverdue', { days: String(Math.abs(m.daysRemaining)) })
  }
  if (m.daysRemaining === 0) {
    return t(locale, 'milestone.daysReady')
  }
  return t(locale, 'milestone.daysIn', { days: String(m.daysRemaining) })
}

export function MilestoneList({
  milestones,
  locale,
  showSubject = false,
  layout = 'cards',
  emptyMessage,
}: {
  milestones: MilestoneEstimate[]
  locale: Locale
  showSubject?: boolean
  layout?: 'cards' | 'table'
  emptyMessage?: string
}) {
  if (milestones.length === 0) {
    return <EmptyState>{emptyMessage ?? t(locale, 'milestone.empty')}</EmptyState>
  }

  if (layout === 'table') {
    return (
      <>
        <div className="hidden sm:block">
          <TableCard className="bench-table">
            <thead>
              <tr>
                <th>{t(locale, 'milestone.colMilestone')}</th>
                {showSubject && <th>{t(locale, 'milestone.colSubject')}</th>}
                <th>{t(locale, 'milestone.colDate')}</th>
                <th>{t(locale, 'milestone.colStatus')}</th>
                <th>{t(locale, 'milestone.colBasis')}</th>
              </tr>
            </thead>
            <tbody>
              {milestones.map((m, idx) => (
                <tr key={`${m.subjectType}:${m.subjectId}:${m.milestoneCode}:${m.detailLabel ?? ''}:${idx}`}>
                  <td>
                    <div className="font-medium">
                      {t(locale, `milestone.code.${m.milestoneCode}` as TranslationKey)}
                    </div>
                    <div className="muted flex flex-wrap items-center gap-1.5 text-xs">
                      <span>{t(locale, `milestone.domain.${m.domain}` as TranslationKey)}</span>
                      {m.isPlaceholder && <Badge tone="warn">{t(locale, 'milestone.placeholder')}</Badge>}
                    </div>
                  </td>
                  {showSubject && (
                    <td>
                      <div className="font-medium">{m.subjectCode ?? m.subjectName ?? '—'}</div>
                      {(m.detailLabel || (m.subjectCode && m.subjectName && m.subjectName !== m.subjectCode)) && (
                        <div className="muted text-xs">{m.detailLabel ?? m.subjectName}</div>
                      )}
                    </td>
                  )}
                  <td className="tabular-nums">
                    <div>{m.estimatedDate ? fmtDate(m.estimatedDate, locale) : '—'}</div>
                    <div className="muted text-xs">{daysText(m, locale)}</div>
                  </td>
                  <td>
                    <Badge tone={statusTone(m.status)}>
                      {t(locale, `milestone.status.${m.status}` as TranslationKey)}
                    </Badge>
                  </td>
                  <td className="muted text-xs tabular-nums">{m.basisSummary ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        </div>

        <div className="space-y-2 sm:hidden">
          {milestones.map((m, idx) => (
            <MilestoneCardItem
              key={`${m.subjectType}:${m.subjectId}:${m.milestoneCode}:${m.detailLabel ?? ''}:m:${idx}`}
              milestone={m}
              locale={locale}
              showSubject={showSubject}
            />
          ))}
        </div>
      </>
    )
  }

  return (
    <div className="flex flex-col gap-2">
      {milestones.map((m, idx) => (
        <MilestoneCardItem
          key={`${m.subjectType}:${m.subjectId}:${m.milestoneCode}:${m.detailLabel ?? ''}:${idx}`}
          milestone={m}
          locale={locale}
          showSubject={showSubject}
        />
      ))}
    </div>
  )
}

function MilestoneCardItem({
  milestone: m,
  locale,
  showSubject,
}: {
  milestone: MilestoneEstimate
  locale: Locale
  showSubject: boolean
}) {
  return (
    <div className="rounded-[10px] border border-line p-2.5 flex flex-col gap-1">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div className="flex flex-wrap items-center gap-1.5">
          <strong className="text-sm">
            {t(locale, `milestone.code.${m.milestoneCode}` as TranslationKey)}
          </strong>
          {m.isPlaceholder && <Badge tone="warn">{t(locale, 'milestone.placeholder')}</Badge>}
        </div>
        <Badge tone={statusTone(m.status)}>
          {t(locale, `milestone.status.${m.status}` as TranslationKey)}
        </Badge>
      </div>
      <div className="flex flex-wrap items-baseline justify-between gap-2 text-sm tabular-nums">
        <span className="font-semibold">
          {m.estimatedDate ? fmtDate(m.estimatedDate, locale) : '—'}
        </span>
        <span className="muted text-xs">{daysText(m, locale)}</span>
      </div>
      {(showSubject || m.detailLabel || m.basisSummary) && (
        <div className="muted text-xs flex flex-wrap gap-x-2 gap-y-0.5 tabular-nums">
          {showSubject && <span>{m.subjectCode ?? m.subjectName ?? '—'}</span>}
          {m.detailLabel && <span>{m.detailLabel}</span>}
          {m.basisSummary && <span>{m.basisSummary}</span>}
        </div>
      )}
    </div>
  )
}
