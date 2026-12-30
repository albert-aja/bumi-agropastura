import { useEffect, useState } from 'react'
import { KeyRound, Loader2, Phone } from 'lucide-react'
import { t, type Locale } from '../i18n'
import { requestSmsCode, signInWithSmsCode, type OtpError } from '../lib/auth'
import { Button, Notice } from './ui'

const RESEND_SECONDS = 60

/** E.164 as typed, with separators removed and a leading 0 or 62 read as Indonesia (the server does the same). */
export function normalizePhone(raw: string): string | null {
  let s = raw.replace(/[\s().-]/g, '')
  if (s.startsWith('00')) s = `+${s.slice(2)}`
  else if (s.startsWith('0')) s = `+62${s.slice(1)}`
  else if (s.startsWith('62')) s = `+${s}`
  if (s.startsWith('+620')) s = `+62${s.slice(4)}`
  return /^\+[1-9]\d{7,14}$/.test(s) ? s : null
}

export default function SmsSignIn({ locale }: { locale: Locale }) {
  const [phone, setPhone] = useState('')
  const [sentTo, setSentTo] = useState<string | null>(null)
  const [code, setCode] = useState('')
  const [cooldown, setCooldown] = useState(0)
  const [err, setErr] = useState<OtpError | null>(null)
  const [busy, setBusy] = useState(false)

  useEffect(() => {
    if (cooldown <= 0) return
    const timer = setTimeout(() => setCooldown((s) => s - 1), 1000)
    return () => clearTimeout(timer)
  }, [cooldown])

  const send = async (to: string) => {
    setBusy(true)
    setErr(null)
    const { error } = await requestSmsCode(to)
    setBusy(false)
    if (error) return setErr(error)
    setSentTo(to)
    setCode('')
    setCooldown(RESEND_SECONDS)
  }

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    if (!sentTo) {
      const to = normalizePhone(phone)
      return to ? send(to) : setErr('invalidPhone')
    }
    if (!/^\d{6}$/.test(code)) return setErr('invalidCode')
    setBusy(true)
    setErr(null)
    const { error } = await signInWithSmsCode(sentTo, code)
    if (error) setErr(error)
    setBusy(false)
  }

  return (
    <form className="auth-email-form" onSubmit={submit} noValidate>
      <div className="auth-fields">
        {!sentTo ? (
          <label className="auth-field">
            <span>{t(locale, 'login.phone')}</span>
            <div className="auth-input-wrap">
              <Phone className="auth-input-icon" size={16} aria-hidden />
              <input type="tel" autoComplete="tel" placeholder="+62812…" value={phone} onChange={(e) => setPhone(e.target.value)} />
            </div>
            <span className="muted">{t(locale, 'login.phoneHint')}</span>
          </label>
        ) : (
          <>
            <p className="muted" role="status">{t(locale, 'login.codeSent')} ({sentTo})</p>
            <label className="auth-field">
              <span>{t(locale, 'login.code')}</span>
              <div className="auth-input-wrap">
                <KeyRound className="auth-input-icon" size={16} aria-hidden />
                <input inputMode="numeric" autoComplete="one-time-code" maxLength={6} value={code}
                  onChange={(e) => setCode(e.target.value.replace(/\D/g, ''))} />
              </div>
            </label>
          </>
        )}
      </div>

      {err && <Notice tone="error">{t(locale, `login.otp.${err}`)}</Notice>}

      <Button type="submit" variant="primary" className="auth-submit" disabled={busy}>
        {busy && <Loader2 size={16} className="animate-spin" aria-hidden />}
        <span>{t(locale, sentTo ? 'login.verifyCode' : busy ? 'login.sendingCode' : 'login.sendCode')}</span>
      </Button>

      {sentTo && (
        <div className="flex justify-between gap-2">
          <Button onClick={() => { setSentTo(null); setErr(null) }} disabled={busy}>{t(locale, 'login.back')}</Button>
          <Button onClick={() => void send(sentTo)} disabled={busy || cooldown > 0}>
            {cooldown > 0 ? t(locale, 'login.resendIn').replace('{s}', String(cooldown)) : t(locale, 'login.resend')}
          </Button>
        </div>
      )}
    </form>
  )
}
