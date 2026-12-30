import { api } from '../api/client'
import type { Farm, ZoneSummary } from '../types/api'
import { farmLocalDate } from './dates'
import type { MorningBriefingInput } from './morningBriefing'
import { atLeast } from './roles'

export type BriefingExtras = Pick<MorningBriefingInput,
  'shiftHandovers' | 'unsettledFeedShortfalls' | 'overdueWorkOrders' | 'pendingIrrigationPlans'>

/** Nothing fetched yet: every section is unavailable rather than empty. */
export const UNLOADED_EXTRAS: BriefingExtras = {
  shiftHandovers: null, unsettledFeedShortfalls: null, overdueWorkOrders: null, pendingIrrigationPlans: null,
}

export interface BriefingAccess {
  modulesByFarm?: Record<string, Record<string, boolean>>
  scopesByFarm?: Record<string, string[]>
}

/** One source for one farm; `allowed` false means this account cannot see it. */
interface Source<T> { allowed: boolean; load: () => Promise<T[]> }

/** undefined: no farm has the module. null: at least one part is unknown, so no partial list is shown. */
async function gather<T>(sources: Source<T>[]): Promise<T[] | null | undefined> {
  if (sources.length === 0) return undefined
  if (sources.some((s) => !s.allowed)) return null
  try {
    return (await Promise.all(sources.map((s) => s.load()))).flat()
  } catch {
    return null
  }
}

export async function loadBriefingExtras(farms: Farm[], zones: ZoneSummary[], access: BriefingAccess): Promise<BriefingExtras> {
  const enabled = (farm: Farm, ...modules: string[]) => {
    const own = access.modulesByFarm?.[farm.id]
    return !own || modules.some((m) => own[m] === true)
  }
  const scoped = (farm: Farm, scope: string) => {
    const own = access.scopesByFarm?.[farm.id]
    return !own || own.includes('all') || own.includes(scope)
  }
  const zoneCode = (id: string | null) => zones.find((z) => z.id === id)?.code ?? null

  const [shiftHandovers, overdueWorkOrders, pendingIrrigationPlans, unsettledFeedShortfalls] = await Promise.all([
    gather(farms.map((farm) => ({
      allowed: true,
      load: async () => (await api.listShiftHandovers(farm.id, 1)).slice(0, 1).map((h) => ({ ...h, farmName: farm.name })),
    }))),
    gather(farms.filter((f) => enabled(f, 'field_ops')).map((farm) => ({
      allowed: scoped(farm, 'field_ops'),
      load: async () => {
        const today = farmLocalDate(farm.timezone)
        return (await api.workOrders(farm.id))
          .filter((o) => o.dueDate != null && o.dueDate < today && (o.status === 'assigned' || o.status === 'in_progress'))
          .map((o) => ({ title: o.title, zoneCode: zoneCode(o.zoneId), dueDate: o.dueDate!, priority: o.priority }))
      },
    }))),
    gather(farms.filter((f) => enabled(f, 'crop_plantation', 'horticulture_hydroponics')).map((farm) => ({
      allowed: scoped(farm, 'water'),
      load: async () => (await api.irrigationPlans(farm.id))
        .filter((p) => p.status === 'suggested' || p.status === 'pending_approval')
        .map((p) => ({ zoneCode: zoneCode(p.zoneId) ?? '—', planDate: p.planDate, plannedDepthMm: p.plannedDepthMm, status: p.status })),
    }))),
    gather([
      ...farms.filter((f) => enabled(f, 'livestock')).map((farm) => ({
        allowed: atLeast(farm.role, 'supervisor') && scoped(farm, 'livestock'),
        load: async () => (await api.unsettledFeedings(farm.id)).feedings
          .map((f) => ({ name: f.groupName, code: f.groupCode, requestedKg: f.requestedKg, issuedKg: f.issuedKg })),
      })),
      ...farms.filter((f) => enabled(f, 'aquaculture')).map((farm) => ({
        allowed: atLeast(farm.role, 'supervisor') && scoped(farm, 'aquaculture'),
        load: async () => (await api.aquaUnsettledFeedings(farm.id)).feedings
          .map((f) => ({ name: f.cohortCode, code: f.cohortCode, requestedKg: f.requestedKg, issuedKg: f.issuedKg })),
      })),
    ]),
  ])
  return { shiftHandovers, overdueWorkOrders, pendingIrrigationPlans, unsettledFeedShortfalls }
}
