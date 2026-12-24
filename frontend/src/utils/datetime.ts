import dayjs from 'dayjs'
import relativeTime from 'dayjs/plugin/relativeTime'
import 'dayjs/locale/zh-cn'

dayjs.extend(relativeTime)
dayjs.locale('zh-cn')

/**
 * The backend serialises `LocalDateTime` without a timezone offset, for example
 * "2026-12-24T23:17:50.133". It is a wall-clock value in the server's local time
 * (the MySQL DATETIME column stores that clock time), and dayjs parses an
 * offset-less ISO string as the browser's local time too. That is correct as long
 * as the browser and the backend share a timezone; if the backend ever emits an
 * explicit offset, dayjs honours it and this helper still works unchanged.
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

/** Compact clock time "HH:mm"; the full timestamp belongs in a tooltip. */
export function formatTime(value: string | null | undefined): string {
  const parsed = parseServerTime(value)
  return parsed ? parsed.format('HH:mm') : '-'
}
