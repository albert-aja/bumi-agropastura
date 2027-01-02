import type { Role } from '../types/api'
import { atLeast } from './roles'

export const VIEWS = [
  'Dashboard',
  'Alerts',
  'Losses',
  'Morning',
  'Calendar',
  'Zones',
  'Compare',
  'Irrigation',
  'Map',
  'Sensors',
  'WatchStation',
  'Actuation',
  'Fire',
  'Crops',
  'Palm',
  'Harvest',
  'Fertilizer',
  'Livestock',
  'Aquaculture',
  'Bioconversion',
  'Work',
  'Reports',
  'Inventory',
  'Lots',
  'PostProd',
  'Commerce',
  'Finance',
  'Company',
  'Team',
  'Modules',
  'Settings',
  'Profiles',
  'AuditLog',
  'Compliance',
  'GateLog',
  'Setup',
  'Devices',
  'Labels',
  'Help',
] as const

export type ViewId = (typeof VIEWS)[number]

export type MenuGroupId =
  | 'today'
  | 'land_water'
  | 'crops'
  | 'animals'
  | 'work_stock'
  | 'company'

export const MENU_GROUP_ORDER: readonly MenuGroupId[] = [
  'today',
  'land_water',
  'crops',
  'animals',
  'work_stock',
  'company',
]

export const SCOPE_TOKENS = [
  'all',
  'crop',
  'livestock',
  'inventory',
  'equipment',
  'post_production',
  'commerce',
  'water',
  'sensors',
  'map',
  'field_ops',
  'aquaculture',
  'bioconversion',
] as const

export type ScopeToken = (typeof SCOPE_TOKENS)[number]

export const MODULE_KEYS = [
  'crop_plantation',
  'horticulture_hydroponics',
  'livestock',
  'water_iot',
  'field_ops',
  'inventory',
  'health_biosecurity',
  'post_production',
  'commerce_b2b',
  'ag_business',
  'aquaculture',
  'bioconversion_substrate',
  'iot_actuation',
] as const

export type ModuleKey = (typeof MODULE_KEYS)[number]

export interface MenuItemSpec {
  id: ViewId
  group: MenuGroupId
  labelKey: string
  minRole: Role
  /** Parallel specialist roles granted visibility alongside ladder roles (never implies rank). */
  specialists?: readonly Role[]
  /** User needs 'all' OR at least one listed scope (if present and non-empty). */
  scopes?: readonly ScopeToken[]
  /** Active farm must have ALL listed modules enabled (=== true). */
  modules?: readonly ModuleKey[]
  /** Requires an active farm selected (offers no "All farms" selector option). */
  singleFarm?: boolean
}

export interface MenuAccessContext {
  role: Role | undefined
  scopes: readonly string[]
  modules: Record<string, boolean> | undefined
  activeFarmId: string | null | undefined
  /** Optional org-level preference hook: can ONLY exclude views, never grant access. */
  hiddenIds?: ReadonlySet<ViewId>
}

export interface MenuGroupView {
  id: MenuGroupId
  labelKey: string
  items: MenuItemSpec[]
}

const COMPANY_SCOPES: readonly ScopeToken[] = [
  'crop',
  'livestock',
  'inventory',
  'equipment',
  'field_ops',
  'commerce',
]

const LOT_SCOPES: readonly ScopeToken[] = [
  'crop',
  'livestock',
  'post_production',
  'commerce',
]

/**
 * Single source of truth for all web views across:
 * 1. Grouped sidebar navigation (AppShell.tsx)
 * 2. Hash-route guard (App.tsx)
 * 3. Quick Search navigation hits (QuickSearch.tsx)
 *
 * UI gating mirrors backend FarmAccessGuard + org_module_configs for UX hygiene.
 * Backend guards and RLS remain authoritative.
 */
