import { Component, type ErrorInfo, type ReactNode } from 'react'
import { t, type Locale } from '../../i18n'
import { Button, Card } from './index'

interface Props {
  locale: Locale
  resetKey?: string
  onBackToToday?: () => void
  children: ReactNode
}

interface State {
  hasError: boolean
  message: string
}

const CHUNK_RELOAD_KEY = 'bumi.chunk_reload_attempted'

function isChunkLoadError(error: Error): boolean {
  const msg = `${error.name} ${error.message}`
  return /ChunkLoadError|Loading chunk|Failed to fetch dynamically imported module|Importing a module script failed/i.test(msg)
}

export default class ErrorBoundary extends Component<Props, State> {
  state: State = { hasError: false, message: '' }

  static getDerivedStateFromError(error: Error): State {
    return { hasError: true, message: error.message || '' }
  }

  componentDidUpdate(prevProps: Props) {
    if (this.state.hasError && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ hasError: false, message: '' })
    }
  }

  componentDidCatch(error: Error, _info: ErrorInfo) {
    if (isChunkLoadError(error) && typeof window !== 'undefined') {
      try {
        if (!window.sessionStorage.getItem(CHUNK_RELOAD_KEY)) {
          window.sessionStorage.setItem(CHUNK_RELOAD_KEY, '1')
          window.location.reload()
        }
      } catch {
        // sessionStorage unavailable; keep calm recovery UI visible
      }
    }
  }

  private reloadView = () => {
    this.setState({ hasError: false, message: '' })
  }

  private fullReload = () => {
    if (typeof window !== 'undefined') {
      try { window.sessionStorage.removeItem(CHUNK_RELOAD_KEY) } catch { /* ignore */ }
      window.location.reload()
    }
  }

  render() {
    if (!this.state.hasError) return this.props.children
    return (
      <section className="page" role="alert">
        <Card>
          <h2>{t(this.props.locale, 'errorBoundary.title')}</h2>
          <p className="muted">{t(this.props.locale, 'errorBoundary.body')}</p>
          {this.state.message && (
            <p className="muted text-xs">{this.state.message}</p>
          )}
          <div className="mt-3 flex flex-wrap gap-2">
            <Button onClick={this.reloadView}>{t(this.props.locale, 'errorBoundary.reload')}</Button>
            <Button onClick={this.fullReload}>{t(this.props.locale, 'errorBoundary.hardReload')}</Button>
            {this.props.onBackToToday && (
              <Button onClick={this.props.onBackToToday}>{t(this.props.locale, 'errorBoundary.backToToday')}</Button>
            )}
          </div>
        </Card>
      </section>
    )
  }
}
