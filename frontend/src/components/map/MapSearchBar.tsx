import { Search, X } from 'lucide-react'
import { t, type Locale } from '../../i18n'
import type { SpatialSearchResult } from '../../types/api'
import { formatArea } from './mapGeometry'
import { categoryLabel } from './panelUi'

interface MapSearchBarProps {
  locale: Locale
  query: string
  results: SpatialSearchResult[]
  searching: boolean
  hasSearched: boolean
  onQueryChange: (value: string) => void
  onSubmit: () => void
  onSelect: (result: SpatialSearchResult) => void
  onClear: () => void
}

export default function MapSearchBar({
  locale,
  query,
  results,
  searching,
  hasSearched,
  onQueryChange,
  onSubmit,
  onSelect,
  onClear,
}: MapSearchBarProps) {
  return (
    <div className="map-search-wrap">
      <form
        className="map-search-form"
        onSubmit={(e) => {
          e.preventDefault()
          onSubmit()
        }}
      >
        <input
          type="text"
          value={query}
          placeholder={t(locale, 'gis.search.placeholder')}
          aria-label={t(locale, 'gis.search.placeholder')}
          title={t(locale, 'gis.search.coordHint')}
          onChange={(e) => onQueryChange(e.target.value)}
        />
        <button type="submit" className="map-tool" disabled={searching || !query.trim()}>
          <Search size={15} aria-hidden />
          <span>{searching ? t(locale, 'gis.search.searching') : t(locale, 'gis.search.button')}</span>
        </button>
        {(query || hasSearched) && (
          <button type="button" className="map-icon-btn" onClick={onClear} aria-label={t(locale, 'common.clear')}>
            <X size={15} aria-hidden />
          </button>
        )}
      </form>
      {hasSearched && (
        <div className="map-search-results" role="listbox">
          {results.length === 0 ? (
            <div className="map-search-empty">{t(locale, 'gis.search.empty')}</div>
          ) : (
            results.map((r) => (
              <button
                key={`${r.subjectType}:${r.subjectId}`}
                type="button"
                className="map-search-item"
                onClick={() => onSelect(r)}
              >
                <div>
                  <strong>{r.code ?? r.subjectId.slice(0, 8)}</strong>
                  {r.name ? ` — ${r.name}` : ''}
                </div>
                <div className="meta">
                  {t(locale, `gis.subject.${r.subjectType}`)}
                  {r.category ? ` · ${categoryLabel(locale, r.category)}` : ''}
                  {r.areaM2 !== null ? ` · ${formatArea(r.areaM2, locale)}` : ''}
                </div>
              </button>
            ))
          )}
        </div>
      )}
    </div>
  )
}