export const MENU_REGISTRY: readonly MenuItemSpec[] = [
  // Group: today
  { id: 'Dashboard', group: 'today', labelKey: 'nav.dashboard', minRole: 'field_operator' },
  { id: 'Alerts', group: 'today', labelKey: 'nav.alerts', minRole: 'field_operator' },
  { id: 'Losses', group: 'today', labelKey: 'nav.losses', minRole: 'supervisor', scopes: ['livestock', 'aquaculture', 'crop', 'inventory', 'sensors'], singleFarm: true },
  { id: 'Morning', group: 'today', labelKey: 'nav.morning', minRole: 'field_operator', scopes: ['water'], singleFarm: true },
  { id: 'Calendar', group: 'today', labelKey: 'nav.calendar', minRole: 'field_operator', singleFarm: true },

  // Group: land_water
  { id: 'Zones', group: 'land_water', labelKey: 'nav.zones', minRole: 'field_operator', specialists: ['agronomist'], scopes: ['water', 'crop'] },
  { id: 'Compare', group: 'land_water', labelKey: 'nav.compare', minRole: 'field_operator', specialists: ['agronomist'], scopes: ['water'], singleFarm: true },
  { id: 'Irrigation', group: 'land_water', labelKey: 'nav.irrigation', minRole: 'field_operator', scopes: ['water'], singleFarm: true },
  { id: 'Map', group: 'land_water', labelKey: 'nav.map', minRole: 'field_operator', scopes: ['map'], singleFarm: true },
  { id: 'Sensors', group: 'land_water', labelKey: 'nav.sensors', minRole: 'field_operator', specialists: ['agronomist'], scopes: ['sensors'], modules: ['water_iot'] },
  { id: 'WatchStation', group: 'land_water', labelKey: 'nav.watchStation', minRole: 'field_operator', specialists: ['agronomist'], scopes: ['sensors'], modules: ['water_iot'], singleFarm: true },
  { id: 'Actuation', group: 'land_water', labelKey: 'nav.actuation', minRole: 'manager', scopes: ['sensors'], modules: ['iot_actuation'], singleFarm: true },
  { id: 'Fire', group: 'land_water', labelKey: 'nav.fire', minRole: 'field_operator', scopes: ['field_ops'], modules: ['field_ops'], singleFarm: true },

  // Group: crops
  { id: 'Crops', group: 'crops', labelKey: 'nav.crops', minRole: 'field_operator', specialists: ['agronomist'], scopes: ['crop'], modules: ['crop_plantation'], singleFarm: true },
  { id: 'Palm', group: 'crops', labelKey: 'nav.palm', minRole: 'field_operator', scopes: ['crop'], modules: ['crop_plantation'], singleFarm: true },
  { id: 'Harvest', group: 'crops', labelKey: 'nav.harvest', minRole: 'supervisor', scopes: ['crop'], modules: ['crop_plantation'], singleFarm: true },
  { id: 'Fertilizer', group: 'crops', labelKey: 'nav.fertilizer', minRole: 'field_operator', scopes: ['inventory', 'crop'], modules: ['inventory'], singleFarm: true },

  // Group: animals
  { id: 'Livestock', group: 'animals', labelKey: 'nav.livestock', minRole: 'field_operator', specialists: ['vet'], scopes: ['livestock'], modules: ['livestock'], singleFarm: true },
  { id: 'Aquaculture', group: 'animals', labelKey: 'nav.aquaculture', minRole: 'field_operator', scopes: ['aquaculture'], modules: ['aquaculture'], singleFarm: true },
  { id: 'Bioconversion', group: 'work_stock', labelKey: 'nav.bioconversion', minRole: 'field_operator', scopes: ['bioconversion'], modules: ['bioconversion_substrate'], singleFarm: true },

  // Group: work_stock
  { id: 'Work', group: 'work_stock', labelKey: 'nav.work', minRole: 'field_operator', scopes: ['field_ops'], modules: ['field_ops'], singleFarm: true },
  { id: 'Reports', group: 'work_stock', labelKey: 'nav.reports', minRole: 'field_operator', scopes: ['field_ops'], modules: ['field_ops'], singleFarm: true },
  { id: 'Inventory', group: 'work_stock', labelKey: 'nav.inventory', minRole: 'field_operator', scopes: ['inventory'], modules: ['inventory'], singleFarm: true },
  { id: 'Lots', group: 'work_stock', labelKey: 'nav.lots', minRole: 'field_operator', scopes: LOT_SCOPES, singleFarm: true },
  { id: 'PostProd', group: 'work_stock', labelKey: 'nav.postprod', minRole: 'field_operator', scopes: ['post_production'], modules: ['post_production'], singleFarm: true },
  { id: 'Commerce', group: 'work_stock', labelKey: 'nav.commerce', minRole: 'field_operator', scopes: ['commerce'], modules: ['commerce_b2b'], singleFarm: true },
  { id: 'Finance', group: 'work_stock', labelKey: 'nav.finance', minRole: 'manager', scopes: COMPANY_SCOPES, modules: ['ag_business'], singleFarm: true },

  // Group: company
  { id: 'Company', group: 'company', labelKey: 'nav.company', minRole: 'manager', scopes: COMPANY_SCOPES, modules: ['ag_business'], singleFarm: true },
  { id: 'Team', group: 'company', labelKey: 'nav.team', minRole: 'owner' },
  { id: 'Modules', group: 'company', labelKey: 'nav.modules', minRole: 'owner' },
  { id: 'Settings', group: 'company', labelKey: 'nav.settings', minRole: 'manager' },
  { id: 'Profiles', group: 'company', labelKey: 'nav.profiles', minRole: 'manager' },
  { id: 'AuditLog', group: 'company', labelKey: 'nav.auditlog', minRole: 'manager', singleFarm: true },
  { id: 'Compliance', group: 'company', labelKey: 'nav.compliance', minRole: 'field_operator', singleFarm: true },
  { id: 'GateLog', group: 'company', labelKey: 'nav.gatelog', minRole: 'field_operator', scopes: ['crop', 'livestock', 'aquaculture', 'field_ops'], modules: ['health_biosecurity'], singleFarm: true },
  { id: 'Setup', group: 'company', labelKey: 'nav.setup', minRole: 'field_operator', singleFarm: true },
  { id: 'Devices', group: 'company', labelKey: 'nav.devices', minRole: 'field_operator', scopes: ['sensors'], modules: ['water_iot'] },
  { id: 'Labels', group: 'company', labelKey: 'nav.labels', minRole: 'field_operator', singleFarm: true },
  { id: 'Help', group: 'company', labelKey: 'nav.help', minRole: 'field_operator', specialists: ['vet', 'agronomist'] },
]

