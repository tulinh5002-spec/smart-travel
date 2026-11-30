import { toRecomputeBody } from '@/features/itinerary/itinerary'
import type { ItineraryItem, PlaceCard, RecomputeBody, TripPlan } from '@/shared/api/types'

/**
 * Thao tác sửa lộ trình (PRD US4.4). Mỗi hàm nhận TripPlan đang hiển thị và trả body `/recompute` đã đổi; giờ, tiền,
 * cảnh báo luôn do BE tính lại. Hàm thuần, không đổi đầu vào.
 */

type Slot = ItineraryItem['slot']
type BodyItem = RecomputeBody['days'][number]['items'][number]

const SLOT_ORDER: Record<Slot, number> = { MORNING: 0, AFTERNOON: 1, EVENING: 2 }

/** Mục khách sạn do engine tự thêm (không sửa / kéo được). */
export const isEditable = (item: Pick<ItineraryItem, 'type'>) => item.type !== 'HOTEL'

/**
 * Mục đã chuyển chỗ: bỏ giờ và thời lượng cũ của điểm tham quan / bữa ăn để BE xếp lại theo vị trí mới (thời lượng cũ
 * có thể đã bị rút tới giờ đóng cửa ở chỗ cũ). Giữ giờ người dùng tự khoá và thời lượng hoạt động tự do.
 */
function moved(item: BodyItem, slot: Slot): BodyItem {
  const { start, durationMinutes, ...rest } = item
  return {
    ...rest,
    slot,
    ...(item.startLocked ? { start } : {}),
    ...(item.type === 'FREE' ? { durationMinutes } : {}),
  }
}

/** Vị trí chèn vào cuối buổi `slot` (sau mục cuối cùng có buổi ≤ slot). */
function endOfSlot(items: readonly BodyItem[], slot: Slot): number {
  let at = 0
  items.forEach((it, i) => {
    if (SLOT_ORDER[it.slot] <= SLOT_ORDER[slot]) at = i + 1
  })
  return at
}

function withDay(plan: TripPlan, day: number, f: (items: BodyItem[]) => BodyItem[]): RecomputeBody {
  const body = toRecomputeBody(plan)
  return {
    ...body,
    days: body.days.map((d, i) => (i === day ? { ...d, items: f([...d.items]) } : d)),
  }
}

/**
 * ↑ / ↓: đổi chỗ với mục liền kề trong cùng buổi; ở đầu/cuối buổi thì chuyển sang buổi trước/sau (đứng cuối/đầu buổi
 * đó). Không đi qua mục khách sạn. Trả null khi không di chuyển được.
 */
export function moveItem(plan: TripPlan, day: number, index: number, dir: -1 | 1): RecomputeBody | null {
  const items = plan.days[day]?.items
  const item = items?.[index]
  if (!items || !item || !isEditable(item)) return null
  const neighbour = items[index + dir]
  if (neighbour && neighbour.slot === item.slot) {
    if (!isEditable(neighbour)) return null
    return withDay(plan, day, (list) => {
      const a = moved(list[index], item.slot)
      list[index] = moved(list[index + dir], item.slot)
      list[index + dir] = a
      return list
    })
  }
  const nextSlot = (['MORNING', 'AFTERNOON', 'EVENING'] as const)[SLOT_ORDER[item.slot] + dir]
  if (!nextSlot) return null
  // Mục đứng ở biên buổi: giữ vị trí trong mảng, chỉ đổi buổi (thành mục cuối của buổi trước / đầu của buổi sau)
  return withDay(plan, day, (list) => {
    list[index] = moved(list[index], nextSlot)
    return list
  })
}

/** ✕ */
export function removeItem(plan: TripPlan, day: number, index: number): RecomputeBody | null {
  const item = plan.days[day]?.items[index]
  if (!item || !isEditable(item)) return null
  return withDay(plan, day, (list) => list.filter((_, i) => i !== index))
}

/**
 * ⇄ / kéo thả: chuyển mục sang ngày + buổi khác. `before` = chỉ số (trong ngày đích, tính trên danh sách gốc) của mục sẽ
 * đứng ngay sau; không có thì đứng cuối buổi. Trả null khi vị trí không đổi.
 */
export function moveTo(plan: TripPlan, from: { day: number; index: number }, to: { day: number; slot: Slot; before?: number }): RecomputeBody | null {
  const item = plan.days[from.day]?.items[from.index]
  if (!item || !isEditable(item) || !plan.days[to.day]) return null
  const body = toRecomputeBody(plan)
  const days = body.days.map((d) => ({ ...d, items: [...d.items] }))
  // Lấy mục neo trước khi gỡ mục nguồn (chỉ số `before` tính trên danh sách gốc)
  const anchor = to.before !== undefined ? days[to.day].items[to.before] : undefined
  const [source] = days[from.day].items.splice(from.index, 1)
  // Thả lên chính nó (kéo nhẹ rồi nhả tại chỗ): không đổi gì, không rơi về cuối buổi
  if (anchor === source) return null
  const list = days[to.day].items
  const anchorAt = anchor ? list.indexOf(anchor) : -1
  const at = anchorAt >= 0 ? anchorAt : endOfSlot(list, to.slot)
  if (from.day === to.day && at === from.index && item.slot === to.slot) return null
  list.splice(at, 0, moved(source, to.slot))
  return { ...body, days }
}

/** Mục mới từ ô tìm kiếm: quán ăn → bữa ăn, còn lại → tham quan; đứng cuối buổi. BE tính giờ, thời lượng, tiền. */
export function addPlace(plan: TripPlan, day: number, slot: Slot, place: Pick<PlaceCard, 'id' | 'category'>): RecomputeBody | null {
  if (!plan.days[day] || place.category === 'HOTEL') return null
  const item: BodyItem = {
    type: place.category === 'FOOD' ? 'MEAL' : 'VISIT',
    slot,
    placeId: place.id,
    startLocked: false,
  }
  return withDay(plan, day, (list) => {
    list.splice(endOfSlot(list, slot), 0, item)
    return list
  })
}

/** Id các địa điểm tham quan đã có trong lộ trình (ô thêm địa điểm đánh dấu "Đã có"). */
export function visitPlaceIds(plan: TripPlan): Set<number> {
  const ids = new Set<number>()
  for (const d of plan.days) for (const it of d.items) if (it.type === 'VISIT' && it.place) ids.add(it.place.id)
  return ids
}

/**
 * "Tạo lại ngày": thay các mục của ngày bằng ngày tương ứng trong lộ trình engine vừa sinh lại từ cùng yêu cầu. Bỏ
 * điểm tham quan đã nằm ở ngày khác (người dùng có thể đã chuyển điểm đó sang ngày khác) để không trùng.
 */
export function regenerateDay(plan: TripPlan, day: number, generated: TripPlan): RecomputeBody | null {
  const fresh = generated.days.find((d) => d.dayIndex === plan.days[day]?.dayIndex)
  if (!fresh) return null
  const elsewhere = new Set<number>()
  plan.days.forEach((d, i) => {
    if (i !== day) for (const it of d.items) if (it.type === 'VISIT' && it.place) elsewhere.add(it.place.id)
  })
  const freshBody = toRecomputeBody({ ...generated, days: [fresh] }).days[0]
  const body = toRecomputeBody(plan)
  return {
    ...body,
    days: body.days.map((d, i) => (i === day
      ? { ...d, zone: freshBody.zone, items: freshBody.items.filter((it) => !(it.type === 'VISIT' && it.placeId !== undefined && elsewhere.has(it.placeId))) }
      : d)),
  }
}
