import dayjs from 'dayjs'
import relativeTime from 'dayjs/plugin/relativeTime'
import 'dayjs/locale/zh-cn'

dayjs.extend(relativeTime)
dayjs.locale('zh-cn')

/**
 * The backend serialises `LocalDateTime` without a timezone offset, for example
 * "2026-12-25T01:47:52.782". Parsing that string directly makes the browser treat
 * it as *local* time, but the value is actually the server's wall-clock time
 * (MySQL stores it as DATETIME, and Jackson drops the zone). `new Date(raw)` and
 * dayjs(raw) therefore disagree by the UTC offset on a UTC+8 machine.
 *
 * dayjs parses an offset-less string as local time, which is what we want for the
 * common case where the dev server and the browser share a timezone. This helper
 * exists so the assumption is stated in one place instead of being implicit in
 * every view; if the backend ever emits an explicit offset, dayjs handles it
 * unchanged.
 */
export function parseServerTime(value: string | null | undefined): dayjs.Dayjs | null {
  if (!value) {
    return null
  }
  const parsed = dayjs(value)
  return parsed.isValid() ? parsed : null
}

/** Human-readable relative time ("3 分钟前"); falls back to an absolute date. */
export function fromNow(value: string | null | undefined): string {
  const parsed = parseServerTime(value)
  if (!parsed) {
    return '-'
  }
  return parsed.fromNow()
}

/** Absolute timestamp for tooltips, so users can see the exact value. */
export function formatDateTime(value: string | null | undefined): string {
  const parsed = parseServerTime(value)
  return parsed ? parsed.format('YYYY-MM-DD HH:mm:ss') : '-'
}
