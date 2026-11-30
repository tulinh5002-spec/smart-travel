import type { ItineraryItem, TripPlan } from '@/shared/api/types'
import { formatPriceFrom, formatVnd, NO_PRICE } from '@/shared/format'

/** Hàm thuần cho phần xem trước lộ trình: câu cảnh báo tiếng Việt và tỉ lệ ngân sách. Mọi con số lấy từ BE. */

type Warning = TripPlan['warnings'][number]

const DROP_REASONS: Record<string, string> = {
  NO_DAY_FOR_ZONE: 'không đủ ngày cho khu vực này',
  CLOSED: 'đóng cửa trong các ngày đi',
  NO_TIME: 'không đủ thời gian trong ngày',
}

const num = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) ? v : null)

/** Tên địa điểm theo id: lấy từ lộ trình, rồi tới `extra` (vd địa điểm bắt buộc trong form — có thể không có trong plan). */
export function placeNames(plan: TripPlan, extra: readonly { id: number; name: string }[] = []): Map<number, string> {
  const names = new Map<number, string>(extra.map((p) => [p.id, p.name]))
  if (plan.hotel) names.set(plan.hotel.id, plan.hotel.name)
  for (const d of plan.days) for (const it of d.items) if (it.place) names.set(it.place.id, it.place.name)
  return names
}

/** `hasHotel`: lộ trình có khách sạn không (NO_HOTEL_IN_BUDGET có 2 dạng: chọn khách sạn rẻ nhất / không có khách sạn nào). */
export function warningText(w: Warning, names: Map<number, string>, hasHotel = true): string {
  const p = w.params ?? {}
  const day = num(p.dayIndex)
  const placeId = num(p.placeId)
  const place = placeId !== null ? `"${names.get(placeId) ?? `Địa điểm #${placeId}`}"` : 'Một địa điểm'
  const onDay = day !== null ? ` (ngày ${day})` : ''
  switch (w.code) {
    case 'OVER_BUDGET': {
      const grand = num(p.grandVnd)
      const budget = num(p.budgetVnd)
      return grand !== null && budget !== null
        ? `Tổng chi phí ${formatVnd(grand)} vượt ngân sách ${formatVnd(budget)}.`
        : 'Tổng chi phí vượt ngân sách.'
    }
    case 'MUST_INCLUDE_DROPPED': {
      const reason = typeof p.reason === 'string' ? DROP_REASONS[p.reason] : undefined
      return `Không xếp được ${place}${reason ? `: ${reason}` : ''}.`
    }
    case 'PLACE_CLOSED':
      return `${place} đóng cửa vào ngày đã xếp${onDay}.`
    case 'OUTSIDE_OPENING_HOURS':
      return `${place} nằm ngoài giờ mở cửa${onDay}.`
    case 'DAY_UNDERFILLED':
      return `Ngày ${day ?? '?'} còn trống nhiều thời gian.`
    case 'DAY_OVERFILLED':
      return `Ngày ${day ?? '?'} kết thúc quá muộn.`
    case 'NO_HOTEL_IN_BUDGET': {
      if (!hasHotel) return 'Không tìm được khách sạn phù hợp; lộ trình chưa gồm lưu trú.'
      const cap = num(p.capVnd)
      return `Không có khách sạn nào vừa mức lưu trú${cap !== null ? ` ${formatVnd(cap)}` : ''}; đã chọn khách sạn rẻ nhất.`
    }
    case 'TIME_OVERLAP':
      return `Ngày ${day ?? '?'}: giờ các hoạt động bị chồng nhau.`
    default:
      return 'Lộ trình có điểm cần kiểm tra lại.'
  }
}

/** Phần trăm tổng chi phí so với ngân sách (cắt ở 100 cho thanh); null khi không có ngân sách. */
export function budgetUsage(plan: TripPlan): { percent: number; over: boolean } | null {
  if (!plan.budgetVnd || plan.budgetVnd <= 0) return null
  const ratio = plan.totals.grand / plan.budgetVnd
  return { percent: Math.min(100, Math.round(ratio * 100)), over: plan.totals.grand > plan.budgetVnd }
}

/**
 * Chữ chi phí của một mục. Engine trả 0 cả khi thiếu dữ liệu giá hoặc địa điểm chỉ có giá dịch vụ (SERVICE, engine
 * không tính), nên 0 không có nghĩa là miễn phí: chỉ ghi "Miễn phí" khi có căn cứ (người dùng nhập 0, giá 0, tag `mien-phi`).
 */
export function itemCostText(item: ItineraryItem): string {
  const cost = item.userCostVnd ?? item.estCostVnd
  if (cost > 0) return formatVnd(cost)
  if (item.userCostVnd === 0) return 'Miễn phí'
  if (item.type === 'HOTEL') return 'Tính trong lưu trú'
  if (!item.place) return NO_PRICE
  if (item.place.priceFrom) return 'Chưa tính giá dịch vụ'
  return formatPriceFrom(item.place.priceFrom, item.place.tags) ?? NO_PRICE
}
