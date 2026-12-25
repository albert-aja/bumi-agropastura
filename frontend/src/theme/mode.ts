import { applyColors, type Scheme } from './colors'

export type ThemeMode = 'system' | Scheme
export const THEME_MODES: ThemeMode[] = ['system', 'light', 'dark']

const KEY = 'bumi.theme'
const DARK_QUERY = '(prefers-color-scheme: dark)'

export function loadThemeMode(): ThemeMode {
  try {
    const value = localStorage.getItem(KEY)
    return value === 'light' || value === 'dark' ? value : 'system'
  } catch {
    return 'system'
  }
}

export function resolveScheme(mode: ThemeMode, systemDark: boolean): Scheme {
  if (mode !== 'system') return mode
  return systemDark ? 'dark' : 'light'
}

const systemQuery = () => (typeof matchMedia === 'function' ? matchMedia(DARK_QUERY) : null)

function paint(): void {
  applyColors(document.documentElement, resolveScheme(loadThemeMode(), systemQuery()?.matches ?? false))
}

export function saveThemeMode(mode: ThemeMode): void {
  try {
    localStorage.setItem(KEY, mode)
  } catch {
    // private window: the choice lasts until reload
  }
  applyColors(document.documentElement, resolveScheme(mode, systemQuery()?.matches ?? false))
}

/** Paints the saved theme, follows the system setting, and keeps printouts light. */
export function startTheme(): void {
  paint()
  systemQuery()?.addEventListener('change', paint)
  window.addEventListener('beforeprint', () => applyColors(document.documentElement, 'light'))
  window.addEventListener('afterprint', paint)
}
