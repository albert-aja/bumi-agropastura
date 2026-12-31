import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { Button, Card } from './ui'

/** Today: how many losses wait for sign-off on the farms the person supervises. */
export function LossPendingCard({ farmIds, locale, onOpen }: {
  farmIds: string[]
  locale: Locale
  onOpen: (farmId: string) => void
}) {
  const [counts, setCounts] = useState<{ farmId: string; count: number }[]>([])
  const key = farmIds.join(',')
  useEffect(() => {
    let current = true
    setCounts([])
    void Promise.all(key.split(',').filter(Boolean).map(async (farmId) => ({
      farmId, count: await api.lossReviews(farmId, 'pending').then((rows) => rows.length, () => 0),
    }))).then((all) => { if (current) setCounts(all.filter((c) => c.count > 0)) })
    return () => { current = false }
  }, [key])
  const total = counts.reduce((sum, c) => sum + c.count, 0)
  if (total === 0) return null
  return (
    <section className="page">
      <Card>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p>{t(locale, 'loss.pendingCount', { count: total })}</p>
          <Button onClick={() => onOpen(counts[0].farmId)}>{t(locale, 'loss.open')}</Button>
        </div>
      </Card>
    </section>
  )
}
