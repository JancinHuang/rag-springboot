import type { ChatCitation } from '@/types/api'

/** Citations grouped under one source document. */
export interface CitationDocGroup {
  docId: string
  citations: ChatCitation[]
  /** Best (lowest) chunk rank among this document's citations. */
  minRank: number
  /** Highest score among this document's citations. */
  bestScore: number
}

/**
 * Collapses chunk-level citations into one entry per source document, ordered by best rank.
 * One cited PDF -> one source; an answer spanning several PDFs -> one entry per PDF.
 */
export function groupCitationsByDocument(
  citations: ChatCitation[] | null | undefined,
): CitationDocGroup[] {
  const groups = new Map<string, CitationDocGroup>()
  for (const citation of citations ?? []) {
    const existing = groups.get(citation.docId)
    if (existing) {
      existing.citations.push(citation)
      existing.minRank = Math.min(existing.minRank, citation.rank)
      existing.bestScore = Math.max(existing.bestScore, citation.score)
    } else {
      groups.set(citation.docId, {
        docId: citation.docId,
        citations: [citation],
        minRank: citation.rank,
        bestScore: citation.score,
      })
    }
  }
  return [...groups.values()].sort(
    (a, b) => a.minRank - b.minRank || a.docId.localeCompare(b.docId),
  )
}
