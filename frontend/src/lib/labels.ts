/** QR label content read by the mobile scanner (`scan_target.dart`): `bumi://v1/{type}/{id}`. */
export type LabelType = 'zone' | 'group' | 'pen' | 'equipment' | 'work_order' | 'manure_lot'
/** Manure lot labels are printed from the manure screen, not listed on the labels page. */
export type ListedLabelType = Exclude<LabelType, 'manure_lot'>

export const LABEL_TYPES: ListedLabelType[] = ['zone', 'group', 'pen', 'equipment', 'work_order']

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
