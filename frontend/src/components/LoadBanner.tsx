import { t, type Locale } from '../i18n'
import { loadErrorText, type FarmFailure } from '../lib/loads'
import { Button, Notice } from './ui'

/** Says what did not load and offers to try again. Whatever did load stays on screen. */
export default function LoadBanner({ error, failed = [], onRetry, locale }: {
  error: unknown
  failed?: FarmFailure<{ id: string; name: string }>[]
  onRetry: () => void
  locale: Locale
}) {
  if (!error && failed.length === 0) return null
  return (
    <Notice tone="error">
      {error ? <p>{loadErrorText(error, locale)}</p> : null}
      {failed.map(({ farm, error: reason }) => (
        <p key={farm.id}>{t(locale, 'ui.farmFailed', { farm: farm.name })} {loadErrorText(reason, locale)}</p>
      ))}
      <Button onClick={onRetry}>{t(locale, 'common.retry')}</Button>
    </Notice>
  )
}
