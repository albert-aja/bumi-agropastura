import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { startTheme } from './theme/mode'
import './theme/theme.css'

startTheme()

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
