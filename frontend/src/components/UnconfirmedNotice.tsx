import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { Notice } from './ui'

export function showsUnconfirmed(modules: string[], prefixes: string[] | null): boolean {
  if (prefixes === null) return modules.length > 0
  return modules.some((m) => prefixes.some((p) => (p.endsWith('.') ? m.startsWith(p) : m === p)))
}

export default function UnconfirmedNotice({ farmIds, prefixes, locale }: {
  farmIds: string[]
  prefixes: string[] | null
  locale: Locale
}) {
  const [modules, setModules] = useState<string[]>([])
  const idsKey = Array.from(new Set(farmIds)).sort().join(',')

  useEffect(() => {
    let stale = false
    setModules([])
    const uniqueIds = idsKey ? idsKey.split(',') : []
    if (uniqueIds.length === 0) return () => { stale = true }
    Promise.allSettled(uniqueIds.map((id) => api.unconfirmedModules(id))).then((results) => {
      if (stale) return
      const joined = results.flatMap((res) => (res.status === 'fulfilled' ? res.value : []))
      setModules(Array.from(new Set(joined)))
    })
    return () => { stale = true }
  }, [idsKey])

  if (!showsUnconfirmed(modules, prefixes)) return null
  return <Notice tone="warn">{t(locale, 'unconfirmed.notice')}</Notice>
}
