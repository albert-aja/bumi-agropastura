/** QR label content read by the mobile scanner (`scan_target.dart`): `bumi://v1/{type}/{id}`. */
export type LabelType = 'zone' | 'group' | 'pen' | 'equipment' | 'work_order' | 'manure_lot'
/** Manure lot labels are printed from the manure screen, not listed on the labels page. */
export type ListedLabelType = Exclude<LabelType, 'manure_lot'>

export const LABEL_TYPES: ListedLabelType[] = ['zone', 'group', 'pen', 'equipment', 'work_order']

export type LabelSheetPresetId = 'free' | 'a4_24' | 'a4_12' | 'thermal_50x30' | 'thermal_40x40'

export interface LabelSheetPreset {
  id: LabelSheetPresetId
  labelKey: string
  className: string
  columns: number | null
  widthMm: number
  heightMm: number | null
}

export const LABEL_SHEET_PRESETS: readonly LabelSheetPreset[] = [
  { id: 'free', labelKey: 'labels.preset.free', className: 'label-sheet--free', columns: null, widthMm: 50, heightMm: null },
  { id: 'a4_24', labelKey: 'labels.preset.a4_24', className: 'label-sheet--a4-24', columns: 3, widthMm: 63.5, heightMm: 33.9 },
  { id: 'a4_12', labelKey: 'labels.preset.a4_12', className: 'label-sheet--a4-12', columns: 3, widthMm: 63.5, heightMm: 72 },
  { id: 'thermal_50x30', labelKey: 'labels.preset.thermal_50x30', className: 'label-sheet--thermal-50x30', columns: 1, widthMm: 50, heightMm: 30 },
  { id: 'thermal_40x40', labelKey: 'labels.preset.thermal_40x40', className: 'label-sheet--thermal-40x40', columns: 1, widthMm: 40, heightMm: 40 },
] as const

export function getLabelSheetPreset(id: LabelSheetPresetId): LabelSheetPreset {
  return LABEL_SHEET_PRESETS.find((p) => p.id === id) ?? LABEL_SHEET_PRESETS[0]
}

export interface Label {
  id: string
  title: string
  code: string
}

export const labelPayload = (type: LabelType, id: string) => `bumi://v1/${type}/${id}`

interface Row {
  id: string
  code?: string
  name?: string
  title?: string
  status?: string
}

/** Retired equipment and finished or cancelled work orders get no label. */
export function toLabels(rows: Row[]): Label[] {
  return rows
    .filter((r) => !['retired', 'completed', 'cancelled'].includes(r.status ?? ''))
    .map((r) => ({ id: r.id, title: r.name ?? r.title ?? r.id, code: r.code ?? '' }))
}
