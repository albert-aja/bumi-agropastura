// The only place a hex colour is written. CSS reads `ui` as variables (see applyColors); map code reads `palette`.

/** Interface colours. Each key becomes the CSS variable --c-<key>. */
export const ui = {
  page: '#f7f7f2', card: '#ffffff', subtle: '#f3f4ee', line: '#e5e7eb', lineStrong: '#828a96',
  ink: '#111827', secondary: '#4b5563', muted: '#5b626e',
  printInk: '#111827', printBg: '#ffffff',
  brand: '#1b3b2b', brandDark: '#142d20', sage: '#4e6e58', brandSoft: '#edf3ef',
  side: '#1b3b2b', onSide: '#dbe7de',
  onBrand: '#ffffff', onSide2: '#ffffff', logoPlate: '#ffffff',
  water: '#0369a1', waterSoft: '#e0f2fe',
  ok: '#15803d', okSoft: '#dcfce7', okDot: '#16a34a',
  warn: '#b45309', warnSoft: '#fef3c7', warnDot: '#d97706',
  bad: '#b91c1c', badSoft: '#fee2e2', badDot: '#dc2626',
  info: '#0369a1', infoSoft: '#e0f2fe',
} as const

/** Night-round colours: same keys as `ui`. */
export const uiDark: Record<keyof typeof ui, string> = {
  page: '#0e1411', card: '#161e19', subtle: '#1e2822', line: '#2b3730', lineStrong: '#6a7d72',
  ink: '#e8efe9', secondary: '#bcc8c0', muted: '#9aa8a0',
  printInk: '#111827', printBg: '#ffffff',
  brand: '#8ecfa5', brandDark: '#a9ddba', sage: '#73a085', brandSoft: '#21372a',
  side: '#0a100d', onSide: '#c4d3c9',
  onBrand: '#08120c', onSide2: '#ffffff', logoPlate: '#161e19',
  water: '#38bdf8', waterSoft: '#0c3247',
  ok: '#6ee79a', okSoft: '#123524', okDot: '#22c55e',
  warn: '#fbbf59', warnSoft: '#3b2a0c', warnDot: '#f59e0b',
  bad: '#fca5a5', badSoft: '#43191b', badDot: '#dc2626',
  info: '#7dd3fc', infoSoft: '#0c3247',
}

export type Scheme = 'light' | 'dark'

/** Cartographic colours for map layers, choropleths and legends. */
export const palette = {
  green900: '#1b5e20',
  olive900: '#33691e',
  green400: '#66bb6a',
  green800: '#2e7d32',
  sky700: '#0277bd',
  slateBlue: '#5b6b8a',
  slateBlueDark: '#394966',
  mapBackground: '#eef3ea',
  noData: '#90a4ae',
  slate200: '#e2e8f0',
  sky200: '#bae6fd',
  sky400: '#38bdf8',
  sky650: '#0284c7',
  sky900: '#075985',
  orange800: '#ed6c02',
  red800: '#c62828',
  sky600: '#0288d1',
  cyan500: '#00bcd4',
  amber600: '#d97706',
  violet600: '#7c3aed',
  lime400: '#d4e157',
  orange400: '#ffa726',
  brown400: '#8d6e63',
  lightGreen600: '#7cb342',
  yellow700: '#fbc02d',
  orange700: '#f57c00',
  blue550: '#1e88e5',
  cyan400: '#26c6da',
  amber400: '#ffca28',
  deepOrange400: '#ff7043',
  purple400: '#ab47bc',
  indigo400: '#5c6bc0',
  amber100: '#fef3c7',
  blue300: '#93c5fd',
  blue500: '#3b82f6',
  blue900: '#1e3a8a',
  blue800: '#1565c0',
  brown100: '#d7ccc8',
  yellow300: '#fff176',
  lightGreen400: '#9ccc65',
  green600: '#43a047',
  orange200: '#ffcc80',
  yellow200: '#fff59d',
  sky300: '#81d4fa',
  lime300: '#dce775',
  white: '#ffffff',
  slate800: '#1f2937',
  slate700: '#374151',
  slate900: '#111827',
  amber500: '#f59e0b',
  blue600: '#2563eb',
  blue700: '#1d4ed8',
  fireFarm: '#1f6f43',
  fireHotspot: '#d9480f',
  fireStop: '#1c7ed6',
  fireSmoke: '#c92a2a',
  firePointUnvisited: '#d97706',
  firePointVisited: '#15803d',
} as const

export function applyColors(root: HTMLElement, scheme: Scheme = 'light'): void {
  for (const [key, value] of Object.entries(scheme === 'dark' ? uiDark : ui)) root.style.setProperty(`--c-${key}`, value)
  root.style.colorScheme = scheme
  // for what a colour variable cannot switch, such as which logo file shows
  root.dataset.theme = scheme
}
