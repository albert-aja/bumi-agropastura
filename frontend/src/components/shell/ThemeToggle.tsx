import { useState } from 'react'
import { t, type Locale } from '../../i18n'
import { loadThemeMode, saveThemeMode, THEME_MODES, type ThemeMode } from '../../theme/mode'

export default function ThemeToggle({ locale }: { locale: Locale }) {
  const [mode, setMode] = useState(loadThemeMode)
  return (
    <select className="theme-select" aria-label={t(locale, 'theme.label')} title={t(locale, 'theme.label')} value={mode}
      onChange={(e) => { const next = e.target.value as ThemeMode; setMode(next); saveThemeMode(next) }}>
      {THEME_MODES.map((m) => <option key={m} value={m}>{t(locale, `theme.${m}`)}</option>)}
    </select>
  )
}
