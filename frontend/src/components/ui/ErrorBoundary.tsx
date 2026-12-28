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

  componentDidCatch(_error: Error, _info: ErrorInfo) {
    // Error is already surfaced via calm recovery UI.
  }

  private reloadView = () => {
    this.setState({ hasError: false, message: '' })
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
            {this.props.onBackToToday && (
              <Button onClick={this.props.onBackToToday}>{t(this.props.locale, 'errorBoundary.backToToday')}</Button>
            )}
          </div>
        </Card>
      </section>
    )
  }
}
