import { describe, expect, it } from 'vitest'
import { isEdited, relativeTime } from '@/features/reviews/format'

const now = Date.parse('2026-11-17T10:00:00Z')
const ago = (ms: number) => new Date(now - ms).toISOString()

describe('relativeTime', () => {
  it('vừa xong / phút / giờ / ngày', () => {
    expect(relativeTime(ago(30_000), now)).toBe('Vừa xong')
    expect(relativeTime(ago(5 * 60_000), now)).toBe('5 phút trước')
    expect(relativeTime(ago(3 * 3_600_000), now)).toBe('3 giờ trước')
    expect(relativeTime(ago(2 * 86_400_000), now)).toBe('2 ngày trước')
    expect(relativeTime(ago(29 * 86_400_000), now)).toBe('29 ngày trước')
  })

  it('từ 30 ngày ghi ngày theo giờ VN; thời điểm tương lai (lệch đồng hồ) coi như vừa xong', () => {
    // 2026-10-17T20:00Z = 18/10/2026 03:00 giờ VN
    expect(relativeTime('2026-10-17T20:00:00Z', now)).toBe('18/10/2026')
    expect(relativeTime(new Date(now + 60_000).toISOString(), now)).toBe('Vừa xong')
    expect(relativeTime('không phải ngày', now)).toBe('')
  })

  it('isEdited bỏ qua chênh lệch nhỏ', () => {
    expect(isEdited('2026-11-17T10:00:00.000Z', '2026-11-17T10:00:00.300Z')).toBe(false)
    expect(isEdited('2026-11-17T10:00:00Z', '2026-11-17T11:00:00Z')).toBe(true)
  })
})
