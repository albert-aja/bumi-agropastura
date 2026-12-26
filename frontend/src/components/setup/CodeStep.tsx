import { useState, type FormEvent } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { setupErrorKey } from '../../lib/wizard'
import { Button, Card, Notice } from '../ui'

/** Shown when a signed-in user belongs to no company yet. Redeems a one-time setup code. */
export default function CodeStep({ locale, onDone, onSignOut }: {
  locale: Locale
  onDone: () => void
  onSignOut?: () => void
}) {
  const [code, setCode] = useState('')
  const [companyName, setCompanyName] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  const ready = code.trim().length > 0 && companyName.trim().length > 0

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    if (!ready || busy) return
    setBusy(true)
    setError('')
    try {
      await api.redeemCode({ code: code.trim(), companyName: companyName.trim() })
      onDone()
    } catch (err) {
      const key = setupErrorKey(err)
      setError(key ? t(locale, key) : (err instanceof Error ? err.message : String(err)))
    } finally {
      setBusy(false)
    }
  }

  return (
    <main className="mx-auto flex min-h-screen max-w-lg items-center px-6 py-10">
      <Card className="w-full space-y-4">
        <div className="space-y-1">
          <h1 className="m-0 text-xl font-semibold">{t(locale, 'wizard.code.title')}</h1>
          <p className="muted m-0 text-sm">{t(locale, 'wizard.code.help')}</p>
        </div>
        {error && <Notice tone="error">{error}</Notice>}
        <form className="space-y-3" onSubmit={(e) => void submit(e)}>
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.code')}</span>
            <input
              value={code}
              maxLength={64}
              placeholder={t(locale, 'wizard.code.placeholder')}
              autoComplete="off"
              onChange={(e) => setCode(e.target.value)}
            />
          </label>
          <label className="block space-y-1">
            <span>{t(locale, 'wizard.field.companyName')}</span>
            <input
              value={companyName}
              maxLength={120}
              onChange={(e) => setCompanyName(e.target.value)}
            />
          </label>
          <Button type="submit" variant="primary" disabled={!ready || busy}>
            {busy ? t(locale, 'wizard.saving') : t(locale, 'wizard.code.submit')}
          </Button>
        </form>
        <div className="border-t pt-3 text-sm muted flex items-center justify-between gap-3">
          <span>{t(locale, 'wizard.code.signOutHint')}</span>
          {onSignOut && (
            <Button type="button" variant="secondary" onClick={onSignOut}>
              {t(locale, 'auth.signOut')}
            </Button>
          )}
        </div>
      </Card>
    </main>
  )
}
