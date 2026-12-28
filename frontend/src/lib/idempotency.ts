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

const unanswered = new Map<string, Held>()

/**
 * The same entry, whatever a form stamps on it per click (record id, "now" timestamps). Those are left out so a second
 * press after a lost reply is still recognised.
 */
const fingerprint = (body: string) => body && JSON.stringify(JSON.parse(body), (key, value) =>
  key === 'id' || (typeof value === 'string' && /^\d{4}-\d\d-\d\dT[\d:.]+(Z|[+-]\d\d:\d\d)$/.test(value)) ? undefined : value)

/**
 * `sendOnce` for any keyed write: while the result of an entry is unknown, sending the same entry to the same path
 * again uses the first key. A changed entry takes the new key. If the server answers that the first send was recorded,
 * the error is thrown with `IDEMPOTENCY_KEY_REUSED`.
 */
export async function sendHeld<T>(path: string, body: string, key: string, send: (key: string) => Promise<T>): Promise<T> {
  const slot = `${path}\n${fingerprint(body)}`
  let reply: { value: T } | { error: unknown } | undefined
  const { held, result } = await sendOnce(unanswered.get(slot) ?? { key }, async (used) => {
    try { reply = { value: await send(used) } } catch (error) { reply = { error }; throw error }
  })
  // a refusal says nothing about an earlier unanswered send, so what is held stays as it was
  if (result.kind !== 'refused') {
    if (held) unanswered.set(slot, held)
    else unanswered.delete(slot)
  }
  if ('error' in reply!) throw reply.error
  return reply!.value
}
