// Shared building blocks. Screens use these instead of styling their own.
import { useEffect, useLayoutEffect, useRef, useState, type ButtonHTMLAttributes, type HTMLAttributes, type KeyboardEvent, type ReactNode, type TableHTMLAttributes } from 'react'
import { Inbox, type LucideIcon } from 'lucide-react'
import { clsx, type ClassValue } from 'clsx'
import { twMerge } from 'tailwind-merge'
import { loadStoredLocale, t, type Locale } from '../../i18n'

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
      <CardTable className={className}>{children}</CardTable>
    </div>
  )
}

/** Copies each column header onto the cells below it, which the narrow-screen card layout prints as labels. */
function labelCells(table: HTMLTableElement) {
  const head = table.tHead?.rows[table.tHead.rows.length - 1]
  const labels = Array.from(head?.cells ?? []).flatMap((th) => Array<string>(th.colSpan).fill(th.textContent?.trim() ?? ''))
  for (const section of [...Array.from(table.tBodies), table.tFoot]) {
    for (const row of Array.from(section?.rows ?? [])) {
      let column = 0
      for (const cell of Array.from(row.cells)) {
        // a cell spanning several columns (an empty message, an expanded detail) has no single header
        const label = cell.colSpan === 1 ? labels[column] : ''
        if (label) cell.setAttribute('data-label', label)
        else cell.removeAttribute('data-label')
        column += cell.colSpan
      }
    }
  }
}

