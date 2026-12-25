import request from './request'

/** Message feedback rating accepted by POST /api/v1/messages/{messageId}/feedback. */
export type FeedbackRating = 'UP' | 'DOWN'

/**
 * Saves (or overwrites) the UP/DOWN feedback of a message.
 * The axios response interceptor unwraps the { code, message, data } envelope.
 */
export async function feedback(messageId: string, rating: FeedbackRating): Promise<void> {
  await request.post(`/api/v1/messages/${encodeURIComponent(messageId)}/feedback`, { rating })
}
