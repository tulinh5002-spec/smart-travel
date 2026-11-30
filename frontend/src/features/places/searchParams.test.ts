import { describe, expect, it, vi } from 'vitest'
import {
  EMPTY_FILTERS, MAX_PAGE, MAX_PRICE, MAX_Q_LENGTH, parseFilters, replaceControlChars, toApiQuery, toSearchParams,
  truncateUtf16,
} from '@/features/places/searchParams'

const parse = (s: string) => parseFilters(new URLSearchParams(s))

describe('searchParams', () => {
  it('đọc đủ bộ lọc từ URL', () => {
    expect(parse('q=b%C3%A0+n%C3%A0&category=attraction&area=hai-chau&tags=bien,,check-in,bien&priceMax=300000&ratingMin=4&sort=price&page=2'))
      .toEqual({
        q: 'bà nà', category: 'ATTRACTION', area: 'hai-chau', tags: ['bien', 'check-in'],
        priceMax: 300000, ratingMin: 4, sort: 'price', page: 2,
      })
  })

  it('bỏ qua giá trị lạ thay vì làm trang lỗi', () => {
    expect(parse('category=XYZ&priceMax=-5&ratingMin=9&sort=hot&page=0')).toEqual(EMPTY_FILTERS)
    expect(parse('priceMax=1e9&page=abc')).toEqual(EMPTY_FILTERS)
  })

  it('q: ký tự điều khiển (vd tab từ ô tìm kiếm trang chủ) thành dấu cách, không bỏ cả từ khoá', () => {
    expect(parse('q=ba%09na').q).toBe('ba na')
    expect(parse('q=%09%00').q).toBe('')
    expect(replaceControlChars('a\tb\u0000\u0007c')).toBe('a b c')
  })

  it('q: cắt 100 đơn vị UTF-16 rồi mới bỏ khoảng trắng ở đầu/cuối, không cắt đôi emoji', () => {
    expect(parse(`q=${'x'.repeat(99)}%20y`).q).toBe('x'.repeat(99))
    // BE đếm đơn vị UTF-16 (String.length()): emoji = 2 đơn vị → tối đa 50 emoji
    const emoji = String.fromCodePoint(0x1f600)
    expect(parse(`q=${encodeURIComponent(emoji.repeat(50))}`).q).toBe(emoji.repeat(50))
    expect(parse(`q=${encodeURIComponent(emoji.repeat(51))}`).q).toBe(emoji.repeat(50))
    // 99 đơn vị + emoji (2 đơn vị) vượt 100 → bỏ cả emoji, không để nửa cặp surrogate
    expect(parse(`q=${'x'.repeat(99)}${encodeURIComponent(emoji)}`).q).toBe('x'.repeat(99))
  })

  it('q: không cắt đôi ký tự hiển thị (emoji ghép ZWJ, chữ + dấu tổ hợp)', () => {
    const family = '\u{1F468}\u200d\u{1F469}\u200d\u{1F467}' // 8 đơn vị UTF-16
    expect(truncateUtf16('x'.repeat(97) + family, 100)).toBe('x'.repeat(97))
    expect(truncateUtf16('x'.repeat(92) + family, 100)).toBe('x'.repeat(92) + family)
    expect(truncateUtf16('a'.repeat(99) + 'e\u0301', 100)).toBe('a'.repeat(99))
  })

  it('trình duyệt không có Intl.Segmenter: cắt theo code point, vẫn ≤ 100 đơn vị và không để nửa cặp surrogate', async () => {
    vi.stubGlobal('Intl', { ...Intl, Segmenter: undefined })
    vi.resetModules()
    try {
      const m = await import('./searchParams')
      const family = String.fromCodePoint(0x1f468, 0x200d, 0x1f469, 0x200d, 0x1f467)
      // Không có Segmenter: giữ 👨 + ZWJ (đủ 100 đơn vị), khác nhánh Segmenter (bỏ cả cụm)
      expect(m.truncateUtf16('x'.repeat(97) + family, 100)).toBe('x'.repeat(97) + family.slice(0, 3))
      expect(m.truncateUtf16('x'.repeat(99) + String.fromCodePoint(0x1f600), 100)).toBe('x'.repeat(99))
    } finally {
      vi.unstubAllGlobals()
      vi.resetModules()
    }
  })

  it('q gửi BE (toApiQuery) luôn ≤ 100 đơn vị UTF-16, kể cả có khoảng trắng Unicode ở đầu', () => {
    const emoji = String.fromCodePoint(0x1f600)
    for (const raw of [emoji.repeat(51), '\u00a0'.repeat(5) + 'x'.repeat(100), '\u3000'.repeat(3) + 'y'.repeat(100)]) {
      const sent = new URLSearchParams(toApiQuery(parse(`q=${encodeURIComponent(raw)}`))).get('q')!
      expect(sent.length).toBeLessThanOrEqual(MAX_Q_LENGTH)
      expect(sent.length).toBeGreaterThan(90)
    }
  })

  it('bỏ area/tags có ký tự điều khiển và số vượt giới hạn (BE sẽ trả 400)', () => {
    expect(parse('q=a%00b&area=hai%0Achau&tags=bien,x%07y')).toEqual({ ...EMPTY_FILTERS, q: 'a b', tags: ['bien'] })
    expect(parse(`page=${MAX_PAGE + 1}&priceMax=${MAX_PRICE + 1}`)).toEqual(EMPTY_FILTERS)
    expect(parse(`page=${MAX_PAGE}&priceMax=${MAX_PRICE}`)).toMatchObject({ page: MAX_PAGE, priceMax: MAX_PRICE })
  })

  it('ghi URL gọn: bỏ mặc định, giữ days cho planner', () => {
    const f = { ...EMPTY_FILTERS, q: 'hội an', tags: ['ve-dem'] }
    expect(toSearchParams(f, new URLSearchParams('days=3&foo=1')).toString()).toBe('q=h%E1%BB%99i+an&tags=ve-dem&days=3')
    expect(toSearchParams(EMPTY_FILTERS).toString()).toBe('')
  })

  it('URL → bộ lọc → URL giữ nguyên', () => {
    const url = 'q=bana&category=FOOD&area=son-tra&tags=a%2Cb&priceMax=0&ratingMin=4.5&sort=rating&page=3'
    expect(toSearchParams(parse(url)).toString()).toBe(url)
  })

  it('tham số API: trang 0-based, size 12, luôn có sort', () => {
    expect(toApiQuery({ ...EMPTY_FILTERS, page: 2, priceMax: 0 })).toBe('priceMax=0&sort=relevance&page=1&size=12')
  })
})