/** A table that turns into stacked cards below 640px (see .card-table in theme.css). */
export function CardTable({ className, children, ...rest }: TableHTMLAttributes<HTMLTableElement>) {
  const ref = useRef<HTMLTableElement>(null)
  useLayoutEffect(() => {
    const table = ref.current
    if (!table) return
    labelCells(table)
    // rows and headers also change from state inside a child, or on a language switch
    const observer = new MutationObserver(() => labelCells(table))
    observer.observe(table, { childList: true, subtree: true, characterData: true })
    return () => observer.disconnect()
  }, [])
  return <table ref={ref} className={cn('card-table', className)} {...rest}>{children}</table>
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

export function Pagination({ page, pages, onChange, locale, totalCount, pageSize, onPageSizeChange }: {
  page: number
  pages: number
  onChange: (page: number) => void
  locale: Locale
  totalCount?: number | null
  pageSize?: number
  onPageSizeChange?: (size: number) => void
}) {
  const showControls = pages >= 2 || totalCount !== undefined || onPageSizeChange !== undefined
  if (!showControls) return null
  const safePages = Math.max(1, pages)
  const totalLabel = totalCount === undefined ? null : t(locale, 'ui.totalItems', { count: totalCount === null ? '—' : totalCount })
  return (
    <nav className="flex flex-wrap items-center justify-end gap-3 py-3" aria-label={t(locale, 'ui.pagination')}>
      {totalLabel && <span className="muted" data-testid="pagination-total">{totalLabel}</span>}
      {onPageSizeChange && pageSize !== undefined && (
        <label className="flex items-center gap-1.5 text-sm">
          <span className="muted">{t(locale, 'ui.pageSize')}</span>
          <select
            aria-label={t(locale, 'ui.pageSize')}
            value={pageSize}
            onChange={(e) => onPageSizeChange(Number(e.target.value))}
          >
            {[10, 25, 50, 100].map((size) => (
              <option key={size} value={size}>{size}</option>
            ))}
          </select>
        </label>
      )}
      {safePages >= 2 && (
        <div className="flex items-center gap-2">
          <Button disabled={page <= 1} onClick={() => onChange(page - 1)}>{t(locale, 'ui.previous')}</Button>
          <span className="muted">{t(locale, 'ui.pageOf', { page, pages: safePages })}</span>
          <Button disabled={page >= safePages} onClick={() => onChange(page + 1)}>{t(locale, 'ui.next')}</Button>
        </div>
      )}
    </nav>
  )
}

const FOCUSABLE = 'a[href], button:not(:disabled), input:not(:disabled), select:not(:disabled), textarea:not(:disabled), summary, [tabindex]:not([tabindex="-1"])'

/**
 * The box of a modal dialog: Tab and Shift+Tab stay inside, Escape closes, and focus goes back to what
 * opened it. Mount it only while the dialog is open.
 */
export function FocusTrap({ onClose, onKeyDown, children, ...props }: HTMLAttributes<HTMLDivElement> & { onClose: () => void }) {
  const box = useRef<HTMLDivElement>(null)
  // read while rendering: an autoFocus inside has moved the focus before any effect runs
  const [opener] = useState(() => (typeof document === 'undefined' ? null : document.activeElement as HTMLElement | null))
  useEffect(() => {
    const node = box.current
    if (node && !node.contains(document.activeElement)) (node.querySelector<HTMLElement>(FOCUSABLE) ?? node).focus()
    return () => { if (opener?.isConnected) opener.focus() }
  }, [opener])
  const keys = (e: KeyboardEvent<HTMLDivElement>) => {
    onKeyDown?.(e)
    if (e.key !== 'Escape' && e.key !== 'Tab') return
    e.stopPropagation() // a dialog opened from a dialog answers for itself
    if (e.key === 'Escape') { onClose(); return }
    const inside = Array.from(box.current!.querySelectorAll<HTMLElement>(FOCUSABLE))
    const [first, last] = [inside[0], inside[inside.length - 1]]
    const at = document.activeElement
    if (e.shiftKey && (at === first || at === box.current)) { e.preventDefault(); last?.focus() }
    else if (!e.shiftKey && at === last) { e.preventDefault(); first?.focus() }
  }
  return <div ref={box} tabIndex={-1} onKeyDown={keys} {...props}>{children}</div>
}

/** `await ask(question)` is true only after the person confirms in the dialog; render `dialog` once. */
export function useConfirm(locale: Locale) {
  const [pending, setPending] = useState<{ message: string; done: (yes: boolean) => void } | null>(null)
  const ask = (message: string) => new Promise<boolean>((done) => setPending({ message, done }))
  const answer = (yes: boolean) => { pending?.done(yes); setPending(null) }
  const dialog = pending && (
    <Modal title={t(locale, 'ui.confirm')} closeLabel={t(locale, 'ui.cancel')} onClose={() => answer(false)}>
      <p>{pending.message}</p>
      <div className="modal-footer">
        <Button onClick={() => answer(false)}>{t(locale, 'ui.cancel')}</Button>
        <Button variant="primary" onClick={() => answer(true)}>{t(locale, 'ui.confirm')}</Button>
      </div>
    </Modal>
  )
  return [ask, dialog] as const
}

function Overlay({ title, onClose, closeLabel, side, confirmDirty = true, dirtyMessage, children }: {
  title: ReactNode; onClose: () => void; closeLabel: string; side?: boolean; confirmDirty?: boolean; dirtyMessage?: string; children: ReactNode
}) {
  const dirtyRef = useRef(false)
  const [confirming, setConfirming] = useState(false)
  const requestClose = () => {
    if (confirmDirty && dirtyRef.current) {
      setConfirming(true)
      return
    }
    onClose()
  }
  return (
    <div className={cn('overlay', side && 'overlay-side')}
      onMouseDown={(e) => { if (e.target === e.currentTarget) requestClose() }}>
      <FocusTrap
        onClose={requestClose}
        onChangeCapture={() => { dirtyRef.current = true }}
        onInputCapture={() => { dirtyRef.current = true }}
        className="overlay-panel"
        role="dialog"
        aria-modal="true"
        aria-label={typeof title === 'string' ? title : undefined}
      >
        <div className="mb-3 flex items-start justify-between gap-3">
          <h3 className="m-0">{title}</h3>
          <Button onClick={requestClose} autoFocus>{closeLabel}</Button>
        </div>
        {confirming ? (
          <div role="alertdialog" aria-label={dirtyMessage ?? t(loadStoredLocale() ?? 'en', 'ui.discardChanges')}>
            <p className="mb-3">{dirtyMessage ?? t(loadStoredLocale() ?? 'en', 'ui.discardChanges')}</p>
            <div className="modal-footer">
              <Button onClick={() => setConfirming(false)}>{t(loadStoredLocale() ?? 'en', 'ui.keepEditing')}</Button>
              <Button variant="primary" onClick={() => { setConfirming(false); onClose() }}>{t(loadStoredLocale() ?? 'en', 'ui.discard')}</Button>
            </div>
          </div>
        ) : children}
      </FocusTrap>
    </div>
  )
}

type OverlayProps = { title: ReactNode; onClose: () => void; closeLabel: string; confirmDirty?: boolean; dirtyMessage?: string; children: ReactNode }
export const Modal = (props: OverlayProps) => <Overlay {...props} />
export const SlideOverDrawer = (props: OverlayProps) => <Overlay side {...props} />

export function Spinner({ size = 16, label }: { size?: number; label?: string }) {
  return (
    <span
      className="spinner"
      style={{ width: size, height: size }}
      role="status"
      aria-label={label ?? 'Loading'}
    />
  )
}

export function SkeletonLoader({ rows = 3, label }: { rows?: number; label: string }) {
  return (
    <div className="grid gap-2" role="status" aria-label={label}>
      {Array.from({ length: rows }, (_, i) => <div key={i} className="skeleton" />)}
    </div>
  )
}

export { TableCard as DataTable }
export { default as ErrorBoundary } from './ErrorBoundary'
export { DateInput, type DateInputProps } from './DateInput'
export { ToastProvider, ToastContainer, useToast, type ToastItem, type ToastTone } from './Toast'
export { MilestoneList } from './MilestoneList'
export { AttachmentPhoto } from './AttachmentPhoto'
