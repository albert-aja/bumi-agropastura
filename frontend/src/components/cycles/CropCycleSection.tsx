import { useEffect, useState } from 'react'
import { api, ApiError } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { fmtDate } from '../../lib/locale'
import { atLeast } from '../../lib/roles'
import type { CropBatchRow, Role } from '../../types/api'
import { Button, Card, Notice, SectionHeader } from '../ui'
import CloseCycleDialog from './CloseCycleDialog'
import CycleScorecard from './CycleScorecard'
import CycleTargetsForm from './CycleTargetsForm'

/** The crop cycle of one zone: targets and closing for the growing crop, results for the closed ones. */
export default function CropCycleSection({ farmId, zoneId, role, timeZone, locale, costEnabled }: {
  farmId: string
  zoneId: string
  role: Role
  timeZone: string
  locale: Locale
  costEnabled: boolean
}) {
  const [rows, setRows] = useState<CropBatchRow[]>([])
  const [picked, setPicked] = useState('')
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)
  const canManage = atLeast(role, 'supervisor')

  useEffect(() => {
    let live = true
    setError('')
    api.cropBatches(farmId, zoneId)
      .then((list) => { if (live) setRows(list) })
      // no crop scope on this farm: the section is not theirs to see
      .catch((e: Error) => { if (live && !(e instanceof ApiError && e.status === 403)) setError(e.message) })
    return () => { live = false }
  }, [farmId, zoneId, revision])

  if (error) return <Notice tone="error">{error}</Notice>
  const active = rows.find((b) => b.status === 'active')
  const closed = rows.filter((b) => b.status === 'closed')
  const shown = closed.find((b) => b.id === picked) ?? closed[0]
  const name = (b: CropBatchRow) => `${b.cropCode} · ${fmtDate(b.startedOn, locale)}`

  return (
    <div className="stack gap-2 mb-4">
      {active && (
        <>
          <Card>
            <SectionHeader title={t(locale, 'cycle.crop.title')} description={name(active)} />
            {canManage && (
              <CloseCycleDialog farmId={farmId} type="batch" subjectId={active.id} label={name(active)}
                timeZone={timeZone} locale={locale} onClosed={() => setRevision((n) => n + 1)} />
            )}
          </Card>
          <CycleTargetsForm key={active.id} farmId={farmId} type="batch" subjectId={active.id} locale={locale}
            canEdit={canManage} canSeeCost={costEnabled && atLeast(role, 'manager')} />
        </>
      )}
      {shown && (
        <>
          <Card>
            <SectionHeader title={t(locale, 'cycle.closed.title')} />
            {closed.map((b) => (
              <Button key={b.id} variant={b.id === shown.id ? 'primary' : undefined} onClick={() => setPicked(b.id)}>
                {name(b)}
              </Button>
            ))}
          </Card>
          <CycleScorecard farmId={farmId} type="batch" subjectId={shown.id} locale={locale} canRevise={canManage} />
        </>
      )}
    </div>
  )
}
