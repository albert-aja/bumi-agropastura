import { describe, expect, it } from 'vitest'
import { en } from '../i18n/en'
import { id } from '../i18n/id'
import {
  MENU_GROUP_ORDER,
  MENU_REGISTRY,
  VIEWS,
  canAccessMenuItem,
  getVisibleMenuGroups,
  getVisibleMenuItems,
  type MenuAccessContext,
  type ModuleKey,
  type ViewId,
} from './menuRegistry'

const ALL_MODULES: Record<ModuleKey, boolean> = {
  crop_plantation: true,
  horticulture_hydroponics: true,
  livestock: true,
  water_iot: true,
  field_ops: true,
  inventory: true,
  health_biosecurity: true,
  post_production: true,
  commerce_b2b: true,
  ag_business: true,
  aquaculture: true,
  bioconversion_substrate: true,
  iot_actuation: true,
}

const fullAccess = (overrides: Partial<MenuAccessContext> = {}): MenuAccessContext => ({
  role: 'owner',
  scopes: ['all'],
  modules: { ...ALL_MODULES },
  activeFarmId: 'farm-1',
  ...overrides,
})

describe('menuRegistry', () => {
  it('covers all 39 views with unique IDs, valid groups, valid minRole, and EN/ID label keys', () => {
    expect(VIEWS.length).toBe(39)
    expect(MENU_REGISTRY.length).toBe(39)

    const seen = new Set<ViewId>()
    const validGroups = new Set(MENU_GROUP_ORDER)
    const validRoles = new Set(['field_operator', 'supervisor', 'manager', 'owner'])

    for (const item of MENU_REGISTRY) {
      expect(seen.has(item.id)).toBe(false)
      seen.add(item.id)
      expect(validGroups.has(item.group)).toBe(true)
      expect(validRoles.has(item.minRole)).toBe(true)
      expect(Object.prototype.hasOwnProperty.call(en, item.labelKey)).toBe(true)
      expect(Object.prototype.hasOwnProperty.call(id, item.labelKey)).toBe(true)
    }

    for (const groupId of MENU_GROUP_ORDER) {
      expect(Object.prototype.hasOwnProperty.call(en, `nav.group.${groupId}`)).toBe(true)
      expect(Object.prototype.hasOwnProperty.call(id, `nav.group.${groupId}`)).toBe(true)
    }

    expect(seen.size).toBe(VIEWS.length)
  })

  it('hides exact views when individual org modules are disabled', () => {
    const cases: Array<[ModuleKey, ViewId[]]> = [
      ['ag_business', ['Company', 'Finance']],
      ['crop_plantation', ['Crops', 'Palm', 'Harvest']],
      ['inventory', ['Inventory', 'Fertilizer']],
      ['aquaculture', ['Aquaculture']],
      ['livestock', ['Livestock']],
      ['post_production', ['PostProd']],
      ['commerce_b2b', ['Commerce']],
      ['field_ops', ['Fire', 'Work', 'Reports']],
      ['water_iot', ['Sensors', 'WatchStation', 'Devices']],
      ['iot_actuation', ['Actuation']],
    ]

    for (const [moduleKey, expectedHidden] of cases) {
      const ctx = fullAccess({ modules: { ...ALL_MODULES, [moduleKey]: false } })
      const visible = new Set(getVisibleMenuItems(ctx).map((i) => i.id))
      for (const viewId of expectedHidden) {
        expect(visible.has(viewId), `${viewId} should be hidden when ${moduleKey} is off`).toBe(false)
      }
      expect(visible.has('Dashboard')).toBe(true)
    }
  })

  it('keeps Modules owner-only with no module gate and allows crop scope on Fertilizer', () => {
    const allOff = Object.fromEntries(Object.keys(ALL_MODULES).map((k) => [k, false])) as Record<ModuleKey, boolean>
    expect(canAccessMenuItem('Modules', fullAccess({ role: 'owner', modules: allOff, activeFarmId: null }))).toBe(true)
    expect(canAccessMenuItem('Modules', fullAccess({ role: 'manager' }))).toBe(false)
    expect(canAccessMenuItem('Modules', fullAccess({ role: 'supervisor' }))).toBe(false)
    expect(canAccessMenuItem('Modules', fullAccess({ role: 'field_operator' }))).toBe(false)
    expect(canAccessMenuItem('Team', fullAccess({ role: 'owner', modules: allOff, activeFarmId: null }))).toBe(true)
    expect(canAccessMenuItem('Team', fullAccess({ role: 'manager' }))).toBe(false)
    expect(canAccessMenuItem('Team', fullAccess({ role: 'supervisor' }))).toBe(false)
    expect(canAccessMenuItem('Team', fullAccess({ role: 'field_operator' }))).toBe(false)

    const cropScoped = fullAccess({ role: 'supervisor', scopes: ['crop'] })
    expect(canAccessMenuItem('Fertilizer', cropScoped)).toBe(true)
    const waterScoped = fullAccess({ role: 'supervisor', scopes: ['water'] })
    expect(canAccessMenuItem('Fertilizer', waterScoped)).toBe(false)
  })

  it('enforces domain scopes and satisfies all scope checks with "all"', () => {
    const cropOnly = fullAccess({ role: 'supervisor', scopes: ['crop'] })
    const cropVisible = new Set(getVisibleMenuItems(cropOnly).map((i) => i.id))
    expect(cropVisible.has('Palm')).toBe(true)
    expect(cropVisible.has('Harvest')).toBe(true)
    expect(cropVisible.has('Crops')).toBe(true)
    expect(cropVisible.has('Aquaculture')).toBe(false)
    expect(cropVisible.has('Livestock')).toBe(false)
    expect(cropVisible.has('Inventory')).toBe(false)
    expect(cropVisible.has('Fire')).toBe(false)
    expect(cropVisible.has('Map')).toBe(false)

    const allScope = fullAccess({ role: 'owner', scopes: ['all'] })
    expect(getVisibleMenuItems(allScope).length).toBe(39)
  })

  it('enforces minRole so lower roles cannot see manager+ or supervisor+ views', () => {
    const operator = fullAccess({ role: 'field_operator' })
    expect(canAccessMenuItem('Finance', operator)).toBe(false)
    expect(canAccessMenuItem('Company', operator)).toBe(false)
    expect(canAccessMenuItem('Harvest', operator)).toBe(false)
    expect(canAccessMenuItem('Dashboard', operator)).toBe(true)

    const supervisor = fullAccess({ role: 'supervisor' })
    expect(canAccessMenuItem('Harvest', supervisor)).toBe(true)
    expect(canAccessMenuItem('Finance', supervisor)).toBe(false)
    expect(canAccessMenuItem('Company', supervisor)).toBe(false)

    const manager = fullAccess({ role: 'manager' })
    expect(canAccessMenuItem('Finance', manager)).toBe(true)
    expect(canAccessMenuItem('Company', manager)).toBe(true)
  })

  it('omits groups that have zero visible items', () => {
    const ctx = fullAccess({
      modules: { ...ALL_MODULES, livestock: false, aquaculture: false },
    })
    const groupIds = getVisibleMenuGroups(ctx).map((g) => g.id)
    expect(groupIds).not.toContain('animals')
    expect(groupIds).toContain('today')
  })

  it('requires activeFarmId for singleFarm views', () => {
    const noFarm = fullAccess({ activeFarmId: null })
    expect(canAccessMenuItem('Dashboard', noFarm)).toBe(true)
    expect(canAccessMenuItem('Alerts', noFarm)).toBe(true)
    expect(canAccessMenuItem('Zones', noFarm)).toBe(true)
    expect(canAccessMenuItem('Palm', noFarm)).toBe(false)
    expect(canAccessMenuItem('Aquaculture', noFarm)).toBe(false)
  })

  it('allows hiddenIds to exclude authorized items and never reveal unauthorized items', () => {
    const hiddenIds = new Set<ViewId>(['Palm', 'Company', 'Aquaculture'])
    const operator = fullAccess({
      role: 'field_operator',
      scopes: ['crop'],
      modules: { ...ALL_MODULES, aquaculture: false },
      hiddenIds,
    })

    // Palm was allowed by role/scope/module, now hidden by org pref
    expect(canAccessMenuItem('Palm', operator)).toBe(false)
    // Company & Aquaculture remain denied even if hiddenIds changes
    expect(canAccessMenuItem('Company', operator)).toBe(false)
    expect(canAccessMenuItem('Aquaculture', operator)).toBe(false)
    // Crops remains visible
    expect(canAccessMenuItem('Crops', operator)).toBe(true)

    // Empty hiddenIds still cannot reveal unauthorized items
    const noHide = fullAccess({
      role: 'field_operator',
      scopes: ['crop'],
      modules: { ...ALL_MODULES, aquaculture: false },
      hiddenIds: new Set<ViewId>(),
    })
    expect(canAccessMenuItem('Company', noHide)).toBe(false)
    expect(canAccessMenuItem('Aquaculture', noHide)).toBe(false)
  })

  it('isolates parallel specialist roles (vet, agronomist) from unrelated menus', () => {
    const vetCtx = fullAccess({ role: 'vet', scopes: ['livestock'] })
    const vetVisible = new Set(getVisibleMenuItems(vetCtx).map((i) => i.id))
    expect(vetVisible).toEqual(new Set<ViewId>(['Livestock', 'Help']))

    const agroCtx = fullAccess({ role: 'agronomist', scopes: ['crop', 'water', 'sensors'] })
    const agroVisible = new Set(getVisibleMenuItems(agroCtx).map((i) => i.id))
    expect(agroVisible).toEqual(new Set<ViewId>(['Zones', 'Compare', 'Sensors', 'WatchStation', 'Crops', 'Help']))
    expect(agroVisible.has('Finance')).toBe(false)
    expect(agroVisible.has('Commerce')).toBe(false)
    expect(agroVisible.has('Work')).toBe(false)
    expect(agroVisible.has('Livestock')).toBe(false)
    expect(agroVisible.has('Team')).toBe(false)
    expect(agroVisible.has('Modules')).toBe(false)
    expect(agroVisible.has('Setup')).toBe(false)
  })
})
