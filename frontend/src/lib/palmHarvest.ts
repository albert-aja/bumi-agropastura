import type { PalmHarvestRequest } from '../types/api'

/** Blank stays null (missing), never coerced to 0. */
export function optionalNum(raw: string): number | null {
  const trimmed = raw.trim()
  if (!trimmed) return null
  const n = Number(trimmed)
  return Number.isFinite(n) ? n : null
}

/** Builds a palm harvest request preserving observed 0 and keeping blank optional fields null. */
export function buildPalmHarvestRequest(input: {
  id: string
  blockId: string
  harvestDate: string
  bunchCount: string
  totalWeightKg: string
  unharvestedBunches: string
  uncollectedBunches: string
  looseFruitLossKg: string
  harvesterName: string
  note: string
  observedAt: string
}): PalmHarvestRequest | null {
  const rawBunches = input.bunchCount.trim()
  if (!input.blockId || !input.harvestDate || rawBunches === '') return null
  const bunches = Number(rawBunches)
  if (!Number.isInteger(bunches) || bunches < 0) return null
  return {
    id: input.id,
    blockId: input.blockId,
    harvestDate: input.harvestDate,
    bunchCount: bunches,
    totalWeightKg: optionalNum(input.totalWeightKg),
    unharvestedBunches: optionalNum(input.unharvestedBunches),
    uncollectedBunches: optionalNum(input.uncollectedBunches),
    looseFruitLossKg: optionalNum(input.looseFruitLossKg),
    harvesterName: input.harvesterName.trim() || null,
    note: input.note.trim() || null,
    observedAt: input.observedAt,
  }
}
