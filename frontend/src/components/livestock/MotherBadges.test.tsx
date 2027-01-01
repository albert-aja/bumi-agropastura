import { describe, expect, it } from 'vitest'
import { renderToStaticMarkup } from 'react-dom/server'
import type { MotherState } from '../../types/api'
import MotherBadges from './MotherBadges'

const none: MotherState = {
  pregnant: false, lactating: false, dry: false, matedUnchecked: false,
  dueOn: null, dryOffOn: null, weanOn: null, nextBreedingOn: null,
}

describe('MotherBadges', () => {
  it('shows one badge for each state that holds', () => {
    const html = renderToStaticMarkup(<MotherBadges locale="en" state={{ ...none, pregnant: true, lactating: true }} />)
    expect(html).toContain('Pregnant')
    expect(html).toContain('Lactating')
    expect(html).not.toContain('Dry')
    expect(html).not.toContain('Mated, not checked')
  })

  it('draws nothing without a mother state', () => {
    expect(renderToStaticMarkup(<MotherBadges locale="en" state={null} />)).toBe('')
  })
})
