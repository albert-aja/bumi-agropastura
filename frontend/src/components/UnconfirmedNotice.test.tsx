import { describe, expect, it } from 'vitest'
import { renderToString } from 'react-dom/server'
import UnconfirmedNotice, { showsUnconfirmed } from './UnconfirmedNotice'

describe('UnconfirmedNotice', () => {
  it('matches module prefixes and null wildcard', () => {
    expect(showsUnconfirmed(['fauna.thi'], ['fauna.'])).toBe(true)
    expect(showsUnconfirmed(['fauna.thi'], ['water_balance', 'flora.'])).toBe(false)
    expect(showsUnconfirmed([], null)).toBe(false)
    expect(showsUnconfirmed(['hydraulics.line'], null)).toBe(true)
  })

  it('renders nothing before modules are loaded or when farm list is empty', () => {
    expect(renderToString(<UnconfirmedNotice farmIds={[]} prefixes={null} locale="en" />)).toBe('')
    expect(renderToString(<UnconfirmedNotice farmIds={['f1']} prefixes={['fauna.']} locale="id" />)).toBe('')
  })
})
