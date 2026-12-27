import { describe, expect, it } from 'vitest'
import { ALERT_PLAYBOOKS, getPlaybook } from './alertPlaybooks'

describe('alertPlaybooks', () => {
  it('returns bilingual 3-5 step checklists for known alerts and null for unknown codes', () => {
    const codes = Object.keys(ALERT_PLAYBOOKS)
    expect(codes.length).toBeGreaterThanOrEqual(6)

    for (const code of codes) {
      const pb = getPlaybook(code)
      expect(pb).not.toBeNull()
      expect(pb!.steps.en.length).toBeGreaterThanOrEqual(3)
      expect(pb!.steps.en.length).toBeLessThanOrEqual(5)
      expect(pb!.steps.id.length).toBeGreaterThanOrEqual(3)
      expect(pb!.steps.id.length).toBeLessThanOrEqual(5)
    }

    expect(getPlaybook('UNKNOWN_ALERT_XYZ')).toBeNull()
    expect(getPlaybook(null)).toBeNull()
  })
})
