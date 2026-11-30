import { describe, expect, it } from 'vitest'
import { clockTime, dayLabel, longDate, temp, wmoInfo } from '@/features/weather/weather'

describe('weather helpers', () => {
  it('mã WMO → nhãn + icon, mã lạ không lỗi', () => {
    expect(wmoInfo(0)).toEqual({ label: 'Trời quang', icon: 'sun' })
    expect(wmoInfo(3).icon).toBe('cloud')
    expect(wmoInfo(53)).toEqual({ label: 'Mưa phùn', icon: 'drizzle' })
    expect(wmoInfo(81)).toEqual({ label: 'Mưa rào', icon: 'rain' })
    expect(wmoInfo(95)).toEqual({ label: 'Mưa giông', icon: 'storm' })
    expect(wmoInfo(42)).toEqual({ label: 'Không rõ', icon: 'cloud' })
  })

  it('đổi °C/°F và làm tròn', () => {
    expect(temp(24.6, 'C')).toBe(25)
    expect(temp(25, 'F')).toBe(77)
    expect(temp(-0.4, 'C')).toBe(-0)
  })

  it('nhãn ngày: phần tử đầu là Hôm nay, còn lại CN/T2…T7', () => {
    expect(dayLabel('2026-11-14', 0)).toEqual({ name: 'Hôm nay', short: '14/11' })
    expect(dayLabel('2026-11-15', 1)).toEqual({ name: 'CN', short: '15/11' })
    expect(dayLabel('2026-11-16', 2).name).toBe('T2')
    expect(dayLabel('2026-11-21', 3).name).toBe('T7')
    expect(dayLabel('2026-01-05', 1).short).toBe('05/01')
  })

  it('ngày giờ theo giờ Việt Nam', () => {
    // 2026-11-13 18:00 UTC = 01:00 thứ Bảy 14/11 giờ VN
    expect(longDate(new Date('2026-11-13T18:00:00Z'))).toBe('Thứ Bảy, 14/11/2026')
    expect(clockTime('2026-11-14T19:20:00+07:00')).toBe('19:20')
  })
})
