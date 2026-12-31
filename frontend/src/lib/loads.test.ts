import { describe, expect, it } from 'vitest'
import { createLatest } from './loads'

describe('createLatest', () => {
  it('marks earlier overlapping requests stale once a newer request starts', () => {
    const latest = createLatest()
    const first = latest.next()
    expect(first()).toBe(true)
    const second = latest.next()
    expect(first()).toBe(false)
    expect(second()).toBe(true)
    expect(latest.current()()).toBe(true)
  })
})
