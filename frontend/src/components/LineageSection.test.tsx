import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import { LineageBody } from './LineageSection'
import type { CohortLineage } from '../types/api'

const lineage: CohortLineage = {
  type: 'animal_group', id: 'c', code: 'H-B', profileVersionId: null, children: [],
  parents: [{ type: 'animal_group', id: 'p', code: 'H-A', profileVersionId: null, startedOn: null,
    traceLotCodes: null, note: null }],
}

describe('LineageBody', () => {
  it('names the parents and marks a missing side with a dash (EN)', () => {
    const html = renderToStaticMarkup(<LineageBody lineage={lineage} locale="en" />)
    expect(html).toContain('Came from')
    expect(html).toContain('H-A')
    expect(html).toContain('—')
  })

  it('uses Indonesian labels (ID)', () => {
    const html = renderToStaticMarkup(<LineageBody lineage={lineage} locale="id" />)
    expect(html).toContain('Berasal dari')
    expect(html).toContain('Menurunkan')
  })
})
