import { describe, expect, it } from 'vitest'
import { addPlace, moveItem, moveTo, regenerateDay, removeItem, visitPlaceIds } from '@/features/itinerary/edit'
import type { ItineraryItem, PlaceCard, RecomputeBody, TripPlan } from '@/shared/api/types'

type Slot = ItineraryItem['slot']

const place = (id: number, category: PlaceCard['category'] = 'ATTRACTION') =>
  ({ id, slug: `p${id}`, name: `Điểm ${id}`, category, area: { id: 1, slug: 'a', name: 'Hải Châu', zone: 'TRUNG_TAM' } }) as unknown as PlaceCard

const item = (type: ItineraryItem['type'], slot: Slot, id: number | null, extra: Partial<ItineraryItem> = {}): ItineraryItem => ({
  type, slot, place: id === null ? null : place(id, type === 'MEAL' ? 'FOOD' : 'ATTRACTION'),
  start: '08:00', end: '09:00', startLocked: false, durationMinutes: 60, travelMinutes: 10, estCostVnd: 1000, ...extra,
})

function plan(...days: ItineraryItem[][]): TripPlan {
  return {
    request: { mode: 'AI', startDate: '2026-12-01', days: days.length, adults: 2, children: 0 } as TripPlan['request'],
    hotel: null, budgetVnd: null, warnings: [], unscheduled: [],
    totals: { lodging: 0, meals: 0, tickets: 0, transport: 0, other: 0, grand: 0 },
    days: days.map((items, i) => ({ dayIndex: i + 1, date: `2026-12-0${i + 1}`, zone: 'TRUNG_TAM', title: `Ngày ${i + 1}`, items })),
  }
}

/** "slot:placeId" từng mục của mỗi ngày, để so thứ tự. */
const order = (body: RecomputeBody | null) =>
  body?.days.map((d) => d.items.map((x) => `${x.slot[0]}:${x.placeId ?? x.title ?? '-'}`))

const day1 = [
  item('VISIT', 'MORNING', 1),
  item('VISIT', 'MORNING', 2),
  item('MEAL', 'AFTERNOON', 3),
  item('VISIT', 'AFTERNOON', 4),
  item('MEAL', 'EVENING', 5),
]

describe('moveItem (↑ ↓)', () => {
  it('đổi chỗ với mục liền kề cùng buổi', () => {
    expect(order(moveItem(plan(day1), 0, 1, -1))).toEqual([['M:2', 'M:1', 'A:3', 'A:4', 'E:5']])
    expect(order(moveItem(plan(day1), 0, 2, 1))).toEqual([['M:1', 'M:2', 'A:4', 'A:3', 'E:5']])
  })

  it('ở biên buổi thì sang buổi kề bên, giữ vị trí trong mảng', () => {
    expect(order(moveItem(plan(day1), 0, 1, 1))).toEqual([['M:1', 'A:2', 'A:3', 'A:4', 'E:5']])
    expect(order(moveItem(plan(day1), 0, 2, -1))).toEqual([['M:1', 'M:2', 'M:3', 'A:4', 'E:5']])
  })

  it('đầu buổi sáng / cuối buổi tối → null', () => {
    expect(moveItem(plan(day1), 0, 0, -1)).toBeNull()
    expect(moveItem(plan(day1), 0, 4, 1)).toBeNull()
  })

  it('không đụng mục khách sạn', () => {
    const p = plan([item('HOTEL', 'MORNING', 9), item('VISIT', 'MORNING', 1)])
    expect(moveItem(p, 0, 1, -1)).toBeNull()
    expect(moveItem(p, 0, 0, 1)).toBeNull()
  })

  it('mục chuyển chỗ bỏ giờ + thời lượng cũ; giữ giờ tự khoá và thời lượng hoạt động tự do', () => {
    const p = plan([
      item('VISIT', 'MORNING', 1),
      item('FREE', 'MORNING', null, { title: 'Spa', startLocked: true, start: '09:30', durationMinutes: 90 }),
    ])
    const body = moveItem(p, 0, 1, -1)!
    const [free, visit] = body.days[0].items
    expect(free).toMatchObject({ type: 'FREE', start: '09:30', startLocked: true, durationMinutes: 90, title: 'Spa' })
    expect(visit).toEqual({ type: 'VISIT', slot: 'MORNING', placeId: 1, startLocked: false })
  })

  it('không đổi plan gốc; ngày khác giữ nguyên giờ, thời lượng', () => {
    const p = plan(day1, [item('VISIT', 'MORNING', 7)])
    const before = JSON.stringify(p)
    const body = moveItem(p, 0, 1, -1)!
    expect(JSON.stringify(p)).toBe(before)
    expect(body.days[1].items[0]).toMatchObject({ placeId: 7, start: '08:00', durationMinutes: 60 })
    expect(body.days[0].zone).toBe('TRUNG_TAM')
  })
})

