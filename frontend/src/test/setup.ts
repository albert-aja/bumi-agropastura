import { loadLocale } from '../i18n'

// the app loads one language before it draws; tests use both
await Promise.all([loadLocale('en'), loadLocale('id')])
