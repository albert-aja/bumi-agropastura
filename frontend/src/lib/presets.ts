import type { OrgModuleConfig } from '../types/api'
import type { ModuleKey } from './menuRegistry'

/** PLACEHOLDER starter templates: advisory suggestions, not agronomist-confirmed settings. */
export const SETUP_PRESETS = [
  { id: 'palm_cattle', modules: ['crop_plantation', 'livestock', 'inventory', 'field_ops'] },
  { id: 'aquaculture', modules: ['aquaculture', 'inventory'] },
  { id: 'horticulture', modules: ['crop_plantation', 'horticulture_hydroponics', 'inventory'] },
] as const satisfies readonly { id: string; modules: readonly ModuleKey[] }[]

export type PresetId = (typeof SETUP_PRESETS)[number]['id']

/** current is null when the switch state could not be read: unknown, not off. */
export function presetRows(id: PresetId, current: OrgModuleConfig[] | null) {
  const preset = SETUP_PRESETS.find((p) => p.id === id)!
  return preset.modules.map((moduleKey) => ({
    moduleKey,
    current: current?.find((m) => m.moduleKey === moduleKey)?.enabled ?? null,
  }))
}
