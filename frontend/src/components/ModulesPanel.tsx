import { useCallback, useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { OrgModuleConfig } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader, TableCard } from './ui'

/** Confirmed by audit: these two switches do not gate backend routes yet. */
export const INFORMATIONAL_MODULES: ReadonlySet<string> = new Set([
  'water_iot',
  'health_biosecurity',
])

const formatUpdatedAt = (iso: string | null, locale: Locale) => {
  if (!iso) return '—'
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '—' : d.toLocaleString(locale)
}

export function ModulesView({
  organizationName,
  modules,
  locale,
  savingKey = null,
  confirmingKey = null,
  error = '',
  onRequestToggle,
  onConfirmDisable,
  onCancelDisable,
}: {
  organizationName: string
  modules: OrgModuleConfig[]
  locale: Locale
  savingKey?: string | null
  confirmingKey?: string | null
  error?: string
  onRequestToggle: (mod: OrgModuleConfig) => void
  onConfirmDisable: (moduleKey: string) => void
  onCancelDisable: () => void
}) {
  const confirming = confirmingKey ? modules.find((m) => m.moduleKey === confirmingKey) : undefined

  return (
    <section className="page space-y-4">
      <SectionHeader
        title={t(locale, 'modules.heading')}
        description={organizationName ? t(locale, 'modules.orgSubtitle', { org: organizationName }) : undefined}
      />
      <p className="muted text-sm">{t(locale, 'modules.intro')}</p>
      {error && <Notice tone="error">{error}</Notice>}

      {confirming && (
        <Card>
          <div className="space-y-3">
            <Notice tone="warn">
              {t(locale, 'modules.confirmDisable', {
                module: t(locale, `modules.name.${confirming.moduleKey}`),
              })}
            </Notice>
            <div className="flex flex-wrap gap-2">
              <Button
                variant="primary"
                disabled={savingKey === confirming.moduleKey}
                onClick={() => onConfirmDisable(confirming.moduleKey)}
              >
                {t(locale, 'modules.confirmAction')}
              </Button>
              <Button disabled={savingKey === confirming.moduleKey} onClick={onCancelDisable}>
                {t(locale, 'common.cancel')}
              </Button>
            </div>
          </div>
        </Card>
      )}

      {modules.length === 0 ? (
        <EmptyState>{t(locale, 'modules.empty')}</EmptyState>
      ) : (
        <TableCard>
          <thead>
            <tr>
              <th>{t(locale, 'modules.col.module')}</th>
              <th>{t(locale, 'modules.col.status')}</th>
              <th>{t(locale, 'modules.col.default')}</th>
              <th>{t(locale, 'modules.col.updated')}</th>
              <th />
            </tr>
          </thead>
          <tbody>
            {modules.map((mod) => {
              const informational = INFORMATIONAL_MODULES.has(mod.moduleKey)
              const busy = savingKey === mod.moduleKey
              return (
                <tr key={mod.moduleKey}>
                  <td>
                    <div className="font-semibold">{t(locale, `modules.name.${mod.moduleKey}`)}</div>
                    <div className="muted text-xs">{t(locale, `modules.desc.${mod.moduleKey}`)}</div>
                    {informational && (
                      <div className="mt-1 flex flex-wrap items-center gap-2">
                        <Badge tone="warn">{t(locale, 'modules.informationalBadge')}</Badge>
                        <span className="muted text-xs">{t(locale, 'modules.informationalNote')}</span>
                      </div>
                    )}
                  </td>
                  <td>
                    <Badge tone={mod.enabled ? 'ok' : 'flag'}>
                      {t(locale, mod.enabled ? 'modules.status.enabled' : 'modules.status.disabled')}
                    </Badge>
                  </td>
                  <td className="muted text-xs">
                    {t(locale, mod.defaultEnabled ? 'modules.default.on' : 'modules.default.optIn')}
                  </td>
                  <td className="muted text-xs">{formatUpdatedAt(mod.updatedAt, locale)}</td>
                  <td>
                    <Button
                      variant={mod.enabled ? 'secondary' : 'primary'}
                      disabled={busy || savingKey !== null}
                      onClick={() => onRequestToggle(mod)}
                    >
                      {t(locale, mod.enabled ? 'modules.action.disable' : 'modules.action.enable')}
                    </Button>
                  </td>
                </tr>
              )
            })}
          </tbody>
        </TableCard>
      )}
    </section>
  )
}

export default function ModulesPanel({
  organizationId,
  organizationName,
  locale,
  onModulesChanged,
}: {
  organizationId: string
  organizationName: string
  locale: Locale
  onModulesChanged: () => void
}) {
  const [modules, setModules] = useState<OrgModuleConfig[]>([])
  const [loading, setLoading] = useState(true)
  const [savingKey, setSavingKey] = useState<string | null>(null)
  const [confirmingKey, setConfirmingKey] = useState<string | null>(null)
  const [error, setError] = useState('')

  const load = useCallback(async () => {
    if (!organizationId) {
      setModules([])
      setLoading(false)
      return
    }
    setLoading(true)
    setError('')
    try {
      const rows = await api.listOrgModules(organizationId)
      setModules(rows)
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    } finally {
      setLoading(false)
    }
  }, [organizationId, locale])

  useEffect(() => {
    void load()
  }, [load])

  const applyToggle = async (moduleKey: string, enabled: boolean) => {
    setSavingKey(moduleKey)
    setError('')
    try {
      const updated = await api.setOrgModule(organizationId, moduleKey, enabled)
      setModules((cur) => cur.map((m) => (m.moduleKey === moduleKey ? updated : m)))
      setConfirmingKey(null)
      onModulesChanged()
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    } finally {
      setSavingKey(null)
    }
  }

  const handleRequestToggle = (mod: OrgModuleConfig) => {
    if (mod.enabled) {
      setConfirmingKey(mod.moduleKey)
    } else {
      void applyToggle(mod.moduleKey, true)
    }
  }

  if (loading) {
    return (
      <section className="page">
        <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />
      </section>
    )
  }

  return (
    <ModulesView
      organizationName={organizationName}
      modules={modules}
      locale={locale}
      savingKey={savingKey}
      confirmingKey={confirmingKey}
      error={error}
      onRequestToggle={handleRequestToggle}
      onConfirmDisable={(key) => void applyToggle(key, false)}
      onCancelDisable={() => setConfirmingKey(null)}
    />
  )
}
