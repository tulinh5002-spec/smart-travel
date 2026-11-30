import { afterEach, describe, expect, it } from 'vitest'
import {
  addDays, clearDraft, DRAFT_KEY, emptyDraft, firstInvalidStep, hasProgress, loadDraft, parseDraft, prefillFromSearch,
  saveDraft, stepErrors, stepOfField, toTripRequest, tripDays, type AiDraft,
} from '@/features/planner/draft'

const TODAY = '2026-11-23'

const filled = (over: Partial<AiDraft> = {}): AiDraft => ({
  ...emptyDraft(),
  startDate: '2026-12-01', endDate: '2026-12-03', origin: ' Hà Nội ', budgetVnd: 5_000_000,
  interests: ['bien', 'van-hoa'], ...over,
})

afterEach(() => localStorage.clear())

describe('ngày', () => {
  it('tính số ngày gồm cả ngày đi và về, kể cả qua tháng/năm', () => {
    expect(tripDays('2026-12-01', '2026-12-01')).toBe(1)
    expect(tripDays('2026-12-30', '2027-01-02')).toBe(4)
    expect(tripDays('2026-12-03', '2026-12-01')).toBeNull()
    expect(tripDays('2026-02-30', '2026-03-01')).toBeNull()
    expect(addDays('2026-12-31', 1)).toBe('2027-01-01')
  })
})

describe('stepErrors', () => {
  it('bước 1: thiếu ngày, ngày quá khứ, quá 5 ngày, số người ngoài khoảng', () => {
    expect(Object.keys(stepErrors(emptyDraft(), 1, TODAY))).toEqual(['startDate', 'endDate'])
    expect(stepErrors(filled({ startDate: '2026-11-22' }), 1, TODAY).startDate).toMatch(/quá khứ/)
    // Trần khớp BE: hôm nay + 730 ngày
    expect(stepErrors(filled({ startDate: addDays(TODAY, 730), endDate: addDays(TODAY, 731) }), 1, TODAY)).toEqual({})
    expect(stepErrors(filled({ startDate: addDays(TODAY, 731), endDate: addDays(TODAY, 732) }), 1, TODAY).startDate)
      .toMatch(/2 năm/)
    expect(stepErrors(filled({ endDate: '2026-12-06' }), 1, TODAY).endDate).toMatch(/tối đa 5/)
    expect(stepErrors(filled({ endDate: '2026-12-05' }), 1, TODAY)).toEqual({})
    expect(stepErrors(filled({ endDate: '2026-11-30' }), 1, TODAY).endDate).toMatch(/sau hoặc trùng/)
    expect(Object.keys(stepErrors(filled({ adults: 0, children: 11 }), 1, TODAY))).toEqual(['adults', 'children'])
  })

  it('bước 2: ngân sách bắt buộc, ≥ 500.000, số nguyên', () => {
    expect(stepErrors(filled({ budgetVnd: null }), 2, TODAY).budgetVnd).toBe('Nhập ngân sách')
    expect(stepErrors(filled({ budgetVnd: 499_999 }), 2, TODAY).budgetVnd).toMatch(/500\.000/)
    expect(stepErrors(filled({ budgetVnd: 500_000 }), 2, TODAY)).toEqual({})
    expect(stepErrors(filled({ budgetVnd: 1e15 }), 2, TODAY).budgetVnd).toMatch(/quá lớn/)
  })

  it('bước 3: 1–5 sở thích', () => {
    expect(stepErrors(filled({ interests: [] }), 3, TODAY).interests).toBeDefined()
    expect(stepErrors(filled({ interests: ['a', 'b', 'c', 'd', 'e', 'f'] }), 3, TODAY).interests).toBeDefined()
  })

  it('bước 4: khách sạn cụ thể phải chọn, không vừa bắt buộc vừa loại trừ', () => {
    const p = { id: 7, slug: 'cau-rong', name: 'Cầu Rồng' }
    expect(stepErrors(filled({ lodgingMode: 'PLACE' }), 4, TODAY)['lodging.placeId']).toBe('Chọn khách sạn')
    expect(stepErrors(filled({ mustInclude: [p], exclude: [p] }), 4, TODAY).exclude).toMatch(/vừa bắt buộc/)
    expect(stepErrors(filled({ notes: 'x'.repeat(501) }), 4, TODAY).notes).toBeDefined()
  })

  it('firstInvalidStep trả bước đầu còn lỗi', () => {
    expect(firstInvalidStep(filled(), TODAY)).toBeNull()
    expect(firstInvalidStep(filled({ interests: [] }), TODAY)).toBe(3)
    expect(firstInvalidStep(filled({ budgetVnd: null, interests: [] }), TODAY)).toBe(2)
    expect(stepOfField('lodging.placeId')).toBe(4)
    expect(stepOfField('days')).toBe(1)
  })
})

