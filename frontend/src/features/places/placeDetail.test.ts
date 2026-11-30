import { describe, expect, it } from 'vitest'
import { hoursRows, hoursSummary, priceRange, surveyedLabel, todayDow } from '@/features/places/placeDetail'

const all = (open: string, close: string) => [1, 2, 3, 4, 5, 6, 7].map((dow) => ({ dow, open, close }))

describe('placeDetail', () => {
  it('khoảng giá', () => {
    expect(priceRange({ minVnd: 40000, maxVnd: 40000 })).toBe('40.000đ')
    expect(priceRange({ minVnd: 30000, maxVnd: 50000 })).toBe('30.000đ – 50.000đ')
    expect(priceRange({ minVnd: 0, maxVnd: 0 })).toBe('Miễn phí')
  })

  it('tháng khảo sát', () => {
    expect(surveyedLabel('2026-11-11')).toBe('khảo sát tháng 11/2026')
  })

  it('thứ trong tuần theo giờ Việt Nam, kể cả khi UTC còn là hôm trước', () => {
    // 2026-11-15 18:00 UTC = 01:00 thứ Hai 16/11 giờ VN
    expect(todayDow(new Date('2026-11-15T18:00:00Z'))).toBe(1)
    expect(todayDow(new Date('2026-11-15T16:00:00Z'))).toBe(7)
  })

  it('7 dòng giờ mở cửa, ngày thiếu = đóng cửa, đánh dấu hôm nay', () => {
    const rows = hoursRows([{ dow: 1, open: '07:00', close: '17:30' }, { dow: 7, open: '00:00', close: '23:59' }], 7)
    expect(rows).toHaveLength(7)
    expect(rows[0]).toEqual({ dow: 1, day: 'Thứ Hai', hours: '07:00 – 17:30', today: false })
    expect(rows[1].hours).toBeNull()
    expect(rows[6]).toMatchObject({ day: 'Chủ nhật', hours: 'Mở cả ngày', today: true })
  })

  it('tóm tắt giờ: hằng ngày nếu 7 ngày như nhau, ngược lại theo hôm nay', () => {
    expect(hoursSummary(all('08:00', '17:00'), 3)).toBe('08:00 – 17:00 hằng ngày')
    expect(hoursSummary([{ dow: 1, open: '18:00', close: '02:00' }], 1)).toBe('Hôm nay 18:00 – 02:00')
    expect(hoursSummary([{ dow: 1, open: '18:00', close: '02:00' }], 2)).toBe('Hôm nay đóng cửa')
    expect(hoursSummary([], 2)).toBeNull()
  })
})
