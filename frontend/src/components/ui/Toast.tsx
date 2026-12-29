import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react'
import { AlertCircle, AlertTriangle, CheckCircle2, Info, X } from 'lucide-react'
import { t, type Locale } from '../../i18n'

export type ToastTone = 'success' | 'error' | 'warning' | 'info'

export interface ToastItem {
  id: number
  tone: ToastTone
  message: string
  durationMs: number
}

interface ToastContextValue {
  push: (tone: ToastTone, message: string, durationMs?: number) => number
  success: (message: string, durationMs?: number) => number
  error: (message: string, durationMs?: number) => number
  warning: (message: string, durationMs?: number) => number
  info: (message: string, durationMs?: number) => number
  dismiss: (id: number) => void
}

const DEFAULT_DURATION_MS: Record<ToastTone, number> = {
  success: 3600,
  info: 4000,
  warning: 5000,
  error: 6000,
}

const noop = () => 0
const FALLBACK_CONTEXT: ToastContextValue = {
  push: noop,
  success: noop,
  error: noop,
  warning: noop,
  info: noop,
  dismiss: () => {},
}

const ToastContext = createContext<ToastContextValue>(FALLBACK_CONTEXT)

export function useToast(): ToastContextValue {
  return useContext(ToastContext)
}

export function ToastProvider({ locale = 'en', children }: { locale?: Locale; children: ReactNode }) {
  const [items, setItems] = useState<ToastItem[]>([])
  const nextId = useRef(1)
  const timers = useRef<Map<number, ReturnType<typeof setTimeout>>>(new Map())

  const dismiss = useCallback((id: number) => {
    const timer = timers.current.get(id)
    if (timer) {
      clearTimeout(timer)
      timers.current.delete(id)
    }
    setItems((prev) => prev.filter((item) => item.id !== id))
  }, [])

  const push = useCallback((tone: ToastTone, message: string, durationMs?: number) => {
    const id = nextId.current++
    const ttl = durationMs ?? DEFAULT_DURATION_MS[tone]
    setItems((prev) => [...prev.slice(-4), { id, tone, message, durationMs: ttl }])
    if (ttl > 0) {
      const timer = setTimeout(() => {
        timers.current.delete(id)
        setItems((prev) => prev.filter((item) => item.id !== id))
      }, ttl)
      timers.current.set(id, timer)
    }
    return id
  }, [])

  useEffect(() => {
    const activeTimers = timers.current
    return () => {
      for (const timer of activeTimers.values()) clearTimeout(timer)
      activeTimers.clear()
    }
  }, [])

  const value = useMemo<ToastContextValue>(() => ({
    push,
    success: (message, durationMs) => push('success', message, durationMs),
    error: (message, durationMs) => push('error', message, durationMs),
    warning: (message, durationMs) => push('warning', message, durationMs),
    info: (message, durationMs) => push('info', message, durationMs),
    dismiss,
  }), [push, dismiss])

  return (
    <ToastContext.Provider value={value}>
      {children}
      <ToastContainer items={items} locale={locale} onDismiss={dismiss} />
    </ToastContext.Provider>
  )
}

function ToastIcon({ tone }: { tone: ToastTone }) {
  if (tone === 'success') return <CheckCircle2 size={16} aria-hidden />
  if (tone === 'error') return <AlertCircle size={16} aria-hidden />
  if (tone === 'warning') return <AlertTriangle size={16} aria-hidden />
  return <Info size={16} aria-hidden />
}

export function ToastContainer({
  items,
  locale,
  onDismiss,
}: {
  items: ToastItem[]
  locale: Locale
  onDismiss: (id: number) => void
}) {
  if (items.length === 0) return null
  return (
    <div className="toast-stack" aria-live="polite" aria-relevant="additions text">
      {items.map((item) => (
        <div
          key={item.id}
          className={`toast toast-${item.tone}`}
          role={item.tone === 'error' ? 'alert' : 'status'}
        >
          <span className="toast-icon"><ToastIcon tone={item.tone} /></span>
          <span className="toast-message">{item.message}</span>
          <button
            type="button"
            className="toast-close"
            onClick={() => onDismiss(item.id)}
            aria-label={t(locale, 'toast.dismiss')}
          >
            <X size={14} aria-hidden />
          </button>
        </div>
      ))}
    </div>
  )
}
