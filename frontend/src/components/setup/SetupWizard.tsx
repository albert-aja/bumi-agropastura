import { useCallback, useEffect, useRef, useState } from 'react'
import { api } from '../../api/client'
import { t, type Locale } from '../../i18n'
import { canOpen, nextStep, type WizardStep } from '../../lib/wizard'
import type { Farm, SetupOptions, SetupProgress, WaterNetwork, ZoneSummary } from '../../types/api'
import { Button, Card, Notice } from '../ui'
import type { Role } from '../../types/api'
import PresetSection from './PresetSection'
import { BlocksStep, CropsStep, FarmStep, WaterStep, ZonesStep } from './FarmSteps'

const STEPS: WizardStep[] = ['farm', 'blocks', 'zones', 'crops', 'water']

function isStepDone(step: WizardStep, farm: Farm | null, progress: SetupProgress | null): boolean {
  if (step === 'farm') return Boolean(farm)
  if (!progress) return false
  if (step === 'blocks') return progress.blocks > 0
  if (step === 'zones') return progress.zones > 0
  if (step === 'crops') return progress.crops > 0
  return progress.waterLines > 0
}

/** Pure presentational view exported for SSR tests. Opens at the first incomplete step of the farm. */
export function WizardView({
  organizationId,
  orgRole,
  onModulesChanged,
  farm,
  progress,
  options,
  network,
  zones,
  locale,
  onChanged,
  onFinish,
}: {
  organizationId: string
  orgRole?: Role
  onModulesChanged?: () => void
  farm: Farm | null
  progress: SetupProgress | null
  options: SetupOptions
  network: WaterNetwork
  zones: ZoneSummary[]
  locale: Locale
  onChanged: (farmId?: string) => void
  onFinish: () => void
}) {
  const initialStep: WizardStep = (() => {
    const nxt = nextStep(farm ? progress : null)
    return nxt === 'done' ? 'water' : nxt
  })()
  const [step, setStep] = useState<WizardStep>(initialStep)
  const [showPresets, setShowPresets] = useState(false)
  const seededForRef = useRef({ farmId: farm?.id ?? null, seeded: Boolean(farm && progress) })

  useEffect(() => {
    const currentId = farm?.id ?? null
    if (seededForRef.current.farmId !== currentId) {
      seededForRef.current.farmId = currentId
      seededForRef.current.seeded = false
    }
    if (!currentId) {
      setStep('farm')
      return
    }
    if (progress && !seededForRef.current.seeded) {
      const nxt = nextStep(progress)
      setStep(nxt === 'done' ? 'water' : nxt)
      seededForRef.current.seeded = true
    }
  }, [farm?.id, progress])

  return (
    <section className="page space-y-4">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="m-0">{t(locale, 'wizard.title')}</h2>
        {farm && (
          <Button type="button" variant="secondary" onClick={onFinish}>
            {t(locale, 'wizard.finishLater')}
          </Button>
        )}
      </div>

      <nav className="flex flex-wrap gap-2" aria-label={t(locale, 'wizard.title')}>
        {STEPS.map((s, idx) => {
          const allowed = s === 'farm' ? !farm : canOpen(s, farm ? progress : null)
          const done = isStepDone(s, farm, progress)
          const active = !showPresets && step === s
          return (
            <button
              key={s}
              type="button"
              disabled={!allowed}
              className={`rounded border px-3 py-1.5 text-sm ${active ? 'font-semibold border-current' : 'muted'}`}
              onClick={() => { setShowPresets(false); setStep(s) }}
            >
              {idx + 1}. {t(locale, `wizard.step.${s}`)}{done ? ' ✓' : ''}
            </button>
          )
        })}
        <button
          type="button"
          aria-pressed={showPresets}
          className={`rounded border px-3 py-1.5 text-sm ${showPresets ? 'font-semibold border-current' : 'muted'}`}
          onClick={() => setShowPresets(true)}
        >
          {t(locale, 'preset.tab')}
        </button>
      </nav>

      {showPresets && (
        <Card>
          <PresetSection organizationId={organizationId} orgRole={orgRole} locale={locale} onModulesChanged={onModulesChanged} />
        </Card>
      )}

      {/* hidden, not unmounted: a half-filled step form keeps its input */}
      <div hidden={showPresets}>
      <Card>
        {step === 'farm' && (
          <FarmStep
            organizationId={organizationId}
            locale={locale}
            onCreated={(newFarmId) => {
              onChanged(newFarmId)
              setStep('blocks')
            }}
          />
        )}
        {step === 'blocks' && farm && (
          <BlocksStep
            farmId={farm.id}
            locale={locale}
            options={options}
            onSaved={() => onChanged(farm.id)}
            onNext={() => setStep('zones')}
          />
        )}
        {step === 'zones' && farm && (
          <ZonesStep
            farm={farm}
            locale={locale}
            options={options}
            zones={zones}
            onSaved={() => onChanged(farm.id)}
            onNext={() => setStep('crops')}
          />
        )}
        {step === 'crops' && farm && (
          <CropsStep
            farm={farm}
            locale={locale}
            options={options}
            zones={zones}
            onSaved={() => onChanged(farm.id)}
            onNext={() => setStep('water')}
          />
        )}
        {step === 'water' && farm && (
          <WaterStep
            farmId={farm.id}
            locale={locale}
            network={network}
            zones={zones}
            waterLineCount={progress?.waterLines ?? 0}
            onSaved={() => onChanged(farm.id)}
            onFinish={onFinish}
          />
        )}
      </Card>
      </div>
    </section>
  )
}

export default function SetupWizard({ organizationId, orgRole, onModulesChanged, farm, locale, onChanged, onFinish }: {
  organizationId: string
  orgRole?: Role
  onModulesChanged?: () => void
  farm: Farm | null
  locale: Locale
  onChanged: (farmId?: string) => void
  onFinish: () => void
}) {
  const [progress, setProgress] = useState<SetupProgress | null>(null)
  const [options, setOptions] = useState<SetupOptions>({ blocks: [], soils: [], crops: [] })
  const [network, setNetwork] = useState<WaterNetwork>({
    pumps: [], manifolds: [], waterSources: [], nodes: [], edges: [], zoneLinks: [],
  })
  const [zones, setZones] = useState<ZoneSummary[]>([])
  const [error, setError] = useState('')
  const [rev, setRev] = useState(0)

  const reload = useCallback(async () => {
    if (!farm) return
    try {
      const [p, o, n, z] = await Promise.all([
        api.setupProgress(farm.id),
        api.setupOptions(farm.id),
        api.waterNetwork(farm.id),
        api.zones(farm.id),
      ])
      setProgress(p)
      setOptions(o)
      setNetwork(n)
      setZones(z)
      setError('')
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err))
    }
  }, [farm])

  useEffect(() => { void reload() }, [reload, rev])

  return (
    <>
      {error && <div className="px-6 pt-3"><Notice tone="error">{error}</Notice></div>}
      <WizardView
        organizationId={organizationId}
        orgRole={orgRole}
        onModulesChanged={onModulesChanged}
        farm={farm}
        progress={progress}
        options={options}
        network={network}
        zones={zones}
        locale={locale}
        onChanged={(farmId) => {
          setRev((n) => n + 1)
          onChanged(farmId)
        }}
        onFinish={onFinish}
      />
    </>
  )
}
