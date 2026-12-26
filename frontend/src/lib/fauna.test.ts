import { describe, expect, it } from 'vitest'
import { formatEnumLabel } from './format'

describe('fauna alert labels', () => {
  it('reads as words in both languages', () => {
    for (const code of ['FAUNA_HEAT_MILD', 'FAUNA_HEAT_CRITICAL', 'OVERCROWDING_WARN', 'BATCH_SPLIT_DUE']) {
      for (const locale of ['en', 'id'] as const) {
        expect(formatEnumLabel(code, locale)).not.toContain('alertCode.')
      }
    }
    expect(formatEnumLabel('BATCH_SPLIT_DUE', 'en')).toBe('Batch split due')
  })
})
