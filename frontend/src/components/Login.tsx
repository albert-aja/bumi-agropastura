import { useState } from 'react'
import {
  Boxes,
  ClipboardList,
  Droplets,
  Eye,
  EyeOff,
  Loader2,
  Lock,
  Mail,
  ShieldCheck,
} from 'lucide-react'
import logoMark from '../assets/logo-mark.png'
import plantSoil from '../assets/plant-soil.jpg'
import { t, type Locale } from '../i18n'
import { signInWithPassword } from '../lib/auth'
import LangToggle from './shell/LangToggle'
import SmsSignIn from './SmsSignIn'
import ThemeSegmentedToggle from './shell/ThemeSegmentedToggle'
import { Button, Notice } from './ui'

export default function Login({ locale = 'en', onChangeLocale }: {
  locale?: Locale
  onChangeLocale?: (l: Locale) => void
}) {
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [showPassword, setShowPassword] = useState(false)
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  const [method, setMethod] = useState<'email' | 'phone'>('email')

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    setBusy(true)
    setErr('')
    const { error } = await signInWithPassword(email, password)
    if (error) setErr(error)
    setBusy(false)
  }

  return (
    <div className="auth">
      <section className="auth-hero" aria-label={t(locale, 'login.title')}>
        <img className="auth-photo" src={plantSoil} alt="" />
        <div className="auth-copy">
          <h2 className='login-hero-title'>{t(locale, 'login.headline')}</h2>
          <p className="auth-tagline">{t(locale, 'login.tagline')}</p>
        </div>
        <ul className="auth-features">
          <li>
            <span className="auth-feature-icon" aria-hidden><Droplets size={18} /></span>
            <span>{t(locale, 'login.cap1')}</span>
          </li>
          <li>
            <span className="auth-feature-icon" aria-hidden><ClipboardList size={18} /></span>
            <span>{t(locale, 'login.cap2')}</span>
          </li>
          <li>
            <span className="auth-feature-icon" aria-hidden><Boxes size={18} /></span>
            <span>{t(locale, 'login.cap3')}</span>
          </li>
        </ul>
      </section>

      <section className="auth-side">
        <div className="auth-topbar">
          <ThemeSegmentedToggle locale={locale} />
          {onChangeLocale && <LangToggle locale={locale} onChange={onChangeLocale} />}
        </div>

        <div className="auth-card">
          <div className="auth-brand">
            <span className="auth-logo-badge">
              <img src={logoMark} alt="" />
            </span>
            <div className="auth-wordmark">
              <span className="auth-wordmark-top">Bumi</span>
              <span className="auth-wordmark-bottom">Agropastura</span>
            </div>
          </div>

          <div className="auth-heading">
            <h1>{t(locale, 'login.welcomeTitle')}</h1>
            <p className="muted">{t(locale, 'login.welcome')}</p>
          </div>

          <div className="tabs" role="tablist" aria-label={t(locale, 'login.method')}>
            {(['email', 'phone'] as const).map((m) => (
              <button key={m} type="button" role="tab" aria-selected={method === m} className={method === m ? 'on' : ''} onClick={() => setMethod(m)}>
                {t(locale, m === 'email' ? 'login.methodEmail' : 'login.methodPhone')}
              </button>
            ))}
          </div>

          {method === 'phone' ? <SmsSignIn locale={locale} /> : (
          <form className="auth-email-form" onSubmit={submit}>
          <div className="auth-fields">
            <label className="auth-field">
              <span>{t(locale, 'login.email')}</span>
              <div className="auth-input-wrap">
                <Mail className="auth-input-icon" size={16} aria-hidden />
                <input
                  type="email"
                  autoComplete="username"
                  placeholder={t(locale, 'login.emailPlaceholder')}
                  value={email}
                  onChange={(e) => setEmail(e.target.value)}
                  required
                />
              </div>
            </label>

            <label className="auth-field">
              <span>{t(locale, 'login.password')}</span>
              <div className="auth-input-wrap">
                <Lock className="auth-input-icon" size={16} aria-hidden />
                <input
                  type={showPassword ? 'text' : 'password'}
                  autoComplete="current-password"
                  placeholder={t(locale, 'login.passwordPlaceholder')}
                  value={password}
                  onChange={(e) => setPassword(e.target.value)}
                  className="has-trailing"
                  required
                />
                <button
                  type="button"
                  className="auth-eye-btn"
                  aria-label={t(locale, showPassword ? 'login.hidePassword' : 'login.showPassword')}
                  aria-pressed={showPassword}
                  onClick={() => setShowPassword((prev) => !prev)}
                >
                  {showPassword ? <EyeOff size={16} aria-hidden /> : <Eye size={16} aria-hidden />}
                </button>
              </div>
            </label>
          </div>

          {err && <Notice tone="error">{err}</Notice>}

          <Button type="submit" variant="primary" className="auth-submit" disabled={busy}>
            {busy && <Loader2 size={16} className="animate-spin" aria-hidden />}
            <span>{busy ? t(locale, 'login.signingIn') : t(locale, 'login.signIn')}</span>
          </Button>
          </form>
          )}
        </div>

        <div className="auth-trust">
          <ShieldCheck size={16} className="auth-trust-icon" aria-hidden />
          <span>{t(locale, 'login.trustNote')}</span>
        </div>
      </section>
    </div>
  )
}
