import { t, type Locale } from '../../i18n'
import { farmTodayIso } from '../../lib/farmDate'
import type { AnimalGroup, Farm } from '../../types/api'
import { Button } from '../ui'

/** When a flock was placed and how old it was then. Both start from what is stored, so saving keeps them. */
export default function FlockPlacementForm({ farm, herd, locale, busy, onSave }: {
  farm: Farm
  herd: AnimalGroup
  locale: Locale
  busy: boolean
  onSave: (body: { placedOn: string | null; placedAgeDays: number | null }) => void
}) {
  return (
    <form className="filter-row mb-3" onSubmit={(e) => {
      e.preventDefault()
      const data = new FormData(e.currentTarget)
      const age = String(data.get('placedAgeDays') ?? '')
      onSave({ placedOn: String(data.get('placedOn') ?? '') || null, placedAgeDays: age ? Number(age) : null })
    }}>
      <label>{t(locale, 'livestock.placedOn')}<input type="date" name="placedOn" max={farmTodayIso(farm.timezone)} defaultValue={herd.placedOn ?? ''} /></label>
      <label>{t(locale, 'livestock.placedAgeDays')}<input type="number" name="placedAgeDays" min="0" max="1000" defaultValue={herd.placedAgeDays ?? ''} /></label>
      <Button type="submit" disabled={busy}>{t(locale, 'ui.save')}</Button>
    </form>
  )
}
