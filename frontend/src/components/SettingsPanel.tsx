import { useCallback, useEffect, useState, type FormEvent, type ReactNode } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { CalcConfigSummary, LossRule, LossType, OrgSettings } from '../types/api'
import { Badge, Button, Card, EmptyState, Notice, SectionHeader, SkeletonLoader, TableCard } from './ui'
import { farmTodayIso } from '../lib/farmDate'

const todayIso = () => farmTodayIso() // organization-level: no farm, so the browser day

const LIMITS: Record<LossType, ('minQuantity' | 'minKg')[]> = {
  cattle_death: ['minQuantity'],
  pond_mortality: ['minQuantity', 'minKg'],
  harvest_writeoff: ['minQuantity'],
  cold_spoilage: ['minKg'],
}

function LossRuleForm({ rule, locale, busy, onSave }: {
  rule: LossRule; locale: Locale; busy: boolean; onSave: (rule: LossRule) => void
}) {
  const [enabled, setEnabled] = useState(rule.enabled)
  const [values, setValues] = useState({ minQuantity: String(rule.minQuantity ?? ''), minKg: String(rule.minKg ?? '') })
  const hasLimit = LIMITS[rule.lossType].some((field) => Number(values[field]) > 0)
  return (
    <form className="form-grid" onSubmit={(e) => {
      e.preventDefault()
      onSave({
        lossType: rule.lossType,
        enabled: enabled && hasLimit,
        minQuantity: values.minQuantity ? Number(values.minQuantity) : null,
        minKg: values.minKg ? Number(values.minKg) : null,
      })
    }}>
      <label className="form-span">
        <span><input type="checkbox" checked={enabled && hasLimit} disabled={!hasLimit}
          onChange={(e) => setEnabled(e.target.checked)} /> {t(locale, `loss.type.${rule.lossType}`)}</span>
        {!hasLimit && <span className="muted text-xs">{t(locale, 'loss.rules.needLimit')}</span>}
      </label>
      {LIMITS[rule.lossType].map((field) => (
        <label key={field}>
          {t(locale, field === 'minKg' ? 'loss.rules.minKg' : `loss.rules.min.${rule.lossType}`)}
          <input type="number" min={field === 'minKg' ? '0.001' : '1'} step={field === 'minKg' ? '0.001' : '1'}
            value={values[field]} onChange={(e) => setValues((v) => ({ ...v, [field]: e.target.value }))} />
        </label>
      ))}
      <Button type="submit" variant="primary" disabled={busy}>{t(locale, 'ui.save')}</Button>
    </form>
  )
}

export function LossRulesView({ rules, locale, busy = false, onSave }: {
  rules: LossRule[]; locale: Locale; busy?: boolean; onSave: (rule: LossRule) => void
}) {
  return (
    <Card>
      <SectionHeader title={t(locale, 'loss.rules.heading')} description={t(locale, 'loss.rules.intro')} />
      <div className="space-y-4">
        {rules.map((rule) => <LossRuleForm key={rule.lossType} rule={rule} locale={locale} busy={busy} onSave={onSave} />)}
      </div>
    </Card>
  )
}

