import { describe, expect, it, vi } from 'vitest'
import { api, ApiError } from '../api/client'
import { uploadAttachment } from './uploadAttachment'

vi.mock('../api/client', async (original) => ({
  ...(await original<object>()), getUserId: async () => 'user-1',
}))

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

  const state = (receivedBytes: number, status = 'pending') =>
    ({ id: 'att', receivedBytes, byteSize: CHUNK + 10, status, chunkSize: CHUNK })
  const photo = () => new File([new Uint8Array(CHUNK + 10)], 'dead.jpg', { type: 'image/jpeg' })

  it('retries with the same clientId and resumes from the server offset', async () => {
    vi.restoreAllMocks()
    const init = vi.spyOn(api, 'initAttachment').mockResolvedValueOnce(state(0)).mockResolvedValueOnce(state(CHUNK))
    const chunk = vi.spyOn(api, 'uploadAttachmentChunk')
      .mockResolvedValueOnce(state(CHUNK)).mockRejectedValueOnce(new Error('offline'))
      .mockResolvedValueOnce(state(CHUNK + 10))
    vi.spyOn(api, 'completeAttachment').mockResolvedValue(state(CHUNK + 10, 'complete'))

    await expect(uploadAttachment('farm', 'livestock_event', 'rec', photo())).rejects.toThrow('offline')
    await uploadAttachment('farm', 'livestock_event', 'rec', photo())

    expect(init.mock.calls[1][1].clientId).toBe(init.mock.calls[0][1].clientId)
    expect(init.mock.calls[0][1].clientId).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-8[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)
    expect(chunk.mock.calls.map((c) => c[2])).toEqual([0, CHUNK, CHUNK])
  })

  it('uses another clientId for another record', async () => {
    vi.restoreAllMocks()
    const init = vi.spyOn(api, 'initAttachment').mockResolvedValue(state(CHUNK + 10, 'complete'))
    await uploadAttachment('farm', 'livestock_event', 'rec', photo())
    await uploadAttachment('farm', 'livestock_event', 'other', photo())
    expect(init.mock.calls[1][1].clientId).not.toBe(init.mock.calls[0][1].clientId)
  })

  it('asks for the offset again after a 409 and continues', async () => {
    vi.restoreAllMocks()
    vi.spyOn(api, 'initAttachment').mockResolvedValueOnce(state(0)).mockResolvedValueOnce(state(CHUNK))
    const chunk = vi.spyOn(api, 'uploadAttachmentChunk')
      .mockRejectedValueOnce(new ApiError(409, 'expected offset 262144')).mockResolvedValueOnce(state(CHUNK + 10))
    const complete = vi.spyOn(api, 'completeAttachment').mockResolvedValue(state(CHUNK + 10, 'complete'))
    await uploadAttachment('farm', 'livestock_event', 'rec', photo())
    expect(chunk.mock.calls.map((c) => c[2])).toEqual([0, CHUNK])
    expect(complete).toHaveBeenCalled()
  })
})
