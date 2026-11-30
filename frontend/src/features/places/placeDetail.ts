import type { OpeningHours, PriceItem } from '@/shared/api/types'
import { formatVnd } from '@/shared/format'

export const DAY_NAMES = ['Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy', 'Chủ nhật'] as const

/** "40.000đ", "30.000đ – 50.000đ", "Miễn phí" */
export function priceRange(p: Pick<PriceItem, 'minVnd' | 'maxVnd'>): string {
  if (p.maxVnd === 0) return 'Miễn phí'
  return p.minVnd === p.maxVnd ? formatVnd(p.minVnd) : `${formatVnd(p.minVnd)} – ${formatVnd(p.maxVnd)}`
}

/** "2026-11-11" → "khảo sát tháng 11/2026" (PRD US2.3) */
export function surveyedLabel(date: string): string {
  const [y, m] = date.split('-')
  return `khảo sát tháng ${m}/${y}`
}

/** Thứ trong tuần theo giờ Việt Nam: 1 = thứ Hai … 7 = Chủ nhật (khớp `dow` của API). */
export function todayDow(now: Date = new Date()): number {
  const wd = new Intl.DateTimeFormat('en-US', { timeZone: 'Asia/Ho_Chi_Minh', weekday: 'short' }).format(now)
  return ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'].indexOf(wd) + 1
}

/** Khung giờ của một ngày; `close = 23:59` nghĩa là mở tới hết ngày (docs/PARAMS.md). */
export function hoursLabel(h: OpeningHours | undefined): string | null {
  if (!h) return null
  if (h.open === '00:00' && h.close === '23:59') return 'Mở cả ngày'
  return `${h.open} – ${h.close === '23:59' ? '24:00' : h.close}`
}

export interface HoursRow {
  dow: number
  day: string
  /** null = đóng cửa */
  hours: string | null
  today: boolean
}

/** 7 dòng thứ Hai → Chủ nhật; ngày không có trong dữ liệu = đóng cửa. */
export function hoursRows(hours: OpeningHours[], today: number): HoursRow[] {
  return DAY_NAMES.map((day, i) => {
    const dow = i + 1
    return { dow, day, hours: hoursLabel(hours.find((h) => h.dow === dow)), today: dow === today }
  })
}

/** "07:00 – 17:30 hằng ngày" nếu 7 ngày giống nhau, ngược lại giờ của hôm nay. */
export function hoursSummary(hours: OpeningHours[], today: number): string | null {
  if (hours.length === 0) return null
  const labels = hoursRows(hours, today).map((r) => r.hours)
  if (labels.every((l) => l != null && l === labels[0])) return `${labels[0]} hằng ngày`
  const t = labels[today - 1]
  return t ? `Hôm nay ${t}` : 'Hôm nay đóng cửa'
}

/** Bản đồ nhúng OpenStreetMap (không cần thư viện), khung ~1,5 km quanh điểm, có marker. */
export function osmEmbedUrl(lat: number, lng: number): string {
  const d = 0.012
  const bbox = [lng - d, lat - d * 0.6, lng + d, lat + d * 0.6].map((n) => n.toFixed(5)).join(',')
  return `https://www.openstreetmap.org/export/embed.html?bbox=${bbox}&layer=mapnik&marker=${lat}%2C${lng}`
}

export function osmLink(lat: number, lng: number): string {
  return `https://www.openstreetmap.org/?mlat=${lat}&mlon=${lng}#map=16/${lat}/${lng}`
}

export function directionsLink(lat: number, lng: number): string {
  return `https://www.google.com/maps/dir/?api=1&destination=${lat},${lng}`
}
