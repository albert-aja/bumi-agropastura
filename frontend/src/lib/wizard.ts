import { ApiError } from '../api/client'
import type { OrganizationInfo, SetupProgress } from '../types/api'
import type { FieldSpec } from './forms'

export type StartScreen = 'app' | 'code' | 'farm' | 'askOwner'
export type WizardStep = 'farm' | 'blocks' | 'zones' | 'crops' | 'water' | 'done'
export type ChecklistItem = 'location' | 'baseline' | 'device' | 'reading'

export const TIME_ZONES = ['Asia/Jakarta', 'Asia/Pontianak', 'Asia/Makassar', 'Asia/Jayapura'] as const

const SETUP_ERROR_CODES = new Set([
  'SETUP_CODE_INVALID',
  'TIMEZONE_UNKNOWN',
  'ZONE_NEEDS_AREA',
  'ZONE_OVERLAP',
  'CROP_START_FUTURE',
  'CROP_START_OVERLAP',
  'CROP_STAGE_UNKNOWN',
  'ZONE_HAS_CROP',
  'WATER_SHARE_OVER',
])

export const WIZARD_FIELDS: Record<'code' | 'farm' | 'block' | 'zone' | 'crop' | 'line', FieldSpec[]> = {
  code: [
    { key: 'code', kind: 'text', maxLength: 64 },
    { key: 'companyName', kind: 'text', maxLength: 120 },
  ],
  farm: [
    { key: 'code', kind: 'text', maxLength: 40 },
    { key: 'name', kind: 'text', maxLength: 120 },
    { key: 'timezone', kind: 'select', options: [...TIME_ZONES] },
    { key: 'latitude', kind: 'number', min: -90, max: 90, optional: true },
    { key: 'longitude', kind: 'number', min: -180, max: 180, optional: true },
    { key: 'elevationM', kind: 'number', optional: true },
  ],
  block: [
    { key: 'code', kind: 'text', maxLength: 40 },
    { key: 'name', kind: 'text', maxLength: 120 },
    { key: 'areaHa', kind: 'number', min: 0.0001, optional: true },
  ],
  zone: [
    { key: 'code', kind: 'text', maxLength: 40 },
    { key: 'name', kind: 'text', maxLength: 120 },
    { key: 'blockId', kind: 'select', optional: true },
    { key: 'soilProfileVersionId', kind: 'select' },
    { key: 'areaHa', kind: 'number', min: 0.0001, optional: true },
  ],
  crop: [
    { key: 'zoneId', kind: 'select' },
    { key: 'cropProfileVersionId', kind: 'select' },
    { key: 'stage', kind: 'select', dependsOn: 'cropProfileVersionId' },
    { key: 'startDate', kind: 'date' },
  ],
  line: [
    { key: 'code', kind: 'text', maxLength: 40 },
    { key: 'name', kind: 'text', maxLength: 120 },
    { key: 'flowRateLMin', kind: 'number', min: 0.01 },
  ],
}

export function startScreen(farmCount: number, orgs: OrganizationInfo[]): StartScreen {
  if (farmCount > 0) return 'app'
  if (orgs.length === 0) return 'code'
  return orgs.some((o) => o.role === 'owner') ? 'farm' : 'askOwner'
}

export function nextStep(p: SetupProgress | null): WizardStep {
  if (!p) return 'farm'
  if (p.zones === 0) return p.blocks === 0 ? 'blocks' : 'zones'
  if (p.crops === 0) return 'crops'
  if (p.waterLines === 0) return 'water'
  return 'done'
}

export function canOpen(step: WizardStep, p: SetupProgress | null): boolean {
  if (step === 'farm') return true
  if (!p) return false
  if (step === 'blocks' || step === 'zones') return true
  if (step === 'crops') return p.zones > 0
  if (step === 'water') return p.zones > 0
  return p.zones > 0 && p.crops > 0 && p.waterLines > 0
}

export function hectaresToM2(ha: number): number {
  return Math.round(ha * 10000 * 100) / 100
}

export function sharesOk(shares: number[]): boolean {
  if (shares.length === 0) return false
  if (shares.some((s) => !Number.isFinite(s) || s <= 0 || s > 1)) return false
  const sum = shares.reduce((acc, s) => acc + s, 0)
  return sum <= 1 + 1e-6
}

export function setupErrorKey(e: unknown): string | null {
  if (e instanceof ApiError) {
    if (e.code && SETUP_ERROR_CODES.has(e.code)) return `wizard.err.${e.code}`
    if (e.status === 409) return 'wizard.err.duplicate'
  }
  return null
}

export function openChecklist(p: SetupProgress): ChecklistItem[] {
  const order: ChecklistItem[] = ['location', 'baseline', 'device', 'reading']
  return order.filter((k) => !p[k])
}

/** Today's YYYY-MM-DD date in the given IANA time zone. */
export function todayInTimeZone(timeZone: string, now: Date = new Date()): string {
  try {
    return new Intl.DateTimeFormat('en-CA', {
      timeZone,
      year: 'numeric',
      month: '2-digit',
      day: '2-digit',
    }).format(now)
  } catch {
    return now.toISOString().slice(0, 10)
  }
}

export function makeIdempotencyKey(): string {
  return typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `wiz-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`
}
