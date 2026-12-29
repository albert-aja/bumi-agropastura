import { useState } from 'react'
import { CARE_ENCYCLOPEDIA, filterCareEntries, type CareDomain } from '../data/careEncyclopedia'
import { t, type Locale } from '../i18n'
import { Badge, Card, EmptyState, Notice, SectionHeader, SegmentedTabs } from './ui'

const FILTER_TABS: (CareDomain | 'all')[] = ['all', 'crop', 'livestock', 'aquaculture', 'bioconversion']

export default function CareEncyclopediaPanel({ locale }: { locale: Locale }) {
  const [domain, setDomain] = useState<CareDomain | 'all'>('all')
  const [query, setQuery] = useState('')
  const entries = filterCareEntries(CARE_ENCYCLOPEDIA, query, domain)

  return (
    <div className="mt-6 space-y-4">
      <SectionHeader title={t(locale, 'help.encyclopedia.heading')} description={t(locale, 'help.encyclopedia.subtitle')} />
      <Notice tone="warn">{t(locale, 'help.encyclopedia.disclaimer')}</Notice>
      <div className="flex flex-wrap items-center gap-3">
        <SegmentedTabs<CareDomain | 'all'>
          label={t(locale, 'help.encyclopedia.heading')}
          value={domain}
          onChange={setDomain}
          tabs={FILTER_TABS.map((id) => ({ id, label: t(locale, `help.encyclopedia.filter.${id}`) }))}
        />
        <input
          type="search"
          aria-label={t(locale, 'help.encyclopedia.search')}
          placeholder={t(locale, 'help.encyclopedia.search')}
          value={query}
          onChange={(e) => setQuery(e.target.value)}
        />
      </div>
      {entries.length === 0 ? (
        <EmptyState>{t(locale, 'help.encyclopedia.empty')}</EmptyState>
      ) : (
        <div className="guide-grid">
          {entries.map((e) => (
            <Card key={e.code}>
              <div className="space-y-2 text-sm">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="font-semibold">{e.title[locale]}</h3>
                  <Badge tone="flag">{t(locale, `help.encyclopedia.filter.${e.domain}`)}</Badge>
                </div>
                <p className="muted font-mono text-xs">{e.code}</p>
                {e.halalNote && <Badge tone="warn">{e.halalNote[locale]}</Badge>}
                <p><strong>{t(locale, 'help.encyclopedia.traits')}:</strong> {e.traits[locale]}</p>
                <p><strong>{t(locale, 'help.encyclopedia.feedingWater')}:</strong> {e.feedingWater[locale]}</p>
                <p><strong>{t(locale, 'help.encyclopedia.housingField')}:</strong> {e.housingField[locale]}</p>
                <p><strong>{t(locale, 'help.encyclopedia.biosecurity')}:</strong> {e.biosecurity[locale]}</p>
                <p><strong>{t(locale, 'help.encyclopedia.warningSigns')}:</strong> {e.warningSigns[locale]}</p>
              </div>
            </Card>
          ))}
        </div>
      )}
    </div>
  )
}
