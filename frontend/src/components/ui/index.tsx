// Shared building blocks. Screens use these instead of styling their own.
import type { ButtonHTMLAttributes, HTMLAttributes, ReactNode } from 'react'
import { Inbox, type LucideIcon } from 'lucide-react'
import { clsx, type ClassValue } from 'clsx'
import { twMerge } from 'tailwind-merge'
import { t, type Locale } from '../../i18n'

export const cn = (...classes: ClassValue[]) => twMerge(clsx(classes))

export function Button({ variant = 'secondary', icon: Icon, className, children, type = 'button', ...props }:
  ButtonHTMLAttributes<HTMLButtonElement> & { variant?: 'primary' | 'secondary'; icon?: LucideIcon }) {
  return (
    <button type={type} className={cn('inline-flex items-center justify-center gap-1.5', variant === 'primary' && 'primary', className)} {...props}>
      {Icon && <Icon size={15} aria-hidden />}
      {children}
    </button>
  )
}

export function Card({ className, ...props }: HTMLAttributes<HTMLDivElement>) {
  return <div className={cn('card', className)} {...props} />
}

/** `tone` is a status code (OK, STRESS, CRITICAL, accepted, OPEN, flag…); the word is always shown. */
export function Badge({ tone = 'flag', children }: { tone?: string; children: ReactNode }) {
  return <span className={`badge ${tone}`}>{children}</span>
}

export function PageHeader({ title, description, actions }: { title: ReactNode; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-4 flex flex-wrap items-end justify-between gap-3">
      <div>
        <h2 className="mb-0">{title}</h2>
        {description && <p className="muted">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap items-end gap-3">{actions}</div>}
    </div>
  )
}

export function EmptyState({ icon: Icon = Inbox, children }: { icon?: LucideIcon; children: ReactNode }) {
  return (
    <div className="flex flex-col items-center gap-2 rounded-[14px] border border-dashed border-line bg-card px-6 py-8 text-center text-muted">
      <Icon size={22} aria-hidden />
      <p>{children}</p>
    </div>
  )
}

export function Notice({ tone, children }: { tone: 'error' | 'warn'; children: ReactNode }) {
  return <div className={tone} role={tone === 'error' ? 'alert' : undefined}>{children}</div>
}

/** A table in a card that scrolls sideways on narrow screens. */
export function TableCard({ className, children }: { className?: string; children: ReactNode }) {
  return (
    <div className="overflow-x-auto rounded-[14px] border border-line bg-card">
      <table className={className}>{children}</table>
    </div>
  )
}

export function KpiCard({ label, value, hint, icon: Icon, tone }: {
  label: ReactNode; value: ReactNode; hint?: ReactNode; icon?: LucideIcon; tone?: 'ok' | 'warn' | 'bad' | 'water'
}) {
  return (
    <div className="kpi">
      <div className="min-w-0">
        <div className="kpi-label">{label}</div>
        <div className="kpi-value">{value}</div>
        {hint && <div className="muted">{hint}</div>}
      </div>
      {Icon && <span className={cn('kpi-icon', tone)}><Icon size={18} aria-hidden /></span>}
    </div>
  )
}

export function SectionHeader({ title, description, actions }: { title: ReactNode; description?: ReactNode; actions?: ReactNode }) {
  return (
    <div className="mb-3 flex flex-wrap items-center justify-between gap-2">
      <div>
        <h3 className="m-0">{title}</h3>
        {description && <p className="muted">{description}</p>}
      </div>
      {actions}
    </div>
  )
}

/** A bar from 0 to 100 %. Unknown stays empty, never zero-filled text. */
export function Progress({ value, tone = 'water', label }: { value: number | null; tone?: 'ok' | 'warn' | 'bad' | 'water'; label: string }) {
  const pct = value == null ? null : Math.round(Math.min(1, Math.max(0, value)) * 100)
  return (
    <div className="flex items-center gap-2" role="img" aria-label={`${label}: ${pct == null ? '—' : `${pct}%`}`}>
      <div className="meter"><i className={tone} style={{ width: `${pct ?? 0}%` }} /></div>
      <span className="muted w-9 text-right">{pct == null ? '—' : `${pct}%`}</span>
    </div>
  )
}

export function SegmentedTabs<T extends string>({ tabs, value, onChange, label }: {
  tabs: { id: T; label: ReactNode }[]; value: T; onChange: (id: T) => void; label: string
}) {
  return (
    <div className="segmented" role="group" aria-label={label}>
      {tabs.map((tab) => (
        <button key={tab.id} type="button" aria-pressed={tab.id === value} className={tab.id === value ? 'on' : ''} onClick={() => onChange(tab.id)}>
          {tab.label}
        </button>
      ))}
    </div>
  )
}

export function Pagination({ page, pages, onChange, locale }: {
  page: number; pages: number; onChange: (page: number) => void; locale: Locale
}) {
  if (pages < 2) return null
  return (
    <nav className="flex items-center justify-end gap-2 py-3" aria-label={t(locale, 'ui.pagination')}>
      <Button disabled={page <= 1} onClick={() => onChange(page - 1)}>{t(locale, 'ui.previous')}</Button>
      <span className="muted">{t(locale, 'ui.pageOf', { page, pages })}</span>
      <Button disabled={page >= pages} onClick={() => onChange(page + 1)}>{t(locale, 'ui.next')}</Button>
    </nav>
  )
}

function Overlay({ title, onClose, closeLabel, side, children }: {
  title: ReactNode; onClose: () => void; closeLabel: string; side?: boolean; children: ReactNode
}) {
  return (
    <div className={cn('overlay', side && 'overlay-side')} onKeyDown={(e) => { if (e.key === 'Escape') onClose() }}
      onMouseDown={(e) => { if (e.target === e.currentTarget) onClose() }}>
      <div className="overlay-panel" role="dialog" aria-modal="true" aria-label={typeof title === 'string' ? title : undefined}>
        <div className="mb-3 flex items-start justify-between gap-3">
          <h3 className="m-0">{title}</h3>
          <Button onClick={onClose} autoFocus>{closeLabel}</Button>
        </div>
        {children}
      </div>
    </div>
  )
}

type OverlayProps = { title: ReactNode; onClose: () => void; closeLabel: string; children: ReactNode }
export const Modal = (props: OverlayProps) => <Overlay {...props} />
export const SlideOverDrawer = (props: OverlayProps) => <Overlay side {...props} />

export function SkeletonLoader({ rows = 3, label }: { rows?: number; label: string }) {
  return (
    <div className="grid gap-2" role="status" aria-label={label}>
      {Array.from({ length: rows }, (_, i) => <div key={i} className="skeleton" />)}
    </div>
  )
}

export { TableCard as DataTable }
export { default as ErrorBoundary } from './ErrorBoundary'