describe('toTripRequest', () => {
  it('đổi nháp thành TripRequest theo docs/API.md', () => {
    const hotel = { id: 15, slug: 'novotel', name: 'Novotel' }
    expect(toTripRequest(filled({ lodgingMode: 'PLACE', lodgingPlace: hotel, notes: '  ', children: 1 }))).toEqual({
      mode: 'AI', startDate: '2026-12-01', days: 3, adults: 2, children: 1, origin: 'Hà Nội', budgetVnd: 5_000_000,
      spendLevel: 'STANDARD', interests: ['bien', 'van-hoa'], pace: 'NORMAL', transport: 'MOTORBIKE',
      lodging: { mode: 'PLACE', placeId: 15 }, mustInclude: [], exclude: [],
    })
    expect(toTripRequest(filled({ lodgingMode: 'NONE', lodgingPlace: hotel })).lodging).toEqual({ mode: 'NONE' })
  })
})

describe('nháp localStorage', () => {
  it('lưu rồi đọc lại đúng, kèm thời điểm lưu', () => {
    saveDraft(filled({ step: 3 }), 1_700_000_000_000)
    expect(loadDraft()).toEqual({ ...filled({ step: 3 }), savedAt: 1_700_000_000_000 })
    clearDraft()
    expect(loadDraft()).toBeNull()
  })

  it('dữ liệu hỏng/sửa tay: bỏ phần sai, không ném lỗi', () => {
    localStorage.setItem(DRAFT_KEY, '{not json')
    expect(loadDraft()).toBeNull()
    expect(parseDraft([1, 2])).toBeNull()
    const d = parseDraft({
      step: 9, adults: 99, children: -1, budgetVnd: 'abc', spendLevel: 'GOLD', interests: ['bien', 'bien', 3, ''],
      mustInclude: [{ id: 1, slug: 'a', name: 'A' }, { id: 'x' }], startDate: '<script>', notes: 'x'.repeat(900),
    })!
    expect(d).toMatchObject({ step: 1, adults: 2, children: 0, budgetVnd: null, spendLevel: 'STANDARD',
      interests: ['bien'], mustInclude: [{ id: 1, slug: 'a', name: 'A' }], startDate: '' })
    expect(d.notes).toHaveLength(500)
  })

  it('hasProgress chỉ đúng khi người dùng đã nhập gì đó', () => {
    expect(hasProgress(emptyDraft())).toBe(false)
    expect(hasProgress({ ...emptyDraft(), budgetVnd: 2_000_000 })).toBe(true)
    expect(hasProgress({ ...emptyDraft(), step: 2 })).toBe(true)
  })
})

describe('prefillFromSearch', () => {
  it('?days → ngày đi là mai; ?places → tối đa 5 slug hợp lệ, bỏ trùng', () => {
    const r = prefillFromSearch(new URLSearchParams('days=3&places=cau-rong,ba-na-hills,cau-rong,BAD!,a,b,c,d'), TODAY)!
    expect(r.draft.startDate).toBe('2026-11-24')
    expect(r.draft.endDate).toBe('2026-11-26')
    expect(r.placeSlugs).toEqual(['cau-rong', 'ba-na-hills', 'a', 'b', 'c'])
  })

  it('không có tham số hợp lệ → null (giữ nháp cũ)', () => {
    expect(prefillFromSearch(new URLSearchParams(''), TODAY)).toBeNull()
    expect(prefillFromSearch(new URLSearchParams('days=9'), TODAY)).toBeNull()
  })
})
