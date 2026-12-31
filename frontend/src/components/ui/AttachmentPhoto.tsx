import { useEffect, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import type { AttachmentRef } from '../../types/api'

/** Fetches an authenticated attachment blob and renders a clickable thumbnail. */
export function AttachmentPhoto({
  farmId,
  file,
  locale,
  className = 'report-photo',
}: {
  farmId: string
  file: AttachmentRef
  locale: Locale
  className?: string
}) {
  const [url, setUrl] = useState('')
  const [error, setError] = useState('')

  useEffect(() => {
    let active = true
    let objectUrl = ''
    api.attachmentContent(farmId, file.id)
      .then((blob) => {
        if (!active) return
        objectUrl = URL.createObjectURL(blob)
        setUrl(objectUrl)
      })
      .catch((e: unknown) => {
        if (active) setError(e instanceof Error ? e.message : String(e))
      })
    return () => {
      active = false
      if (objectUrl) URL.revokeObjectURL(objectUrl)
    }
  }, [farmId, file.id])

  if (error) return <span className="muted">{error}</span>
  if (!url) return <span role="status" className="muted">{t(locale, 'common.loading')}</span>
  return (
    <a href={url} target="_blank" rel="noreferrer">
      <img className={className} src={url} alt={file.fileName} />
    </a>
  )
}

