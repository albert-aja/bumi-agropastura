import { useState } from 'react'
import { Boxes, ClipboardList, Droplets } from 'lucide-react'
import logo from '../assets/logo.png'
import { t, type Locale } from '../i18n'
import { supabase } from '../lib/supabase'
import LangToggle from './shell/LangToggle'
import ThemeToggle from './shell/ThemeToggle'
import { Button, Notice } from './ui'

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
    <div className="auth">
      <section className="auth-hero">
        {/* drawn scenery; swap for a farm photo we have the rights to */}
        <svg viewBox="0 0 600 800" preserveAspectRatio="xMidYMax slice" aria-hidden>
          <circle className="sun" cx="450" cy="250" r="55" />
          <path className="hill-far" d="M0 470q180-90 340-20t260-40v390H0z" />
          <path className="hill-near" d="M0 570q200-90 600-20v250H0z" />
          <path className="rows" d="M300 565 20 800M310 565 170 800M320 565V800M330 565l140 235M340 565l240 235" />
        </svg>
        <div className="auth-copy">
          <h2>{t(locale, 'login.headline')}</h2>
          <p>{t(locale, 'login.tagline')}</p>
          <ul>
            <li><Droplets size={18} aria-hidden />{t(locale, 'login.cap1')}</li>
            <li><ClipboardList size={18} aria-hidden />{t(locale, 'login.cap2')}</li>
            <li><Boxes size={18} aria-hidden />{t(locale, 'login.cap3')}</li>
          </ul>
        </div>
      </section>
      <section className="auth-side">
        <div className="self-end flex gap-2">
          <ThemeToggle locale={locale} />
          {onChangeLocale && <LangToggle locale={locale} onChange={onChangeLocale} />}
        </div>
        <form className="card auth-card" onSubmit={submit}>
          <img src={logo} alt={t(locale, 'login.title')} />
          <p className="muted text-center">{t(locale, 'login.welcome')}</p>
          <label>{t(locale, 'login.email')}<input type="email" autoComplete="username" value={email} onChange={(e) => setEmail(e.target.value)} required /></label>
          <label>{t(locale, 'login.password')}<input type="password" autoComplete="current-password" value={password} onChange={(e) => setPassword(e.target.value)} required /></label>
          {err && <Notice tone="error">{err}</Notice>}
          <Button type="submit" variant="primary" disabled={busy}>{busy ? t(locale, 'login.signingIn') : t(locale, 'login.signIn')}</Button>
        </form>
        <span />
      </section>
    </div>
  )
}
