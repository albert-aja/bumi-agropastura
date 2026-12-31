import { api, ApiError, getUserId } from '../api/client'
import { loadStoredLocale, t } from '../i18n'
import type { LossPhotoSubject } from '../types/api'

const hex = async (data: BufferSource) =>
  Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', data)), (b) => b.toString(16).padStart(2, '0')).join('')

/** The same person, record and photo always give the same id, so a retry resumes and takes no extra photo slot. */
async function clientIdFor(subjectType: string, subjectId: string, sha256: string) {
  const h = await hex(new TextEncoder().encode(`${await getUserId()}:${subjectType}:${subjectId}:${sha256}`))
  const variant = ((parseInt(h[16], 16) & 3) | 8).toString(16)
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-8${h.slice(13, 16)}-${variant}${h.slice(17, 20)}-${h.slice(20, 32)}`
}

/** Sends one photo in the server's chunk size, resuming from the bytes it already has. */
export async function uploadAttachment(farmId: string, subjectType: LossPhotoSubject, subjectId: string, file: File) {
  const buffer = await file.arrayBuffer()
  const bytes = new Uint8Array(buffer)
  const sha256 = await hex(buffer)
  const request = {
    clientId: await clientIdFor(subjectType, subjectId, sha256),
    subjectType,
    subjectId,
    fileName: file.name.slice(-200),
    contentType: file.type,
    byteSize: bytes.byteLength,
    sha256,
  }
  let upload = await api.initAttachment(farmId, request)
  let conflicts = 0
  while (upload.status !== 'complete' && upload.receivedBytes < bytes.byteLength) {
    const offset = upload.receivedBytes
    try {
      upload = await api.uploadAttachmentChunk(farmId, upload.id, offset, bytes.slice(offset, offset + upload.chunkSize))
      if (upload.receivedBytes <= offset) throw new Error(t(loadStoredLocale() ?? 'en', 'loss.uploadStalled'))
    } catch (e) {
      // the server has another offset than we do: ask for it and go on from there
      if (!(e instanceof ApiError && e.status === 409) || ++conflicts > 3) throw e
      upload = await api.initAttachment(farmId, request)
    }
  }
  if (upload.status !== 'complete') await api.completeAttachment(farmId, upload.id)
}
