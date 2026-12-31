import { describe, expect, it, vi } from 'vitest'
import { uploadAttachment, type UploadTransport } from './uploadAttachment'

describe('uploadAttachment', () => {
  it('uploads files larger than 256 KiB in chunks and calls complete', async () => {
    const size = 300 * 1024
    const bytes = new Uint8Array(size).fill(0xab)
    const file = new File([bytes], 'proof.jpg', { type: 'image/jpeg' })
    const offsets: number[] = []
    const sizes: number[] = []

    const transport: UploadTransport = {
      init: vi.fn(async () => ({
        id: 'att-1',
        receivedBytes: 0,
        byteSize: size,
        status: 'pending',
        chunkSize: 256 * 1024,
      })),
      chunk: vi.fn(async (_farmId, _id, offset, chunk) => {
        offsets.push(offset)
        sizes.push(chunk instanceof ArrayBuffer ? chunk.byteLength : chunk.size)
        return {
          id: 'att-1',
          receivedBytes: offset + (chunk instanceof ArrayBuffer ? chunk.byteLength : chunk.size),
          byteSize: size,
          status: 'pending',
          chunkSize: 256 * 1024,
        }
      }),
      complete: vi.fn(async () => ({
        id: 'att-1',
        receivedBytes: size,
        byteSize: size,
        status: 'complete',
        chunkSize: 256 * 1024,
      })),
    }

    const res = await uploadAttachment('farm-1', 'contractor_progress', 'prog-1', file, 'cli-1', transport)
    expect(res.status).toBe('complete')
    expect(offsets).toEqual([0, 256 * 1024])
    expect(sizes).toEqual([256 * 1024, 44 * 1024])
    expect(transport.complete).toHaveBeenCalledWith('farm-1', 'att-1')
  })

  it('resumes from server-reported receivedBytes', async () => {
    const size = 300 * 1024
    const file = new File([new Uint8Array(size)], 'resume.png', { type: 'image/png' })
    const offsets: number[] = []

    const transport: UploadTransport = {
      init: vi.fn(async () => ({
        id: 'att-2',
        receivedBytes: 256 * 1024,
        byteSize: size,
        status: 'pending',
        chunkSize: 256 * 1024,
      })),
      chunk: vi.fn(async (_farmId, _id, offset, chunk) => {
        offsets.push(offset)
        return {
          id: 'att-2',
          receivedBytes: offset + (chunk instanceof ArrayBuffer ? chunk.byteLength : chunk.size),
          byteSize: size,
          status: 'pending',
          chunkSize: 256 * 1024,
        }
      }),
      complete: vi.fn(async () => ({
        id: 'att-2',
        receivedBytes: size,
        byteSize: size,
        status: 'complete',
        chunkSize: 256 * 1024,
      })),
    }

    await uploadAttachment('farm-1', 'contractor_progress', 'prog-1', file, 'cli-2', transport)
    expect(offsets).toEqual([256 * 1024])
  })

  it('rejects unsupported content types and files larger than 10 MB', async () => {
    const transport: UploadTransport = {
      init: vi.fn(),
      chunk: vi.fn(),
      complete: vi.fn(),
    }
    const gif = new File([new Uint8Array(10)], 'bad.gif', { type: 'image/gif' })
    await expect(uploadAttachment('farm-1', 'contractor_progress', 'p1', gif, 'c1', transport)).rejects.toThrow(/JPEG and PNG/)

    const big = new File([new Uint8Array(10 * 1024 * 1024 + 1)], 'big.jpg', { type: 'image/jpeg' })
    await expect(uploadAttachment('farm-1', 'contractor_progress', 'p1', big, 'c2', transport)).rejects.toThrow(/10 MB/)
    expect(transport.init).not.toHaveBeenCalled()
  })
})

