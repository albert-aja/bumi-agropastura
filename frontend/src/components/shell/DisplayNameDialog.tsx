import { useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { Button, Modal, Notice, useToast } from '../ui'

export default function DisplayNameDialog({ locale, initial, onSaved, onClose }: {
  locale: Locale
  initial: string
  onSaved: (name: string) => void
  onClose: () => void
}) {
  const [name, setName] = useState(initial)
  const [err, setErr] = useState('')
  const [busy, setBusy] = useState(false)
  const toast = useToast()

  const submit = async (e: React.FormEvent) => {
    e.preventDefault()
    const clean = name.trim()
    if (!clean || [...clean].length > 80) return setErr(t(locale, 'profile.nameInvalid'))
    setBusy(true)
    setErr('')
    try {
      const saved = await api.updateProfile({ displayName: clean })
      onSaved(saved.displayName)
      toast.success(t(locale, 'profile.nameSaved'))
      onClose()
    } catch (e2) {
      setErr(e2 instanceof Error ? e2.message : String(e2))
      setBusy(false)
    }
  }

  return (
    <Modal title={t(locale, 'profile.editName')} closeLabel={t(locale, 'ui.cancel')} onClose={onClose}>
      <form onSubmit={submit} className="flex flex-col gap-3">
        <label className="flex flex-col gap-1">
          <span>{t(locale, 'profile.displayName')}</span>
          <input value={name} onChange={(e) => setName(e.target.value)} autoComplete="name" />
        </label>
        {err && <Notice tone="error">{err}</Notice>}
        <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'common.save')}</Button>
      </form>
    </Modal>
  )
}
