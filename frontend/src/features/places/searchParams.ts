import type { Category } from '@/shared/api/types'

/** Bộ lọc của /search, nằm trên URL để chia sẻ link được (PRD US2.1). */
export interface SearchFilters {
  q: string
  category: Category | null
  area: string | null
  tags: string[]
  priceMax: number | null
  ratingMin: number | null
  sort: Sort
  /** Trang 1-based trên URL (API dùng 0-based). */
  page: number
}

export type Sort = 'relevance' | 'rating' | 'price' | 'price_desc'

export const PAGE_SIZE = 12
export const SORTS: Sort[] = ['relevance', 'rating', 'price', 'price_desc']
export const CATEGORIES: Category[] = ['ATTRACTION', 'FOOD', 'CAFE', 'ACTIVITY', 'SHOPPING', 'HOTEL']
/** Mốc của thanh trượt ngân sách; giá trị cuối = không giới hạn. */
export const BUDGET_STEPS = [0, 50_000, 100_000, 200_000, 300_000, 500_000, 1_000_000, null] as const
export const RATING_OPTIONS = [3, 4, 4.5] as const

/** Trần cho số trên URL: page × 12 phải nằm trong int của BE; giá trên 1 tỷ đồng coi như gõ nhầm. */
export const MAX_PAGE = 10_000
export const MAX_PRICE = 1_000_000_000

function positiveInt(v: string | null, max: number): number | null {
  if (!v || !/^\d+$/.test(v)) return null
  const n = Number(v)
  return n <= max ? n : null
}

// BE trả 400 với ký tự điều khiển (vd %00); bỏ cả giá trị thay vì để trang hiện lỗi.
// eslint-disable-next-line no-control-regex
const CONTROL = /[\u0000-\u001f\u007f-\u009f]/
const clean = (v: string | null): string | null => (v == null || CONTROL.test(v) ? null : v)

/** Thay ký tự điều khiển (vd tab dán vào ô tìm kiếm) bằng dấu cách. */
// eslint-disable-next-line no-control-regex
export const replaceControlChars = (s: string): string => s.replace(/[\u0000-\u001f\u007f-\u009f]+/g, ' ')

/** Độ dài tối đa của `q`, tính theo đơn vị UTF-16 như BE (`String.length()`) và `maxLength` của input. */
export const MAX_Q_LENGTH = 100

const segmenter =
  typeof Intl !== 'undefined' && typeof Intl.Segmenter === 'function'
    ? new Intl.Segmenter(undefined, { granularity: 'grapheme' })
    : null

/** Lặp lười (dừng sớm được) theo ký tự hiển thị; trình duyệt cũ: theo code point. */
function* graphemes(s: string): Generator<string> {
  if (!segmenter) {
    yield* s
    return
  }
  for (const { segment } of segmenter.segment(s)) yield segment
}

/**
 * Cắt tới `max` đơn vị UTF-16 (emoji = 2 đơn vị), không cắt đôi một ký tự hiển thị
 * (emoji ghép ZWJ, chữ + dấu tổ hợp); trình duyệt không có `Intl.Segmenter` thì cắt theo code point.
 */
export function truncateUtf16(s: string, max: number): string {
  let out = ''
  for (const ch of graphemes(s)) {
    if (out.length + ch.length > max) break
    out += ch
  }
  return out
}

/** Đọc bộ lọc từ URL; giá trị lạ bị bỏ qua (link cũ/gõ tay không làm trang lỗi). */
export function parseFilters(params: URLSearchParams): SearchFilters {
  const category = params.get('category')?.toUpperCase() as Category | undefined
  const sort = params.get('sort') as Sort | null
  const rating = Number(params.get('ratingMin'))
  const page = positiveInt(params.get('page'), MAX_PAGE)
  return {
    // q: ký tự điều khiển thành dấu cách (vd tab từ ô tìm kiếm trang chủ) thay vì bỏ cả từ khoá; BE nhận được
    // Cắt 100 đơn vị UTF-16 (như BE, không cắt đôi emoji) RỒI mới trim, để không còn dấu cách ở cuối
    q: truncateUtf16(replaceControlChars(params.get('q') ?? '').trimStart(), MAX_Q_LENGTH).trimEnd(),
    category: category && CATEGORIES.includes(category) ? category : null,
    area: clean(params.get('area')) || null,
    tags: [...new Set((params.get('tags') ?? '').split(',').map((s) => s.trim()).filter((s) => s && clean(s)))],
    priceMax: positiveInt(params.get('priceMax'), MAX_PRICE),
    ratingMin: params.has('ratingMin') && rating > 0 && rating <= 5 ? rating : null,
    sort: sort && SORTS.includes(sort) ? sort : 'relevance',
    page: page && page >= 1 ? page : 1,
  }
}

/** Ghi bộ lọc lên URL, bỏ giá trị mặc định cho link gọn. Giữ nguyên `days` (chỉ để chuyển sang planner). */
export function toSearchParams(f: SearchFilters, keep?: URLSearchParams): URLSearchParams {
  const p = new URLSearchParams()
  if (f.q) p.set('q', f.q)
  if (f.category) p.set('category', f.category)
  if (f.area) p.set('area', f.area)
  if (f.tags.length) p.set('tags', f.tags.join(','))
  if (f.priceMax != null) p.set('priceMax', String(f.priceMax))
  if (f.ratingMin != null) p.set('ratingMin', String(f.ratingMin))
  if (f.sort !== 'relevance') p.set('sort', f.sort)
  if (f.page > 1) p.set('page', String(f.page))
  const days = keep?.get('days')
  if (days) p.set('days', days)
  return p
}

/** Tham số gửi GET /places (page 0-based, size 12). */
export function toApiQuery(f: SearchFilters): string {
  const p = new URLSearchParams()
  if (f.q) p.set('q', f.q)
  if (f.category) p.set('category', f.category)
  if (f.area) p.set('area', f.area)
  if (f.tags.length) p.set('tags', f.tags.join(','))
  if (f.priceMax != null) p.set('priceMax', String(f.priceMax))
  if (f.ratingMin != null) p.set('ratingMin', String(f.ratingMin))
  p.set('sort', f.sort)
  p.set('page', String(f.page - 1))
  p.set('size', String(PAGE_SIZE))
  return p.toString()
}

export const EMPTY_FILTERS: SearchFilters = {
  q: '', category: null, area: null, tags: [], priceMax: null, ratingMin: null, sort: 'relevance', page: 1,
}

/** Có bộ lọc nào ngoài từ khoá không (để hiện gợi ý "xoá bớt bộ lọc"). */
export function hasFilters(f: SearchFilters): boolean {
  return f.category != null || f.area != null || f.tags.length > 0 || f.priceMax != null || f.ratingMin != null
}
