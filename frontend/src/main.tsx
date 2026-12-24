import { StrictMode } from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import { applyColors } from './theme/colors'
import './theme/theme.css'

applyColors(document.documentElement)

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <App />
  </StrictMode>,
)