export const MENU_BY_ID: Readonly<Record<ViewId, MenuItemSpec>> = Object.fromEntries(
  MENU_REGISTRY.map((item) => [item.id, item]),
) as Record<ViewId, MenuItemSpec>

export const SINGLE_FARM_VIEWS: readonly ViewId[] = MENU_REGISTRY
  .filter((item) => item.singleFarm)
  .map((item) => item.id)

export function getMenuItem(id: ViewId): MenuItemSpec {
  return MENU_BY_ID[id]
}

export function canAccessMenuItem(itemOrId: MenuItemSpec | ViewId, ctx: MenuAccessContext): boolean {
  const item = typeof itemOrId === 'string' ? MENU_BY_ID[itemOrId] : itemOrId
  if (!item) return false

  // Org preference hook can ONLY hide, never grant.
  if (ctx.hiddenIds?.has(item.id)) return false

  const roleAllowed = atLeast(ctx.role, item.minRole)
    || (ctx.role !== undefined && item.specialists?.includes(ctx.role) === true)
  if (!roleAllowed) return false

  if (item.singleFarm && !ctx.activeFarmId) return false

  if (item.scopes && item.scopes.length > 0) {
    const hasScope = ctx.scopes.includes('all') || item.scopes.some((s) => ctx.scopes.includes(s))
    if (!hasScope) return false
  }

  if (item.modules && item.modules.length > 0) {
    if (!ctx.modules) return false
    const allEnabled = item.modules.every((mod) => ctx.modules?.[mod] === true)
    if (!allEnabled) return false
  }

  return true
}

export function getVisibleMenuItems(ctx: MenuAccessContext): MenuItemSpec[] {
  return MENU_REGISTRY.filter((item) => canAccessMenuItem(item, ctx))
}

export function getVisibleMenuGroups(ctx: MenuAccessContext): MenuGroupView[] {
  const visible = getVisibleMenuItems(ctx)
  const groups: MenuGroupView[] = []
  for (const groupId of MENU_GROUP_ORDER) {
    const items = visible.filter((item) => item.group === groupId)
    if (items.length > 0) {
      groups.push({ id: groupId, labelKey: `nav.group.${groupId}`, items })
    }
  }
  return groups
}
