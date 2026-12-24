import { useState } from 'react'
import logo from '../assets/logo.png'
import { t, type Locale } from '../i18n'
import { supabase } from '../lib/supabase'

export default function Login({ locale = 'en', onChangeLocale }: {
  locale?: Locale
  onChangeLocale?: (l: Locale) => void
}) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setBusy(true); setErr('')
    const { error } = await supabase.auth.signInWithPassword({ email, password })
    if (error) setErr(error.message)
    setBusy(false)
  }

  return (
    <form className="login" onSubmit={submit}>
      <img className="login-logo" src={logo} alt={t(locale, 'login.title')} />
      <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
        {onChangeLocale && (
          <span className="lang-toggle" role="group" aria-label={t(locale, 'nav.langToggle')}>
            {(['en', 'id'] as Locale[]).map((l) => (
              <button
                key={l}
                type="button"
                className={locale === l ? 'on' : ''}
                onClick={() => onChangeLocale(l)}
              >
                {l.toUpperCase()}
              </button>
            ))}
          </span>
        )}
      </div>
      <label>{t(locale, 'login.email')}<input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required /></label>
      <label>{t(locale, 'login.password')}<input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required /></label>
      {err && <div className="error">{err}</div>}
      <button className="primary" disabled={busy}>{busy ? t(locale, 'login.signingIn') : t(locale, 'login.signIn')}</button>
    </form>
  )
}
