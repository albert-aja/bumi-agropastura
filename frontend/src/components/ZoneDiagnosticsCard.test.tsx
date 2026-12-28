import { describe, expect, it } from 'vitest'
import { summarizeOutputs } from './ZoneDiagnosticsCard'
import type { DiagnosticRun } from '../types/api'

function makeRun(overrides: Partial<DiagnosticRun> = {}): DiagnosticRun {
  return {
    runId: 'run-1',
    moduleKey: 'flora.salinity',
    subjectType: 'zone',
    subjectId: 'z-1',
    subjectLabel: null,
    calcDate: '2026-12-28',
    acceptanceStatus: 'accepted',
    hasPlaceholders: false,
    outputsJson: '{}',
    flagsJson: '{}',
    completenessJson: '{}',
    ...overrides,
  }
}

describe('ZoneDiagnosticsCard helpers', () => {
  it('formats numeric and string outputs without coercing missing values to 0', () => {
    const run = makeRun({
      outputsJson: JSON.stringify({
        soilEcDsM: 2.345,
        leachingRequired: true,
        missingMetric: null,
      }),
    })
    const summary = summarizeOutputs(run)
    expect(summary).toContain('soilEcDsM: 2.35')
    expect(summary).toContain('leachingRequired: true')
    expect(summary).not.toContain('missingMetric')
  })

  it('returns em-dash when outputs are empty or invalid JSON, never 0', () => {
    expect(summarizeOutputs(makeRun({ outputsJson: '{}' }))).toBe('—')
    expect(summarizeOutputs(makeRun({ outputsJson: JSON.stringify({ soilEcDsM: null }) }))).toBe('—')
    expect(summarizeOutputs(makeRun({ outputsJson: 'not-json' }))).toBe('—')
  })
})
