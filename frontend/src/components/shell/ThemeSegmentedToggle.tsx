import { useEffect, useState } from 'react'
import { Moon, Sun } from 'lucide-react'
import { t, type Locale } from '../../i18n'
import { type Scheme } from '../../theme/colors'
import { loadThemeMode, resolveScheme, saveThemeMode } from '../../theme/mode'
import { SegmentedTabs } from '../ui'

const DARK_QUERY = '(prefers-color-scheme: dark)'

function getActiveScheme(): Scheme {
  const systemDark = typeof matchMedia === 'function' ? matchMedia(DARK_QUERY).matches : false
  return resolveScheme(loadThemeMode(), systemDark)
}

export default function ThemeSegmentedToggle({ locale }: { locale: Locale }) {
  const [scheme, setScheme] = useState<Scheme>(getActiveScheme)

  useEffect(() => {
    if (typeof matchMedia !== 'function') return
    const mq = matchMedia(DARK_QUERY)
    const onChange = () => setScheme(resolveScheme(loadThemeMode(), mq.matches))
    mq.addEventListener('change', onChange)
    return () => mq.removeEventListener('change', onChange)
  }, [])

  const handleChange = (next: Scheme) => {
    saveThemeMode(next)
    setScheme(next)
  }

  return (
    <SegmentedTabs<Scheme>
      label={t(locale, 'theme.label')}
      value={scheme}
      onChange={handleChange}
      tabs={[
        {
          id: 'light',
          label: (
            <span className="inline-flex items-center gap-1.5">
              <Sun size={13} aria-hidden />
              <span>{t(locale, 'theme.light')}</span>
            </span>
          ),
        },
        {
          id: 'dark',
          label: (
            <span className="inline-flex items-center gap-1.5">
              <Moon size={13} aria-hidden />
              <span>{t(locale, 'theme.dark')}</span>
            </span>
          ),
        },
      ]}
    />
  )
}
