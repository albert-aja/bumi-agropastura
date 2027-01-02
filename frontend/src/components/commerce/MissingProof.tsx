import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import type { HandoverReceipt } from '../../types/api'
import { Button } from '../ui'
import { photoTooLarge } from './HandoverForm'
import SignaturePad from './SignaturePad'

/** What a receipt still waiting for its files can be given. The recorded amounts cannot change. */
export default function MissingProof({
  locale, busy, receipt, onFile, onNoPhoto,
}: {
  locale: Locale
  busy: boolean
  receipt: HandoverReceipt
  onFile?: (clientId: string, file: File) => void
  onNoPhoto?: (reason: string) => void
}) {
  const [signature, setSignature] = useState<File | null>(null)
  const [reason, setReason] = useState('')
  const [tooLarge, setTooLarge] = useState(false)
  const photoClientId = !receipt.photo && !receipt.noPhotoReason ? receipt.photoClientId : null

  return (
    <details className="stack">
      <summary>{t(locale, 'dsp.addMissing')}</summary>
      {!receipt.signature && (
        <div data-missing="signature">
          <p>{t(locale, 'dsp.signature')}</p>
          <SignaturePad locale={locale} onChange={setSignature} />
          <Button disabled={busy || !signature} onClick={() => signature && onFile?.(receipt.signatureClientId, signature)}>
            {t(locale, 'dsp.sendSignature')}
          </Button>
        </div>
      )}
      {photoClientId && (
        <>
          <label data-missing="photo">
            {t(locale, 'dsp.deliveryPhoto')}
            <input type="file" accept="image/jpeg,image/png" capture="environment" disabled={busy} onChange={(e) => {
              const file = e.target.files?.[0] ?? null
              setTooLarge(photoTooLarge(file))
              if (file && !photoTooLarge(file)) onFile?.(photoClientId, file)
              e.target.value = ''
            }} />
          </label>
          {tooLarge && <p role="alert">{t(locale, 'photo.sizeInvalid')}</p>}
          <div data-missing="reason">
            <input placeholder={t(locale, 'dsp.noPhotoReason')} value={reason} maxLength={500} onChange={(e) => setReason(e.target.value)} />
            <Button variant="secondary" disabled={busy || !reason.trim()} onClick={() => onNoPhoto?.(reason.trim())}>
              {t(locale, 'dsp.sendReason')}
            </Button>
          </div>
        </>
      )}
    </details>
  )
}
