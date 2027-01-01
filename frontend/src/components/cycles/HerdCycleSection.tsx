import { t, type Locale } from '../../i18n'
import type { AnimalGroup } from '../../types/api'
import CloseCycleDialog from './CloseCycleDialog'
import CycleScorecard from './CycleScorecard'
import CycleTargetsForm from './CycleTargetsForm'

/** Targets, closing and result of one flock's cycle. */
export default function HerdCycleSection({ farmId, group, canManage, canSeeCost, timeZone, locale, onClosed }: {
  farmId: string
  group: AnimalGroup
  canManage: boolean
  canSeeCost: boolean
  timeZone: string
  locale: Locale
  onClosed: () => void
}) {
  return (
    <>
      <h4>{t(locale, 'cycle.herd.title')}</h4>
      {group.closedOn
        ? <CycleScorecard farmId={farmId} type="herd" subjectId={group.id} locale={locale} canRevise={canManage} />
        : canManage && (
          <CloseCycleDialog farmId={farmId} type="herd" subjectId={group.id} label={`${group.code} · ${group.name}`}
            placedOn={group.placedOn} timeZone={timeZone} locale={locale} onClosed={onClosed} />
        )}
      {/* remounted when the flock closes, so the targets lock without a reload */}
      <CycleTargetsForm key={`${group.id}:${group.closedOn ?? ''}`} farmId={farmId} type="herd" subjectId={group.id}
        locale={locale} canEdit={canManage} canSeeCost={canSeeCost} />
    </>
  )
}
