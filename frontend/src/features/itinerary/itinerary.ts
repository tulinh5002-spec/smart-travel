import type { ItineraryItem, RecomputeBody, TripPlan } from '@/shared/api/types'

/** Hàm thuần cho màn lộ trình (Figma 05f/06b). Mọi con số lấy từ BE; ở đây chỉ cộng/nhóm để hiển thị. */

type Day = TripPlan['days'][number]
type Slot = ItineraryItem['slot']
export type CostKey = keyof Omit<TripPlan['totals'], 'grand'>

/**
 * TripPlan → body recompute / `plan` khi lưu (docs/API.md). Gửi kèm `durationMinutes` và `start` để BE tính lại đúng
 * như engine đã xếp (vd lượt tham quan đã rút ngắn tới giờ đóng cửa), `zone` để giữ tên ngày của lộ trình AI.
 */
export function toRecomputeBody(plan: TripPlan): RecomputeBody {
  return {
    request: plan.request,
    days: plan.days.map((d) => ({
      dayIndex: d.dayIndex,
      zone: d.zone,
      items: d.items.map((it) => ({
        type: it.type,
        slot: it.slot,
        ...(it.place ? { placeId: it.place.id } : {}),
        start: it.start,
        startLocked: it.startLocked,
        durationMinutes: it.durationMinutes,
        ...(it.title != null ? { title: it.title } : {}),
        ...(it.address != null ? { address: it.address } : {}),
        ...(it.userCostVnd != null ? { userCostVnd: it.userCostVnd } : {}),
        ...(it.costPerPerson ? { costPerPerson: true } : {}),
        ...(it.note != null ? { note: it.note } : {}),
      })),
    })),
  }
}

/**
 * Chi phí các hoạt động trong ngày (vé + ăn + hoạt động tự do, đúng phần engine cộng vào totals). Không gồm lưu trú và
 * di chuyển — hai khoản này engine chỉ tính cho cả chuyến — nên Σ ngày = tổng − lưu trú − di chuyển.
 */
export function dayCost(day: Day): number {
  return day.items.reduce((sum, it) => sum + it.estCostVnd, 0)
}

/** Thứ tự theo Figma 05f: Tham quan, Ăn uống, Di chuyển, Lưu trú (+ Khác khi có hoạt động tự do). */
export const COST_ORDER: readonly CostKey[] = ['tickets', 'meals', 'transport', 'lodging', 'other']

/** Các khoản > 0 kèm tỉ lệ trên tổng (cho biểu đồ tròn). Tổng 0 → mảng rỗng. */
export function costSegments(totals: TripPlan['totals']): { key: CostKey; value: number; fraction: number }[] {
  const sum = COST_ORDER.reduce((s, k) => s + totals[k], 0)
  if (sum <= 0) return []
  return COST_ORDER.filter((k) => totals[k] > 0).map((k) => ({ key: k, value: totals[k], fraction: totals[k] / sum }))
}

/** 3 ngày → "3N2Đ"; 1 ngày → "1 ngày". */
export function tripLength(days: number): string {
  return days <= 1 ? '1 ngày' : `${days}N${days - 1}Đ`
}

/** "2026-12-01" → "01/12/2026" */
export function formatDate(iso: string): string {
  const [y, m, d] = iso.split('-')
  return `${d}/${m}/${y}`
}

/** Ngày đi → ngày về của lộ trình. */
export function dateRange(plan: Pick<TripPlan, 'days'>): string {
  const first = plan.days[0]?.date
  const last = plan.days[plan.days.length - 1]?.date
  if (!first || !last) return ''
  return first === last ? formatDate(first) : `${formatDate(first)} → ${formatDate(last)}`
}

/** Ngày đầu + số ngày → "01/12/2026 → 03/12/2026" (thẻ ở /trips chỉ có startDate + days). */
export function dateRangeFrom(startDate: string, days: number): string {
  if (days <= 1) return formatDate(startDate)
  const end = new Date(`${startDate}T00:00:00Z`)
  end.setUTCDate(end.getUTCDate() + days - 1)
  return `${formatDate(startDate)} → ${formatDate(end.toISOString().slice(0, 10))}`
}

export const MAX_TITLE = 100

/** Tên mặc định khi lưu: "Đà Nẵng 3N2Đ – Trung tâm Đà Nẵng & Bà Nà Hills" (quá dài thì dùng ngày đi). */
export function defaultTitle(plan: TripPlan): string {
  const base = `Đà Nẵng ${tripLength(plan.days.length)}`
  const zones = [...new Set(plan.days.filter((d) => d.zone).map((d) => d.title))]
  const withZones = zones.length > 0 ? `${base} – ${zones.join(' & ')}` : ''
  if (withZones && withZones.length <= 60) return withZones
  const first = plan.days[0]?.date
  return first ? `${base} – từ ${formatDate(first)}` : base
}

export const SLOTS: readonly Slot[] = ['MORNING', 'AFTERNOON', 'EVENING']

/** Nhóm mục theo buổi (bỏ buổi rỗng), giữ chỉ số gốc trong ngày. */
export function groupBySlot(items: readonly ItineraryItem[]): { slot: Slot; items: { item: ItineraryItem; index: number }[] }[] {
  return SLOTS.map((slot) => ({
    slot,
    items: items.map((item, index) => ({ item, index })).filter((x) => x.item.slot === slot),
  })).filter((g) => g.items.length > 0)
}

export interface RoutePoint {
  lat: number
  lng: number
  label: string
  /** Số thứ tự trên bản đồ (khách sạn: 0) */
  order: number
}

/**
 * Các điểm theo thứ tự đi của một ngày: khách sạn (nếu có) rồi tới từng địa điểm; bỏ mục không có địa điểm (bữa "ăn
 * tại chỗ", hoạt động tự do) và mục trùng điểm ngay trước (ăn trong điểm tham quan).
 */
export function routePoints(day: Day, hotel: TripPlan['hotel']): RoutePoint[] {
  const points: RoutePoint[] = []
  if (hotel && Number.isFinite(hotel.lat) && Number.isFinite(hotel.lng)) {
    points.push({ lat: hotel.lat, lng: hotel.lng, label: hotel.name, order: 0 })
  }
  let prevId: number | null = hotel?.id ?? null
  let n = 0
  for (const it of day.items) {
    const p = it.place
    if (!p || p.id === prevId || !Number.isFinite(p.lat) || !Number.isFinite(p.lng)) continue
    prevId = p.id
    points.push({ lat: p.lat, lng: p.lng, label: p.name, order: ++n })
  }
  return points
}

/** "14/11, 18:24" theo giờ máy người xem. */
export function formatUpdated(iso: string): string {
  const d = new Date(iso)
  const p = (n: number) => String(n).padStart(2, '0')
  return `${p(d.getDate())}/${p(d.getMonth() + 1)}, ${p(d.getHours())}:${p(d.getMinutes())}`
}

/** Link chia sẻ đầy đủ (trang /share/:token). */
export const shareUrl = (token: string) => `${window.location.origin}/share/${token}`