describe('removeItem (✕)', () => {
  it('xoá đúng mục', () => {
    expect(order(removeItem(plan(day1), 0, 2))).toEqual([['M:1', 'M:2', 'A:4', 'E:5']])
  })
  it('chỉ số sai hoặc khách sạn → null', () => {
    expect(removeItem(plan(day1), 0, 9)).toBeNull()
    expect(removeItem(plan([item('HOTEL', 'MORNING', 9)]), 0, 0)).toBeNull()
  })
})

describe('moveTo (⇄ / kéo thả)', () => {
  it('sang ngày khác, cuối buổi đích', () => {
    const p = plan(day1, [item('VISIT', 'MORNING', 7), item('VISIT', 'EVENING', 8)])
    expect(order(moveTo(p, { day: 0, index: 0 }, { day: 1, slot: 'AFTERNOON' }))).toEqual([
      ['M:2', 'A:3', 'A:4', 'E:5'],
      ['M:7', 'A:1', 'E:8'],
    ])
  })

  it('cùng ngày sang buổi khác', () => {
    expect(order(moveTo(plan(day1), { day: 0, index: 0 }, { day: 0, slot: 'EVENING' })))
      .toEqual([['M:2', 'A:3', 'A:4', 'E:5', 'E:1']])
  })

  it('thả trước một mục (chỉ số theo danh sách gốc)', () => {
    expect(order(moveTo(plan(day1), { day: 0, index: 4 }, { day: 0, slot: 'MORNING', before: 0 })))
      .toEqual([['M:5', 'M:1', 'M:2', 'A:3', 'A:4']])
    expect(order(moveTo(plan(day1), { day: 0, index: 0 }, { day: 0, slot: 'AFTERNOON', before: 3 })))
      .toEqual([['M:2', 'A:3', 'A:1', 'A:4', 'E:5']])
  })

  it('thả vào ngày trống', () => {
    expect(order(moveTo(plan(day1, []), { day: 0, index: 3 }, { day: 1, slot: 'MORNING' })))
      .toEqual([['M:1', 'M:2', 'A:3', 'E:5'], ['M:4']])
  })

  it('vị trí không đổi → null', () => {
    expect(moveTo(plan(day1), { day: 0, index: 1 }, { day: 0, slot: 'MORNING' })).toBeNull()
    expect(moveTo(plan(day1), { day: 0, index: 1 }, { day: 0, slot: 'MORNING', before: 1 })).toBeNull()
    expect(moveTo(plan(day1), { day: 0, index: 1 }, { day: 0, slot: 'MORNING', before: 2 })).toBeNull()
    expect(moveTo(plan(day1), { day: 0, index: 0 }, { day: 5, slot: 'MORNING' })).toBeNull()
  })

  it('thả lên chính nó (mục không đứng cuối buổi) → null, không dời xuống cuối buổi', () => {
    expect(moveTo(plan(day1), { day: 0, index: 0 }, { day: 0, slot: 'MORNING', before: 0 })).toBeNull()
    expect(moveTo(plan(day1), { day: 0, index: 2 }, { day: 0, slot: 'AFTERNOON', before: 2 })).toBeNull()
  })
})

describe('addPlace', () => {
  it('quán ăn → MEAL, còn lại → VISIT; cuối buổi; BE tự tính giờ', () => {
    const body = addPlace(plan(day1), 0, 'MORNING', place(10, 'FOOD'))!
    expect(order(body)).toEqual([['M:1', 'M:2', 'M:10', 'A:3', 'A:4', 'E:5']])
    expect(body.days[0].items[2]).toEqual({ type: 'MEAL', slot: 'MORNING', placeId: 10, startLocked: false })
    expect(addPlace(plan(day1), 0, 'EVENING', place(11))!.days[0].items[5]).toMatchObject({ type: 'VISIT', placeId: 11 })
    expect(order(addPlace(plan([]), 0, 'AFTERNOON', place(12)))).toEqual([['A:12']])
  })
  it('khách sạn → null', () => {
    expect(addPlace(plan(day1), 0, 'MORNING', place(10, 'HOTEL'))).toBeNull()
  })
})

describe('visitPlaceIds', () => {
  it('chỉ điểm tham quan', () => {
    expect([...visitPlaceIds(plan(day1))].sort()).toEqual([1, 2, 4])
  })
})

describe('regenerateDay', () => {
  it('thay đúng ngày bằng ngày engine sinh lại, bỏ điểm đã nằm ở ngày khác', () => {
    const current = plan(day1, [item('VISIT', 'MORNING', 7)])
    const fresh = plan([item('VISIT', 'MORNING', 30)], [item('VISIT', 'MORNING', 1), item('VISIT', 'AFTERNOON', 31), item('MEAL', 'EVENING', 3)])
    fresh.days[1].zone = 'NAM'
    const body = regenerateDay(current, 1, fresh)!
    expect(order(body)).toEqual([['M:1', 'M:2', 'A:3', 'A:4', 'E:5'], ['A:31', 'E:3']])
    expect(body.days[1].zone).toBe('NAM')
    expect(body.days[0].items[0]).toMatchObject({ start: '08:00', durationMinutes: 60 })
  })
  it('lộ trình sinh lại không có ngày đó → null', () => {
    expect(regenerateDay(plan(day1, []), 1, plan(day1))).toBeNull()
  })
})