export function SettingsView({
  organizationName,
  settings,
  configs,
  locale,
  busy = false,
  error = '',
  notice = '',
  onSaveDefaults,
  onPublishConfig,
  children,
}: {
  children?: ReactNode
  organizationName: string
  settings: OrgSettings
  configs: CalcConfigSummary[]
  locale: Locale
  busy?: boolean
  error?: string
  notice?: string
  onSaveDefaults: (defaultHandoffBuyerName: string | null) => void
  onPublishConfig: (moduleKey: string, body: { effectiveFrom: string; config: Record<string, unknown>; notes?: string }) => void
}) {
  const [buyer, setBuyer] = useState(settings.defaultHandoffBuyerName ?? '')
  const [editingModule, setEditingModule] = useState<string | null>(null)
  const [effectiveFrom, setEffectiveFrom] = useState(todayIso)
  const [jsonText, setJsonText] = useState('')
  const [notes, setNotes] = useState('')
  const [jsonError, setJsonError] = useState('')

  useEffect(() => {
    setBuyer(settings.defaultHandoffBuyerName ?? '')
  }, [settings.defaultHandoffBuyerName])

  const submitDefaults = (e: FormEvent) => {
    e.preventDefault()
    onSaveDefaults(buyer.trim() || null)
  }

  const startEdit = (cfg: CalcConfigSummary) => {
    setEditingModule(cfg.module)
    setEffectiveFrom(todayIso())
    setJsonText(JSON.stringify(cfg.config, null, 2))
    setNotes('')
    setJsonError('')
  }

  const submitPublish = (e: FormEvent) => {
    e.preventDefault()
    if (!editingModule) return
    try {
      const parsed = JSON.parse(jsonText) as unknown
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        setJsonError(t(locale, 'settings.invalidJson'))
        return
      }
      setJsonError('')
      onPublishConfig(editingModule, {
        effectiveFrom,
        config: parsed as Record<string, unknown>,
        notes: notes.trim() || undefined,
      })
      setEditingModule(null)
    } catch {
      setJsonError(t(locale, 'settings.invalidJson'))
    }
  }

  return (
    <section className="page space-y-6">
      <SectionHeader
        title={t(locale, 'settings.heading')}
        description={organizationName ? t(locale, 'settings.orgSubtitle', { org: organizationName }) : undefined}
      />
      <p className="muted text-sm">{t(locale, 'settings.intro')}</p>
      {error && <Notice tone="error">{error}</Notice>}
      {notice && <Card><p role="status" className="text-sm font-medium">{notice}</p></Card>}

      <Card>
        <SectionHeader title={t(locale, 'settings.defaultsHeading')} />
        <form className="form-grid" onSubmit={submitDefaults}>
          <label>
            {t(locale, 'settings.defaultBuyer')}
            <input
              type="text"
              value={buyer}
              onChange={(e) => setBuyer(e.target.value)}
              maxLength={160}
            />
            <span className="muted text-xs">{t(locale, 'settings.defaultBuyerHint')}</span>
          </label>
          <Button type="submit" variant="primary" disabled={busy}>
            {t(locale, 'settings.saveDefaults')}
          </Button>
        </form>
      </Card>

      {editingModule && (() => {
        const currentCfg = configs.find((c) => c.module === editingModule)
        const sameDate = Boolean(currentCfg && currentCfg.effectiveFrom === effectiveFrom)
        const nextRev = sameDate ? (currentCfg?.revision ?? 1) + 1 : 1
        return (
        <Card>
          <SectionHeader title={editingModule} />
          <form className="space-y-3" onSubmit={submitPublish}>
            <div className="form-grid">
              <label>
                {t(locale, 'settings.col.effectiveFrom')}
                <input type="date" required value={effectiveFrom} onChange={(e) => setEffectiveFrom(e.target.value)} />
                {sameDate && (
                  <span className="muted text-xs">{t(locale, 'settings.sameDateHint', { rev: nextRev })}</span>
                )}
              </label>
              <label>
                {t(locale, 'settings.publishNotes')}
                <input type="text" value={notes} onChange={(e) => setNotes(e.target.value)} maxLength={500} />
              </label>
            </div>
            <label className="block">
              <span className="text-sm font-medium">{t(locale, 'settings.publishJson')}</span>
              <textarea
                className="mt-1 w-full rounded border p-2 font-mono text-xs"
                rows={8}
                value={jsonText}
                onChange={(e) => setJsonText(e.target.value)}
              />
            </label>
            {editingModule === 'fauna.ration' && (
              <Notice tone="warn">{t(locale, 'settings.rationStageHint')}</Notice>
            )}
            {jsonError && <Notice tone="error">{jsonError}</Notice>}
            <div className="flex flex-wrap gap-2">
              <Button type="submit" variant="primary" disabled={busy}>
                {t(locale, 'settings.action.publish')}
              </Button>
              <Button disabled={busy} onClick={() => setEditingModule(null)}>
                {t(locale, 'common.cancel')}
              </Button>
            </div>
          </form>
        </Card>
        )
      })()}

      <div className="space-y-3">
        <SectionHeader title={t(locale, 'settings.configsHeading')} />
        {configs.length === 0 ? (
          <EmptyState>{t(locale, 'settings.noConfigs')}</EmptyState>
        ) : (
          <TableCard>
            <thead>
              <tr>
                <th>{t(locale, 'settings.col.module')}</th>
                <th>{t(locale, 'settings.col.version')}</th>
                <th>{t(locale, 'settings.col.effectiveFrom')}</th>
                <th>{t(locale, 'settings.col.source')}</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {configs.map((cfg) => (
                <tr key={cfg.module}>
                  <td>
                    <div className="font-mono text-xs font-semibold">{cfg.module}</div>
                    {cfg.notes && <div className="muted text-xs">{cfg.notes}</div>}
                  </td>
                  <td>
                    v{cfg.version}
                    {(cfg.revision ?? 1) > 1 && (
                      <div className="mt-0.5">
                        <Badge tone="flag">{t(locale, 'settings.badge.correctionRev', { rev: cfg.revision ?? 1 })}</Badge>
                      </div>
                    )}
                  </td>
                  <td className="muted text-xs">{cfg.effectiveFrom}</td>
                  <td>
                    <div className="flex flex-wrap gap-1">
                      <Badge tone={cfg.orgOverride ? 'ok' : 'flag'}>
                        {t(locale, cfg.orgOverride ? 'settings.badge.orgOverride' : 'settings.badge.globalDefault')}
                      </Badge>
                      {cfg.isPlaceholder && (
                        <Badge tone="warn">{t(locale, 'settings.badge.placeholder')}</Badge>
                      )}
                    </div>
                  </td>
                  <td>
                    <Button variant="secondary" disabled={busy} onClick={() => startEdit(cfg)}>
                      {t(locale, 'settings.action.publish')}
                    </Button>
                  </td>
                </tr>
              ))}
            </tbody>
          </TableCard>
        )}
      </div>
      {children}
    </section>
  )
}

