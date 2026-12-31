import { t, type Locale } from '../../i18n'
import type { MotherState } from '../../types/api'
import { Badge } from '../ui'

/** Pregnant, lactating, dry and mated-not-checked badges. Nothing for an animal with no mother state. */
export default function MotherBadges({ state, locale }: { state?: MotherState | null; locale: Locale }) {
  if (!state) return null
  return (
    <>
      {state.pregnant && <Badge tone="ok">{t(locale, 'mother.pregnant')}</Badge>}
      {state.lactating && <Badge tone="ok">{t(locale, 'mother.lactating')}</Badge>}
      {state.dry && <Badge tone="muted">{t(locale, 'mother.dry')}</Badge>}
      {state.matedUnchecked && <Badge tone="warn">{t(locale, 'mother.matedUnchecked')}</Badge>}
    </>
  )
}
