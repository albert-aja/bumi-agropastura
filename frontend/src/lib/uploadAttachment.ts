import { api, ApiError, getUserId } from '../api/client'
import { loadStoredLocale, t } from '../i18n'
import type { AttachmentInitResult, AttachmentSubjectType } from '../types/api'

export const MAX_BYTES = 10 * 1024 * 1024
const ALLOWED_TYPES = new Set(['image/jpeg', 'image/png'])

export interface UploadTransport {
  init: typeof api.initAttachment
  chunk: typeof api.uploadAttachmentChunk
  complete: typeof api.completeAttachment
}

const defaultTransport: UploadTransport = {
  init: (...args) => api.initAttachment(...args),
  chunk: (...args) => api.uploadAttachmentChunk(...args),
  complete: (...args) => api.completeAttachment(...args),
}

const text = (key: Parameters<typeof t>[1]) => t(loadStoredLocale() ?? 'en', key)

const hex = async (data: BufferSource) =>
  Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', data)), (b) => b.toString(16).padStart(2, '0')).join('')

/** The same person, record and photo always give the same id, so a retry resumes and takes no extra photo slot. */
async function clientIdFor(subjectType: string, subjectId: string, sha256: string) {
  const h = await hex(new TextEncoder().encode(`${await getUserId()}:${subjectType}:${subjectId}:${sha256}`))
  const variant = ((parseInt(h[16], 16) & 3) | 8).toString(16)
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-8${h.slice(13, 16)}-${variant}${h.slice(17, 20)}-${h.slice(20, 32)}`
}

/**
 * Sends one JPEG or PNG photo of up to 10 MB in the server's chunk size, resuming from the bytes it already has.
 * Leave `clientId` out unless the caller keeps its own id across retries.
 */
export async function uploadAttachment(
  farmId: string,
  subjectType: AttachmentSubjectType,
  subjectId: string,
  file: File,
  clientId?: string,
  transport: UploadTransport = defaultTransport,
): Promise<AttachmentInitResult> {
  if (!ALLOWED_TYPES.has(file.type)) throw new Error(text('photo.typeUnsupported'))
  if (file.size <= 0 || file.size > MAX_BYTES) throw new Error(text('photo.sizeInvalid'))

  const buffer = await file.arrayBuffer()
  const sha256 = await hex(buffer)
  const request = {
    clientId: clientId ?? await clientIdFor(subjectType, subjectId, sha256),
    subjectType,
    subjectId,
    fileName: file.name.slice(-200) || 'photo.jpg',
    contentType: file.type as 'image/jpeg' | 'image/png',
    byteSize: buffer.byteLength,
    sha256,
  }
  let upload = await transport.init(farmId, request)
  let conflicts = 0
  while (upload.status !== 'complete' && upload.receivedBytes < buffer.byteLength) {
    const offset = upload.receivedBytes
    try {
      upload = await transport.chunk(farmId, upload.id, offset, buffer.slice(offset, offset + (upload.chunkSize || 256 * 1024)))
      if (upload.receivedBytes <= offset) throw new Error(text('loss.uploadStalled'))
    } catch (e) {
      // the server has another offset than we do: ask for it and go on from there
      if (!(e instanceof ApiError && e.status === 409) || ++conflicts > 3) throw e
      upload = await transport.init(farmId, request)
    }
  }
  return upload.status === 'complete' ? upload : transport.complete(farmId, upload.id)
}