export default function SettingsPanel({
  organizationId,
  organizationName,
  locale,
}: {
  organizationId: string
  organizationName: string
  locale: Locale
}) {
  const [settings, setSettings] = useState<OrgSettings | null>(null)
  const [configs, setConfigs] = useState<CalcConfigSummary[]>([])
  const [lossRules, setLossRules] = useState<LossRule[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  const load = useCallback(async () => {
    try {
      const [s, c, r] = await Promise.all([
        api.getOrgSettings(organizationId),
        api.listCalcConfigs(organizationId),
        api.lossRules(organizationId),
      ])
      setLossRules(r)
      setSettings(s)
      setConfigs(c)
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    }
  }, [organizationId, locale])

  useEffect(() => {
    void load()
  }, [load])

  const run = async (work: () => Promise<void>) => {
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await work()
      await load()
    } catch (e) {
      setError((e instanceof Error ? e.message : String(e)) || t(locale, 'ui.offline'))
    } finally {
      setBusy(false)
    }
  }

  if (!settings) {
    return (
      <section className="page">
        {error ? <Notice tone="error">{error}</Notice> : <SkeletonLoader rows={5} label={t(locale, 'ui.loading')} />}
      </section>
    )
  }

  return (
    <SettingsView
      organizationName={organizationName}
      settings={settings}
      configs={configs}
      locale={locale}
      busy={busy}
      error={error}
      notice={notice}
      onSaveDefaults={(buyer) => void run(async () => {
        await api.updateOrgSettings(organizationId, { defaultHandoffBuyerName: buyer })
        setNotice(t(locale, 'settings.defaultsSaved'))
      })}
      onPublishConfig={(moduleKey, body) => void run(async () => {
        await api.publishCalcConfig(organizationId, moduleKey, body)
        setNotice(t(locale, 'settings.published'))
      })}
    >
      <LossRulesView rules={lossRules} locale={locale} busy={busy}
        onSave={(rule) => void run(async () => {
          await api.saveLossRule(organizationId, rule)
          setNotice(t(locale, 'form.saved'))
        })} />
    </SettingsView>
  )
}
