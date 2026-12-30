import { describe, expect, it } from 'vitest'
import { ALERT_PLAYBOOKS, getPlaybook, playbookChecklist } from './alertPlaybooks'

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

  it('keeps hints aligned with steps in both languages and within 200 characters', () => {
    for (const pb of Object.values(ALERT_PLAYBOOKS)) {
      if (!pb.watchOut) continue
      expect(pb.watchOut.en.length).toBe(pb.steps.en.length)
      expect(pb.watchOut.id.length).toBe(pb.steps.id.length)
      expect(pb.watchOut.en.map((h) => h === null)).toEqual(pb.watchOut.id.map((h) => h === null))
      for (const hint of [...pb.watchOut.en, ...pb.watchOut.id]) {
        if (hint !== null) expect(hint.length).toBeLessThanOrEqual(200)
      }
    }
  })

  it('builds work-order checklist items that carry the hint of the matching step', () => {
    const en = playbookChecklist(getPlaybook('FEED_RUNWAY_LOW')!, 'en')
    expect(en[0]).toEqual({
      label: 'Count physical feed stock in warehouse bins against system balances.',
      required: false,
      watchOut: 'Count opened sacks by weight, not as full sacks.',
    })
    expect(en[1].watchOut).toBeNull()
    const id = playbookChecklist(getPlaybook('FEED_RUNWAY_LOW')!, 'id')
    expect(id[0].watchOut).toBe('Timbang karung yang sudah dibuka, jangan dihitung penuh.')
  })
})
