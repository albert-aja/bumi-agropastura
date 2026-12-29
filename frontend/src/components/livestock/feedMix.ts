import type { FeedNutrientSpec } from '../../types/api'

export const KG_PER_UOM: Record<string, number> = { kg: 1, g: 0.001, kuintal: 100, t: 1000 }

export interface MixPart {
  kg: number
  spec: Pick<FeedNutrientSpec, 'dryMatterPct' | 'crudeProteinPct' | 'meMjKg'> | undefined
  /** IDR per kg as fed; null when the lot has no price */
  costPerKg: number | null
}

export interface MixPreview {
  totalKg: number
  dryMatterPct: number | null
  crudeProteinPct: number | null
  meMjKg: number | null
  costPerKg: number | null
}

/** Same weighting as the server (FeedBlend): DM by wet kg, CP and ME by dry-matter kg. A missing figure stays null. */
export function mixPreview(parts: MixPart[]): MixPreview {
  const totalKg = parts.reduce((sum, p) => sum + p.kg, 0)
  const cost = totalKg > 0 && parts.every((p) => p.costPerKg != null)
    ? parts.reduce((sum, p) => sum + p.kg * p.costPerKg!, 0) / totalKg : null
  if (!(totalKg > 0) || parts.some((p) => p.spec?.dryMatterPct == null)) {
    return { totalKg, dryMatterPct: null, crudeProteinPct: null, meMjKg: null, costPerKg: cost }
  }
  const dry = parts.reduce((sum, p) => sum + p.kg * p.spec!.dryMatterPct!, 0)
  const onDry = (field: 'crudeProteinPct' | 'meMjKg') =>
    parts.some((p) => p.spec![field] == null) ? null
      : parts.reduce((sum, p) => sum + p.kg * p.spec!.dryMatterPct! * p.spec![field]!, 0) / dry
  return {
    totalKg,
    dryMatterPct: dry / totalKg,
    crudeProteinPct: onDry('crudeProteinPct'),
    meMjKg: onDry('meMjKg'),
    costPerKg: cost,
  }
}
