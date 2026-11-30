import { vi } from '@/shared/i18n/vi'

const t = vi.reviews
const dateFormat = new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'Asia/Ho_Chi_Minh' })

/** "Vừa xong", "5 phút trước", "3 giờ trước", "2 ngày trước"; từ 30 ngày thì ghi ngày (dd/mm/yyyy, giờ VN). */
export function relativeTime(iso: string, now: number = Date.now()): string {
  const then = Date.parse(iso)
  if (Number.isNaN(then)) return ''
  const minutes = Math.floor(Math.max(0, now - then) / 60_000)
  if (minutes < 1) return t.justNow
  if (minutes < 60) return t.minutesAgo(minutes)
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return t.hoursAgo(hours)
  const days = Math.floor(hours / 24)
  if (days < 30) return t.daysAgo(days)
  return dateFormat.format(then)
}

/** Giới hạn nội dung (PRD US3.1), đếm như BE (`String.length()` sau khi bỏ khoảng trắng đầu/cuối). */
export const MIN_CONTENT = 10
export const MAX_CONTENT = 1000

/** Đã sửa sau khi tạo (lệch > 1 giây, tránh sai số làm tròn). */
export const isEdited = (createdAt: string, updatedAt: string): boolean =>
  Date.parse(updatedAt) - Date.parse(createdAt) > 1000
