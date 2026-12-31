import { describe, expect, it, vi } from 'vitest'
import { api } from '../api/client'
import { uploadAttachment } from './uploadAttachment'

const CHUNK = 256 * 1024

describe('uploadAttachment', () => {
  it('sends 256 KiB chunks in order and then completes', async () => {
    const init = vi.spyOn(api, 'initAttachment').mockResolvedValue(
      { id: 'att', receivedBytes: 0, byteSize: CHUNK * 2 + 10, status: 'pending', chunkSize: CHUNK })
    const sent: [number, number][] = []
    vi.spyOn(api, 'uploadAttachmentChunk').mockImplementation(async (_farm, _id, offset, bytes) => {
      sent.push([offset, bytes.byteLength])
      return { id: 'att', receivedBytes: offset + bytes.byteLength, byteSize: CHUNK * 2 + 10, status: 'pending', chunkSize: CHUNK }
    })
    const complete = vi.spyOn(api, 'completeAttachment').mockResolvedValue(
      { id: 'att', receivedBytes: CHUNK * 2 + 10, byteSize: CHUNK * 2 + 10, status: 'complete', chunkSize: CHUNK })

    const file = new File([new Uint8Array(CHUNK * 2 + 10)], 'dead.jpg', { type: 'image/jpeg' })
    await uploadAttachment('farm', 'livestock_event', 'rec', file)

    expect(sent).toEqual([[0, CHUNK], [CHUNK, CHUNK], [CHUNK * 2, 10]])
    expect(init.mock.calls[0][1]).toMatchObject({
      subjectType: 'livestock_event', subjectId: 'rec', fileName: 'dead.jpg', contentType: 'image/jpeg', byteSize: CHUNK * 2 + 10,
    })
    expect(init.mock.calls[0][1].sha256).toMatch(/^[0-9a-f]{64}$/)
    expect(complete).toHaveBeenCalledWith('farm', 'att')
  })
})
