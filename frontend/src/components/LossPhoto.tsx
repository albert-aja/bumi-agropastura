import { useEffect, useRef, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { uploadAttachment } from '../lib/uploadAttachment'
import type { AttachmentRef, LossPhotoSubject, LossStatus } from '../types/api'
import { Badge, Button, Notice } from './ui'

const MAX_BYTES = 10 * 1024 * 1024
const TONES: Record<LossStatus, string> = { pending: 'warn', approved: 'ok', rejected: 'bad' }

export function LossStatusBadge({ status, locale }: { status?: LossStatus | null; locale: Locale }) {
  return status ? <Badge tone={TONES[status]}>{t(locale, `loss.status.${status}`)}</Badge> : null
}

export function AddPhotoButton({ farmId, subjectType, recordId, locale, onDone }: {
  farmId: string
  subjectType: LossPhotoSubject
  recordId: string
  locale: Locale
  onDone?: () => void
}) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const [message, setMessage] = useState<{ tone: 'error' | 'ok'; text: string } | null>(null)

  const send = async (file: File | undefined) => {
    if (!file) return
    if (file.size > MAX_BYTES) { setMessage({ tone: 'error', text: t(locale, 'loss.photoTooLarge') }); return }
    setBusy(true)
    setMessage(null)
    try {
      await uploadAttachment(farmId, subjectType, recordId, file)
      setMessage({ tone: 'ok', text: t(locale, 'loss.photoAdded') })
      onDone?.()
    } catch (e) {
      setMessage({ tone: 'error', text: e instanceof Error ? e.message : String(e) })
    } finally {
      setBusy(false)
    }
  }

  return (
    <span className="inline-flex flex-wrap items-center gap-2">
      <input ref={input} type="file" accept="image/jpeg,image/png" hidden
        onChange={(e) => { void send(e.target.files?.[0]); e.target.value = '' }} />
      <Button disabled={busy} onClick={() => input.current?.click()}>
        {t(locale, busy ? 'loss.photoSending' : 'loss.addPhoto')}
      </Button>
      {message && (message.tone === 'error'
        ? <Notice tone="error">{message.text}</Notice>
        : <span role="status" className="text-sm">{message.text}</span>)}
    </span>
  )
}

export function LossPhotoImage({ farmId, photo }: { farmId: string; photo: AttachmentRef }) {
  const [url, setUrl] = useState('')
  useEffect(() => {
    let current = true
    let made = ''
    api.attachmentContent(farmId, photo.id).then((blob) => {
      if (current) { made = URL.createObjectURL(blob); setUrl(made) }
    }).catch(() => undefined)
    return () => { current = false; if (made) URL.revokeObjectURL(made) }
  }, [farmId, photo.id])
  return url
    ? <a href={url} target="_blank" rel="noreferrer"><img src={url} alt={photo.fileName} className="h-32 w-32 rounded object-cover" /></a>
    : <span className="muted text-sm">{photo.fileName}</span>
}
