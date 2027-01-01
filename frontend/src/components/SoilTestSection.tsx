import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import { atLeast } from '../lib/roles'
import { SETUP, soilTestReady } from '../lib/setup'
import type { Farm, ZoneSummary } from '../types/api'
import ApiForm from './ApiForm'
import { Card } from './ui'

/** UI hint only: the API also checks the specialist's scope. */
export const canAddSoilTest = (role: Farm['role']) => atLeast(role, 'supervisor') || role === 'agronomist'

export default function SoilTestSection({ farm, zones, locale, initialZoneId = '', onSaved }: {
  farm: Farm; zones: ZoneSummary[]; locale: Locale; initialZoneId?: string; onSaved: () => void
}) {
  if (!canAddSoilTest(farm.role)) return null
  return (
    <Card>
      <p className="muted my-3">{t(locale, 'setup.help.soilTest')}</p>
      <ApiForm
        key={farm.id}
        prefix="setup.field"
        fields={SETUP.soilTest.fields}
        locale={locale}
        choices={{ zoneId: zones.filter((z) => z.farmId === farm.id).map((z): [string, string] => [z.id, `${z.code} · ${z.name}`]) }}
        initial={initialZoneId ? { zoneId: initialZoneId } : {}}
        ready={soilTestReady}
        onSubmit={async (body, key) => {
          await api.setup(farm.id, 'soilTest', body, key)
          onSaved()
        }}
      />
    </Card>
  )
}
