import type { Locale } from '../../i18n'
import type { Farm } from '../../types/api'
import type { useToast } from '../ui'

/** What the panel shares with the forms of every tab: one busy flag and one set of idempotency keys. */
export interface CommerceForms {
  farm: Farm
  locale: Locale
  today: string
  toast: ReturnType<typeof useToast>
  busy: boolean
  setBusy: (busy: boolean) => void
  keyFor: (slot: string, body: unknown) => string
  clearKey: (slot: string) => void
  setError: (message: string) => void
  load: () => Promise<void>
}
