import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { farmTodayIso } from '../lib/farmDate'
import type { Body, FieldSpec } from '../lib/forms'
import { atLeast } from '../lib/roles'
import type { AnimalGroup, Farm, PaddockRest } from '../types/api'
import ApiForm from './ApiForm'
import { Card } from './ui'

const MEASUREMENT: FieldSpec[] = [
  { key: 'blockId', kind: 'select' },
  { key: 'measuredOn', kind: 'date' },
  { key: 'forageKgDmHa', kind: 'number', min: 0 },
  { key: 'method', kind: 'select', options: ['cut_and_weigh', 'plate_meter', 'visual'] },
  { key: 'note', kind: 'text', optional: true, maxLength: 500 },
]

const NEED: FieldSpec[] = [
  { key: 'groupId', kind: 'select' },
  { key: 'effectiveFrom', kind: 'date' },
  { key: 'kgDmHeadDay', kind: 'number', min: 0.001 },
  { key: 'sourceNote', kind: 'text', maxLength: 500 },
]

const MINIMUM: FieldSpec[] = [
  { key: 'blockId', kind: 'select' },
  { key: 'minResidualKgDmHa', kind: 'number', min: 0 },
]

/** The three figures the grazing days are worked out from. A supervisor measures; a manager sets need and minimum. */
export function ForageForms({ farm, paddocks, groups, locale, onSaved }: {
  farm: Farm
  paddocks: PaddockRest[]
  groups: AnimalGroup[]
  locale: Locale
  onSaved: () => void
}) {
  if (!atLeast(farm.role, 'supervisor')) return null
  const today = farmTodayIso(farm.timezone)
  const blockId = paddocks.map((p): [string, string] => [p.blockId, `${p.blockCode} · ${p.blockName}`])
  const groupId = groups.filter((g) => !g.closedOn).map((g): [string, string] => [g.id, `${g.code} · ${g.name}`])
  const saving = (send: (body: Body, key: string) => Promise<unknown>) => (body: Body, key: string) =>
    send(body, key).then(onSaved)

  return (
    <>
      <Card className="mt-4">
        <h3>{t(locale, 'forage.measureTitle')}</h3>
        <p className="muted mb-3">{t(locale, 'forage.measureHelp')}</p>
        <ApiForm prefix="forage.field" fields={MEASUREMENT} choices={{ blockId }} initial={{ measuredOn: today }} locale={locale}
          onSubmit={saving((body, key) => api.recordForage(farm.id, body, key))} />
      </Card>
      {atLeast(farm.role, 'manager') && (
        <>
          <Card className="mt-4">
            <h3>{t(locale, 'forage.needTitle')}</h3>
            <p className="muted mb-3">{t(locale, 'forage.needHelp')}</p>
            <ApiForm prefix="forage.field" fields={NEED} choices={{ groupId }} initial={{ effectiveFrom: today }} locale={locale}
              onSubmit={saving((body, key) => api.setForageNeed(farm.id, body, key))} />
          </Card>
          <Card className="mt-4">
            <h3>{t(locale, 'forage.minimumTitle')}</h3>
            <ApiForm prefix="forage.field" fields={MINIMUM} choices={{ blockId }} locale={locale}
              onSubmit={saving(({ blockId: block, ...body }, key) => api.setMinResidual(farm.id, String(block), body, key))} />
          </Card>
        </>
      )}
    </>
  )
}
