/** Idempotency keys for writes whose reply can get lost. */

/** crypto.randomUUID is missing on plain HTTP pages other than localhost. */
export const newKey = (): string =>
  typeof crypto !== 'undefined' && 'randomUUID' in crypto
    ? crypto.randomUUID()
    : `k-${Date.now().toString(36)}-${Math.random().toString(36).slice(2)}${Math.random().toString(36).slice(2)}`

/** A send whose result is unknown. Its key must be used again until the server says what happened. */
export interface Held { key: string }

/** `recorded`: the server refused this entry because the earlier, unanswered one was recorded. */
export type SendResult = { kind: 'saved' | 'recorded' } | { kind: 'refused' | 'unknown'; error: unknown }

/** A 4xx reply means nothing was written. No reply, a timeout or a server error leaves it open. */
const isRefusal = (status?: number) => status !== undefined && status >= 400 && status < 500 && status !== 408

/**
 * Sends one entry. A held key is used even when the entry was edited: the server then posts the edit if the first
 * send never got through, or answers that the first one was recorded.
 */
export async function sendOnce(held: Held | null, post: (key: string) => Promise<unknown>): Promise<{ held: Held | null; result: SendResult }> {
  const sent = held ?? { key: newKey() }
  try {
    await post(sent.key)
    return { held: null, result: { kind: 'saved' } }
  } catch (error) {
    const { status, code } = (error ?? {}) as { status?: number; code?: string }
    if (code === 'IDEMPOTENCY_KEY_REUSED') return { held: null, result: { kind: 'recorded' } }
    // a refusal, e.g. an expired session, says nothing about an earlier unanswered send, so that key stays
    if (isRefusal(status)) return { held, result: { kind: 'refused', error } }
    return { held: sent, result: { kind: 'unknown', error } }
  }
}
