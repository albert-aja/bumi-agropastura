import { api } from '../api/client'
import type { LossPhotoSubject } from '../types/api'

/** Sends one photo in the server's chunk size, resuming from the bytes it already has. */
export async function uploadAttachment(farmId: string, subjectType: LossPhotoSubject, subjectId: string, file: File) {
  const buffer = await file.arrayBuffer()
  const digest = await crypto.subtle.digest('SHA-256', buffer)
  const bytes = new Uint8Array(buffer)
  let upload = await api.initAttachment(farmId, {
    clientId: crypto.randomUUID(),
    subjectType,
    subjectId,
    fileName: file.name.slice(-200),
    contentType: file.type,
    byteSize: bytes.byteLength,
    sha256: Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, '0')).join(''),
  })
  while (upload.status !== 'complete' && upload.receivedBytes < bytes.byteLength) {
    const offset = upload.receivedBytes
    upload = await api.uploadAttachmentChunk(farmId, upload.id, offset, bytes.slice(offset, offset + upload.chunkSize))
    if (upload.receivedBytes <= offset) throw new Error('upload did not advance')
  }
  if (upload.status !== 'complete') await api.completeAttachment(farmId, upload.id)
}
