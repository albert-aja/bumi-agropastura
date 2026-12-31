import { api } from '../api/client'
import type { AttachmentInitResult } from '../types/api'

const MAX_BYTES = 10 * 1024 * 1024
const ALLOWED_TYPES = new Set(['image/jpeg', 'image/png'])

export type AttachmentSubjectType =
  | 'work_order'
  | 'field_report'
  | 'fire_stop'
  | 'mill_ticket'
  | 'trip_paper'
  | 'contractor_progress'

export interface UploadTransport {
  init: typeof api.initAttachment
  chunk: typeof api.uploadAttachmentChunk
  complete: typeof api.completeAttachment
}

const defaultTransport: UploadTransport = {
  init: api.initAttachment,
  chunk: api.uploadAttachmentChunk,
  complete: api.completeAttachment,
}

async function sha256Hex(buffer: ArrayBuffer): Promise<string> {
  const digest = await globalThis.crypto.subtle.digest('SHA-256', buffer)
  return Array.from(new Uint8Array(digest))
    .map((b) => b.toString(16).padStart(2, '0'))
    .join('')
}

/**
 * Resumable chunked photo upload matching backend AttachmentService (init -> chunks -> complete).
 * Accepts only JPEG/PNG files up to 10 MB.
 */
export async function uploadAttachment(
  farmId: string,
  subjectType: AttachmentSubjectType,
  subjectId: string,
  file: File,
  clientId: string = globalThis.crypto.randomUUID(),
  transport: UploadTransport = defaultTransport,
): Promise<AttachmentInitResult> {
  if (!ALLOWED_TYPES.has(file.type)) {
    throw new Error('Only JPEG and PNG photos are supported')
  }
  if (file.size <= 0 || file.size > MAX_BYTES) {
    throw new Error('Photo must be between 1 byte and 10 MB')
  }

  const buffer = await file.arrayBuffer()
  const sha256 = await sha256Hex(buffer)
  const state = await transport.init(farmId, {
    clientId,
    subjectType,
    subjectId,
    fileName: file.name || 'photo.jpg',
    contentType: file.type as 'image/jpeg' | 'image/png',
    byteSize: file.size,
    sha256,
  })
  if (state.status === 'complete') return state

  const chunkSize = state.chunkSize || 256 * 1024
  for (let offset = state.receivedBytes; offset < buffer.byteLength; offset += chunkSize) {
    const end = Math.min(offset + chunkSize, buffer.byteLength)
    await transport.chunk(farmId, state.id, offset, buffer.slice(offset, end))
  }
  return transport.complete(farmId, state.id)
}

