// @vitest-environment jsdom
import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'

const auth = vi.hoisted(() => ({ requestSmsCode: vi.fn(), signInWithSmsCode: vi.fn() }))
vi.mock('../lib/auth', () => auth)
const { default: SmsSignIn, normalizePhone } = await import('./SmsSignIn')

;(globalThis as { IS_REACT_ACT_ENVIRONMENT?: boolean }).IS_REACT_ACT_ENVIRONMENT = true
let root: Root
let host: HTMLDivElement
beforeEach(async () => {
  vi.useFakeTimers()
  auth.requestSmsCode.mockReset().mockResolvedValue({ error: null })
  auth.signInWithSmsCode.mockReset().mockResolvedValue({ error: null })
  host = document.body.appendChild(document.createElement('div'))
  root = createRoot(host)
  await act(async () => root.render(<SmsSignIn locale="en" />))
})
afterEach(async () => { await act(async () => root.unmount()); host.remove(); vi.useRealTimers() })

const type = (value: string) => act(async () => {
  const input = host.querySelector('input')!
  Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, value)
  input.dispatchEvent(new Event('input', { bubbles: true }))
})
const button = (text: string) => Array.from(host.querySelectorAll('button')).find((b) => b.textContent!.startsWith(text))!
const click = (text: string) => act(async () => button(text).click())

describe('SMS sign-in', () => {
  it('normalizes phone numbers', () => {
    expect(normalizePhone('0812-3456-789')).toBe('+628123456789')
    expect(normalizePhone('+62 812 3456 789')).toBe('+628123456789')
    expect(normalizePhone('hello')).toBeNull()
  })

  it('rejects a bad number without calling the server', async () => {
    await type('12')
    await click('Send code')
    expect(auth.requestSmsCode).not.toHaveBeenCalled()
    expect(host.textContent).toContain('Check the phone number.')
  })

  it('requests a code, verifies it and counts down before a resend', async () => {
    await type('08123456789')
    await click('Send code')
    expect(auth.requestSmsCode).toHaveBeenCalledWith('+628123456789')
    expect(button('Send again').disabled).toBe(true)
    for (let i = 0; i < 60; i++) await act(async () => { vi.advanceTimersByTime(1000) })
    expect(button('Send again').disabled).toBe(false)
    await type('123456')
    await click('Verify and sign in')
    expect(auth.signInWithSmsCode).toHaveBeenCalledWith('+628123456789', '123456')
  })

  it('shows a wrong code and a rate limit, and goes back', async () => {
    await type('08123456789')
    await click('Send code')
    auth.signInWithSmsCode.mockResolvedValue({ error: 'invalidCode' })
    await type('000000')
    await click('Verify and sign in')
    expect(host.textContent).toContain('wrong or has expired')
    auth.signInWithSmsCode.mockResolvedValue({ error: 'tooMany' })
    await click('Verify and sign in')
    expect(host.textContent).toContain('Too many attempts')
    await click('Change number')
    expect(host.querySelector('input[type="tel"]')).not.toBeNull()
  })
})
