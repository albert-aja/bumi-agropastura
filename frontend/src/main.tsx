import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { loadStartLocale, type Locale } from './i18n'
import { startTheme } from './theme/mode'
import './theme/theme.css'

startTheme()

// the language is loaded first, so nothing is drawn with text keys; if neither file loads, still draw
void loadStartLocale().catch((): Locale => 'en').then((locale) => {
  createRoot(document.getElementById('root')!).render(
    <StrictMode>
      <App startLocale={locale} />
    </StrictMode>,
  )
})
