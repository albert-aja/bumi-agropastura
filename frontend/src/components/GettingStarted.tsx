import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { atLeast } from '../lib/roles'
import { nextStep, openChecklist, type ChecklistItem } from '../lib/wizard'
import type { Farm, SetupProgress } from '../types/api'
import { Button, Card } from './ui'

export type ChecklistTarget = 'wizard' | ChecklistItem

const ALL_ITEMS: ChecklistItem[] = ['location', 'baseline', 'device', 'reading']

export function ChecklistCard({ farm, progress, locale, onGo }: {
  farm: Farm
  progress: SetupProgress
  locale: Locale
  onGo: (to: ChecklistTarget) => void
}) {
  const open = openChecklist(progress)
  if (open.length === 0) return null

  const isManager = atLeast(farm.role, 'manager')
  const showContinue = isManager && nextStep(progress) !== 'done'

  return (
    <Card className="mb-4 space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h3 className="m-0">{t(locale, 'checklist.title', { farm: farm.name })}</h3>
          <p className="muted m-0 text-sm">{t(locale, 'checklist.help')}</p>
        </div>
        {showContinue && (
          <Button type="button" variant="primary" onClick={() => onGo('wizard')}>
            {t(locale, 'checklist.continueSetup')}
          </Button>
        )}
      </div>
      <ul className="m-0 list-none space-y-2 p-0">
        {ALL_ITEMS.map((item) => {
          const done = progress[item]
          const canGo = !done && (isManager || item === 'baseline' || item === 'reading')
          return (
            <li key={item} className="flex flex-wrap items-center justify-between gap-2 text-sm">
              <span className={done ? 'muted line-through' : ''}>
                {done ? '✓ ' : '○ '}{t(locale, `checklist.item.${item}`)}
              </span>
              {canGo && (
                <Button type="button" variant="secondary" onClick={() => onGo(item)}>
                  {t(locale, `checklist.go.${item}`)}
                </Button>
              )}
            </li>
          )
        })}
      </ul>
    </Card>
  )
}

export default function GettingStarted({ farms, locale, revision, onGo }: {
  farms: Farm[]
  locale: Locale
  revision: number
  onGo: (farmId: string, to: ChecklistTarget) => void
}) {
  const [byFarm, setByFarm] = useState<Record<string, SetupProgress>>({})

  useEffect(() => {
    let active = true
    const eligible = farms.filter((f) => atLeast(f.role, 'supervisor'))
    if (eligible.length === 0) {
      setByFarm({})
      return
    }
    void Promise.all(
      eligible.map(async (f) => {
        try {
          return [f.id, await api.setupProgress(f.id)] as const
        } catch {
          return null
        }
      }),
    ).then((entries) => {
      if (!active) return
      const next: Record<string, SetupProgress> = {}
      for (const e of entries) {
        if (e) next[e[0]] = e[1]
      }
      setByFarm(next)
    })
    return () => { active = false }
  }, [farms, revision])

  const cards = farms
    .map((f) => (byFarm[f.id] ? { farm: f, progress: byFarm[f.id] } : null))
    .filter((x): x is { farm: Farm; progress: SetupProgress } => x !== null)

  if (cards.length === 0) return null

  return (
    <section className="page pb-0">
      {cards.map(({ farm, progress }) => (
        <ChecklistCard
          key={farm.id}
          farm={farm}
          progress={progress}
          locale={locale}
          onGo={(to) => onGo(farm.id, to)}
        />
      ))}
    </section>
  )
}
