import { describe, expect, it } from 'vitest'
import { budgetUsage, itemCostText, placeNames, warningText } from '@/features/planner/plan'
import type { TripPlan } from '@/shared/api/types'

const plan = (over: Partial<TripPlan> = {}): TripPlan => ({
  request: {} as TripPlan['request'], hotel: null, days: [], warnings: [], unscheduled: [], budgetVnd: 5_000_000,
  totals: { lodging: 0, meals: 0, tickets: 0, transport: 0, other: 0, grand: 4_000_000 }, ...over,
})

describe('warningText', () => {
  const names = new Map([[7, 'Cầu Rồng']])

  it('đủ các mã cảnh báo của engine, có tên địa điểm và ngày', () => {
    expect(warningText({ code: 'MUST_INCLUDE_DROPPED', params: { placeId: 7, reason: 'NO_TIME' } }, names))
      .toBe('Không xếp được "Cầu Rồng": không đủ thời gian trong ngày.')
    expect(warningText({ code: 'PLACE_CLOSED', params: { placeId: 7, dayIndex: 2 } }, names))
      .toBe('"Cầu Rồng" đóng cửa vào ngày đã xếp (ngày 2).')
    expect(warningText({ code: 'OUTSIDE_OPENING_HOURS', params: { placeId: 99, dayIndex: 1 } }, names))
      .toBe('"Địa điểm #99" nằm ngoài giờ mở cửa (ngày 1).')
    expect(warningText({ code: 'DAY_UNDERFILLED', params: { dayIndex: 3 } }, names)).toBe('Ngày 3 còn trống nhiều thời gian.')
    expect(warningText({ code: 'DAY_OVERFILLED', params: { dayIndex: 1 } }, names)).toBe('Ngày 1 kết thúc quá muộn.')
    expect(warningText({ code: 'NO_HOTEL_IN_BUDGET', params: { capVnd: 1_200_000 } }, names))
      .toBe('Không có khách sạn nào vừa mức lưu trú 1.200.000đ; đã chọn khách sạn rẻ nhất.')
    expect(warningText({ code: 'TIME_OVERLAP', params: { dayIndex: 2, itemIndex: 1 } }, names))
      .toBe('Ngày 2: giờ các hoạt động bị chồng nhau.')
    expect(warningText({ code: 'OVER_BUDGET', params: { grandVnd: 6_000_000, budgetVnd: 5_000_000 } }, names))
      .toBe('Tổng chi phí 6.000.000đ vượt ngân sách 5.000.000đ.')
  })

  it('NO_HOTEL_IN_BUDGET khi lộ trình không có khách sạn nào', () => {
    expect(warningText({ code: 'NO_HOTEL_IN_BUDGET', params: { capVnd: 6_000_000 } }, names, false))
      .toBe('Không tìm được khách sạn phù hợp; lộ trình chưa gồm lưu trú.')
  })

  it('mã lạ / tham số sai kiểu không làm vỡ giao diện', () => {
    expect(warningText({ code: 'NEW_CODE', params: {} }, names)).toBe('Lộ trình có điểm cần kiểm tra lại.')
    expect(warningText({ code: 'OVER_BUDGET', params: { grandVnd: 'x' } }, names)).toBe('Tổng chi phí vượt ngân sách.')
  })

  it('placeNames gộp tên từ lộ trình và danh sách thêm', () => {
    const p = plan({ hotel: { id: 9, name: 'Novotel' } as TripPlan['hotel'] })
    expect([...placeNames(p, [{ id: 7, name: 'Cầu Rồng' }])]).toEqual([[7, 'Cầu Rồng'], [9, 'Novotel']])
  })
})

describe('budgetUsage', () => {
  it('trong / vượt ngân sách, không có ngân sách', () => {
    expect(budgetUsage(plan())).toEqual({ percent: 80, over: false })
    expect(budgetUsage(plan({ totals: { ...plan().totals, grand: 7_000_000 } }))).toEqual({ percent: 100, over: true })
    expect(budgetUsage(plan({ budgetVnd: null }))).toBeNull()
  })
})

describe('itemCostText', () => {
  type Item = Parameters<typeof itemCostText>[0]
  const card = (priceFrom: number | null, tags: string[] = []) => ({ id: 1, name: 'X', priceFrom, tags }) as Item['place']
  const it0 = (over: Partial<Item>): Item => ({ type: 'VISIT', estCostVnd: 0, place: null, ...over }) as Item

  it('0 chỉ là "Miễn phí" khi có căn cứ; giá dịch vụ không tính và thiếu giá thì nói rõ', () => {
    expect(itemCostText(it0({ estCostVnd: 150_000, place: card(150_000) }))).toBe('150.000đ')
    expect(itemCostText(it0({ place: card(500_000) }))).toBe('Chưa tính giá dịch vụ') // Cù Lao Chàm: chỉ SERVICE
    expect(itemCostText(it0({ place: card(null) }))).toBe('Chưa có giá') // Chợ Hàn
    expect(itemCostText(it0({ place: card(0) }))).toBe('Miễn phí')
    expect(itemCostText(it0({ place: card(null, ['mien-phi']) }))).toBe('Miễn phí')
    expect(itemCostText(it0({ type: 'HOTEL', place: card(900_000) }))).toBe('Tính trong lưu trú')
    expect(itemCostText(it0({ type: 'FREE', userCostVnd: 0 }))).toBe('Miễn phí')
    expect(itemCostText(it0({ type: 'FREE' }))).toBe('Chưa có giá')
    // Người dùng sửa chi phí thành 0 (recompute, D11) dù địa điểm có giá / không có giá
    expect(itemCostText(it0({ userCostVnd: 0, place: card(40_000) }))).toBe('Miễn phí')
    expect(itemCostText(it0({ userCostVnd: 0, place: card(null) }))).toBe('Miễn phí')
  })
})
