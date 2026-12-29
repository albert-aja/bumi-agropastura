import { useState, type InputHTMLAttributes } from 'react'
import { t, type Locale } from '../../i18n'
import { cn } from './index'

export interface DateInputProps extends Omit<InputHTMLAttributes<HTMLInputElement>, 'type'> {
  locale: Locale
  hint?: string
}

/**
 * Native date input with a localized EN/ID placeholder overlay when empty and unfocused.
 * Keeps native keyboard, picker, min/max, and validation behavior intact.
 */
export function DateInput({
  locale,
  hint,
  value,
  defaultValue,
  className,
  onFocus,
  onBlur,
  placeholder,
  ...props
}: DateInputProps) {
  const [focused, setFocused] = useState(false)
  const hasValue = value !== undefined ? String(value).length > 0 : defaultValue !== undefined && String(defaultValue).length > 0
  const showOverlay = !hasValue && !focused
  const label = hint ?? placeholder ?? t(locale, 'ui.datePlaceholder')

  return (
    <span className={cn('date-input-wrap', showOverlay && 'is-empty')}>
      <input
        type="date"
        value={value}
        defaultValue={defaultValue}
        data-locale={locale}
        placeholder={label}
        className={cn('date-input-native', className)}
        onFocus={(e) => { setFocused(true); onFocus?.(e) }}
        onBlur={(e) => { setFocused(false); onBlur?.(e) }}
        {...props}
      />
      {showOverlay && (
        <span className="date-input-placeholder" aria-hidden="true">
          {label}
        </span>
      )}
    </span>
  )
}
