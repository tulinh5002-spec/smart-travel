import { describe, expect, it } from 'vitest'
import { formatPriceFrom, formatVisit } from '@/shared/format'

describe('formatPriceFrom', () => {
  it('có giá > 0: hiện số tiền', () => {
    expect(formatPriceFrom(40000)).toBe('40.000đ')
  })

  it('giá 0 hoặc tag mien-phi: "Miễn phí"', () => {
    expect(formatPriceFrom(0)).toBe('Miễn phí')
    expect(formatPriceFrom(null, ['bien', 'mien-phi'])).toBe('Miễn phí')
  })

  it('không có dữ liệu giá: null (thẻ hiện "Chưa có giá"), không tự nhận là miễn phí', () => {
    expect(formatPriceFrom(null)).toBeNull()
    expect(formatPriceFrom(null, ['am-thuc'])).toBeNull()
  })
})

describe('formatVisit', () => {
  it('phút, giờ (làm tròn 0,5), nửa ngày, cả ngày', () => {
    expect(formatVisit(45)).toBe('45 phút')
    expect(formatVisit(90)).toBe('1,5 giờ')
    expect(formatVisit(240)).toBe('Nửa ngày')
    expect(formatVisit(480)).toBe('Cả ngày')
  })
})
