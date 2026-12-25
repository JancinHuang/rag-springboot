import { reactive } from 'vue'

import * as documentApi from '@/api/document'
import type { ChatCitation, DocumentResponse } from '@/types/api'

/**
 * Shared document metadata cache (filename + mime type by docId) so every message's
 * CitationList reuses one document-list request per knowledge base.
 */
const docNames = reactive<Record<string, string>>({})
const docMimes = reactive<Record<string, string>>({})

const docListLoads = new Map<string, Promise<DocumentResponse[]>>()

export function fallbackDocName(docId: string): string {
  return `文档 ${docId.slice(0, 8)}`
}

/** Reactive display name for a document; falls back to 「文档 {docId 前8位}」. */
export function documentName(docId: string): string {
  return docNames[docId] ?? fallbackDocName(docId)
}

/** MIME type of a document once resolved (empty string while unknown / deleted). */
export function documentMime(docId: string): string {
  return docMimes[docId] ?? ''
}

function rememberDoc(doc: DocumentResponse): void {
  docNames[doc.id] = doc.filename
  docMimes[doc.id] = doc.mimeType
}

export function loadDocumentList(kbId: string): Promise<DocumentResponse[]> {
  let promise = docListLoads.get(kbId)
  if (!promise) {
    promise = documentApi
      .list(kbId, 1, 100)
      .then((page) => {
        for (const doc of page.items) {
          rememberDoc(doc)
        }
        return page.items
      })
      .catch((error) => {
        docListLoads.delete(kbId)
        throw error
      })
    docListLoads.set(kbId, promise)
  }
  return promise
}

/** Resolves filename + mime type from the KB document list, falling back to GET /documents/{docId}. */
export async function ensureDocumentInfo(docId: string, kbId?: string): Promise<void> {
  if (docNames[docId] && docMimes[docId]) {
    return
  }
  if (kbId) {
    try {
      await loadDocumentList(kbId)
    } catch {
      // Fall back to the single-document endpoint below.
    }
    if (docNames[docId] && docMimes[docId]) {
      return
    }
  }
  try {
    rememberDoc(await documentApi.get(docId))
  } catch {
    // Deleted or unknown document: documentName() keeps the 文档 xxxxxxxx fallback.
  }
}

/** Preloads filename + mime type for every document referenced by a message's citations. */
export function ensureCitationMeta(kbId: string | undefined, citations: ChatCitation[]): void {
  for (const docId of new Set(citations.map((citation) => citation.docId))) {
    void ensureDocumentInfo(docId, kbId)
  }
}
