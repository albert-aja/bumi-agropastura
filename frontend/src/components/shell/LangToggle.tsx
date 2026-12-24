import { t, type Locale } from '../../i18n'
import { SegmentedTabs } from '../ui'

export default function LangToggle({ locale, onChange }: { locale: Locale; onChange: (l: Locale) => void }) {
  return (
    <SegmentedTabs label={t(locale, 'nav.langToggle')} value={locale} onChange={onChange}
      tabs={[{ id: 'en', label: 'EN' }, { id: 'id', label: 'ID' }]} />
  )
}
