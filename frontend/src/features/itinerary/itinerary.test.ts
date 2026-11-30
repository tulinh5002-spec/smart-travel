import { describe, expect, it } from 'vitest'
import {
  costSegments, dateRange, dateRangeFrom, dayCost, defaultTitle, groupBySlot, routePoints, toRecomputeBody, tripLength,
} from '@/features/itinerary/itinerary'
import type { ItineraryItem, PlaceCard, TripPlan } from '@/shared/api/types'

const place = (id: number, name: string, lat = 16, lng = 108): PlaceCard => ({
  id, slug: `p${id}`, name, category: 'ATTRACTION', area: { slug: 'a', name: 'A' }, imageUrl: null, avgRating: 0,
  reviewCount: 0, priceFrom: null, tags: [], avgVisitMinutes: 60, indoor: false, favorite: null, wishlisted: null, lat, lng,
})
const item = (over: Partial<ItineraryItem>): ItineraryItem => ({
  type: 'VISIT', slot: 'MORNING', place: null, start: '08:00', end: '09:00', startLocked: false, durationMinutes: 60,
  travelMinutes: 0, estCostVnd: 0, ...over,
})
const plan = (over: Partial<TripPlan> = {}): TripPlan => ({
  request: { mode: 'AI', startDate: '2026-12-01', days: 2 } as TripPlan['request'],
  hotel: null,
  days: [
    { dayIndex: 1, date: '2026-12-01', zone: 'TRUNG_TAM', title: 'Trung tâm Đà Nẵng', items: [] },
    { dayIndex: 2, date: '2026-12-02', zone: 'BA_NA', title: 'Bà Nà Hills', items: [] },
  ],
  totals: { lodging: 0, meals: 0, tickets: 0, transport: 0, other: 0, grand: 0 },
  budgetVnd: null, warnings: [], unscheduled: [],
  ...over,
})

describe('toRecomputeBody', () => {
  it('giữ thứ tự, placeId, thời lượng, zone và các trường người dùng nhập; bỏ con số do BE tính', () => {
    const p = plan()
    p.days[0].items = [
      item({ place: place(5, 'Cầu Rồng'), durationMinutes: 75, estCostVnd: 99, travelMinutes: 7, end: '09:15' }),
      item({ type: 'FREE', slot: 'EVENING', title: 'Đi dạo', address: 'Bạch Đằng', userCostVnd: 50_000,
        costPerPerson: true, note: 'mang áo', startLocked: true, start: '19:00' }),
    ]
    const body = toRecomputeBody(p)
    expect(body.request).toBe(p.request)
    expect(body.days[0]).toEqual({
      dayIndex: 1, zone: 'TRUNG_TAM', items: [
        { type: 'VISIT', slot: 'MORNING', placeId: 5, start: '08:00', startLocked: false, durationMinutes: 75 },
        { type: 'FREE', slot: 'EVENING', start: '19:00', startLocked: true, durationMinutes: 60, title: 'Đi dạo',
          address: 'Bạch Đằng', userCostVnd: 50_000, costPerPerson: true, note: 'mang áo' },
      ],
    })
    expect(body.days[1]).toEqual({ dayIndex: 2, zone: 'BA_NA', items: [] })
  })
})

describe('chi phí', () => {
  it('dayCost cộng chi phí các mục trong ngày', () => {
    const d = plan().days[0]
    d.items = [item({ estCostVnd: 100_000 }), item({ type: 'MEAL', estCostVnd: 250_000 })]
    expect(dayCost(d)).toBe(350_000)
  })

  it('costSegments theo thứ tự Figma, bỏ khoản 0, tỉ lệ cộng lại = 1', () => {
    const segs = costSegments({ lodging: 2_000_000, meals: 1_000_000, tickets: 1_000_000, transport: 0, other: 0, grand: 4_000_000 })
    expect(segs.map((s) => s.key)).toEqual(['tickets', 'meals', 'lodging'])
    expect(segs.map((s) => s.fraction)).toEqual([0.25, 0.25, 0.5])
    expect(costSegments({ lodging: 0, meals: 0, tickets: 0, transport: 0, other: 0, grand: 0 })).toEqual([])
  })
})

describe('ngày và tên', () => {
  it('tripLength', () => {
    expect(tripLength(1)).toBe('1 ngày')
    expect(tripLength(3)).toBe('3N2Đ')
  })

  it('dateRange / dateRangeFrom (qua tháng, 1 ngày)', () => {
    expect(dateRange(plan())).toBe('01/12/2026 → 02/12/2026')
    expect(dateRangeFrom('2026-11-30', 3)).toBe('30/11/2026 → 02/12/2026')
    expect(dateRangeFrom('2026-12-31', 2)).toBe('31/12/2026 → 01/01/2027')
    expect(dateRangeFrom('2026-12-01', 1)).toBe('01/12/2026')
  })

  it('defaultTitle: tên khu vực không trùng, quá dài thì dùng ngày đi', () => {
    expect(defaultTitle(plan())).toBe('Đà Nẵng 2N1Đ – Trung tâm Đà Nẵng & Bà Nà Hills')
    const long = plan()
    long.days = ['Trung tâm Đà Nẵng', 'Ngũ Hành Sơn & Hội An', 'Bà Nà Hills', 'Thánh địa Mỹ Sơn'].map((title, i) => ({
      dayIndex: i + 1, date: `2026-12-0${i + 1}`, zone: 'TRUNG_TAM' as const, title, items: [],
    }))
    expect(defaultTitle(long)).toBe('Đà Nẵng 4N3Đ – từ 01/12/2026')
    const manual = plan()
    manual.days = manual.days.map((d) => ({ ...d, zone: null, title: `Ngày ${d.dayIndex}` }))
    expect(defaultTitle(manual)).toBe('Đà Nẵng 2N1Đ – từ 01/12/2026')
    expect(defaultTitle(manual).length).toBeLessThanOrEqual(100)
  })
})

describe('groupBySlot / routePoints', () => {
  it('nhóm theo buổi, bỏ buổi rỗng, giữ chỉ số gốc', () => {
    const items = [item({ slot: 'AFTERNOON' }), item({ slot: 'MORNING' }), item({ slot: 'AFTERNOON' })]
    expect(groupBySlot(items).map((g) => [g.slot, g.items.map((x) => x.index)])).toEqual([
      ['MORNING', [1]], ['AFTERNOON', [0, 2]],
    ])
  })

  it('khách sạn đứng đầu (số 0), bỏ mục không có địa điểm và ăn trong điểm vừa đi', () => {
    const d = plan().days[0]
    const ba = place(2, 'Bà Nà', 15.99, 107.99)
    d.items = [
      item({ place: ba }),
      item({ type: 'MEAL', place: ba }), // ăn trong điểm
      item({ type: 'MEAL', place: null }), // ăn tại chỗ
      item({ place: place(3, 'Cầu Rồng', 16.06, 108.22) }),
      item({ type: 'FREE', title: 'Tự do' }),
    ]
    expect(routePoints(d, place(1, 'Khách sạn', 16.05, 108.24))).toEqual([
      { lat: 16.05, lng: 108.24, label: 'Khách sạn', order: 0 },
      { lat: 15.99, lng: 107.99, label: 'Bà Nà', order: 1 },
      { lat: 16.06, lng: 108.22, label: 'Cầu Rồng', order: 2 },
    ])
    expect(routePoints(d, null).map((p) => p.order)).toEqual([1, 2])
  })
})
