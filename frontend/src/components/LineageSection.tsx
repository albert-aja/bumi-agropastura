import { useEffect, useState } from 'react'
import { api } from '../api/client'
import { t, type Locale } from '../i18n'
import type { CohortLineage, CohortType, LineageNode } from '../types/api'

const names = (nodes: LineageNode[]) =>
  nodes.length === 0 ? '—' : nodes.map((n) => (n.startedOn ? `${n.code} (${n.startedOn})` : n.code)).join(', ')

/** Read-only: where a cohort came from and what came from it. Shows nothing when the lineage cannot be read. */
export function LineageSection({ farmId, type, id, locale }: {
  farmId: string; type: CohortType; id: string; locale: Locale
}) {
  const [lineage, setLineage] = useState<CohortLineage | null>(null)

  useEffect(() => {
    let current = true
    setLineage(null)
    api.cohortLineage(farmId, type, id).then(
      (l) => { if (current) setLineage(l) },
      () => { /* a caller without the module or scope just does not see the section */ },
    )
    return () => { current = false }
  }, [farmId, type, id])

  return lineage && <LineageBody lineage={lineage} locale={locale} />
}

export function LineageBody({ lineage, locale }: { lineage: CohortLineage; locale: Locale }) {
  return (
    <section className="mt-3">
      <h4 className="font-semibold">{t(locale, 'passport.cohortTitle')}</h4>
      <dl className="text-sm">
        <dt>{t(locale, 'passport.cohortParents')}</dt>
        <dd>{names(lineage.parents)}</dd>
        <dt>{t(locale, 'passport.cohortChildren')}</dt>
        <dd>{names(lineage.children)}</dd>
      </dl>
    </section>
  )
}
