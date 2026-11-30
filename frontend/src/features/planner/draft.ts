import type { LodgingMode, Pace, SpendLevel, Transport, TripRequest } from '@/shared/api/types'

/**
 * Nháp form "Nhờ AI lập" (PRD US4.1): hàm thuần để kiểm từng bước, lưu/đọc localStorage và đổi sang TripRequest.
 * Giới hạn khớp BE (TripRequest + engine bước 1, docs/API.md).
 */
export const DRAFT_KEY = 'st.planner.ai.v1'
export const MAX_DAYS = 5
export const MAX_PEOPLE = 10
export const MIN_BUDGET_VND = 500_000
/** Trần ngân sách, khớp BE (`TripRequest.MAX_BUDGET_VND`); chặn số vượt Number.MAX_SAFE_INTEGER. */
export const MAX_BUDGET_VND = 100_000_000_000
export const MAX_INTERESTS = 5
export const MAX_MUST_INCLUDE = 5
export const MAX_EXCLUDE = 50
export const ORIGIN_MAX = 80
export const NOTES_MAX = 500
/** Ngày đi xa nhất (khớp BE: hôm nay + 730 ngày). */
export const MAX_FUTURE_DAYS = 730

export type Step = 1 | 2 | 3 | 4
export const STEPS: readonly Step[] = [1, 2, 3, 4]

export interface PlaceRef {
  id: number
  slug: string
  name: string
}

export interface AiDraft {
  step: Step
  startDate: string
  endDate: string
  adults: number
  children: number
  origin: string
  budgetVnd: number | null
  spendLevel: SpendLevel
  interests: string[]
  pace: Pace
  transport: Transport
  lodgingMode: LodgingMode
  lodgingPlace: PlaceRef | null
  mustInclude: PlaceRef[]
  exclude: PlaceRef[]
  notes: string
  /** Thời điểm lưu (ms), để hiện "Lưu tự động lúc …" */
  savedAt?: number
}

/** Tên trường theo TripRequest (khớp `errors[].field` của BE). */
export type Field =
  | 'startDate' | 'endDate' | 'days' | 'adults' | 'children' | 'origin'
  | 'budgetVnd' | 'spendLevel' | 'interests' | 'pace'
  | 'transport' | 'lodging.mode' | 'lodging.placeId' | 'mustInclude' | 'exclude' | 'notes'
export type FieldErrors = Partial<Record<Field, string>>

export function emptyDraft(): AiDraft {
  return {
    step: 1, startDate: '', endDate: '', adults: 2, children: 0, origin: '',
    budgetVnd: null, spendLevel: 'STANDARD', interests: [], pace: 'NORMAL',
    transport: 'MOTORBIKE', lodgingMode: 'AUTO', lodgingPlace: null, mustInclude: [], exclude: [], notes: '',
  }
}

// ---------------------------------------------------------------- ngày (YYYY-MM-DD theo giờ máy)

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/

export function isoDate(d: Date): string {
  const p = (n: number) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`
}

function parseIso(s: string): Date | null {
  if (!ISO_DATE.test(s)) return null
  const [y, m, d] = s.split('-').map(Number)
  const date = new Date(y, m - 1, d)
  // Loại ngày không tồn tại (vd 2026-02-30 bị Date đẩy sang tháng 3)
  return date.getFullYear() === y && date.getMonth() === m - 1 && date.getDate() === d ? date : null
}

export function addDays(iso: string, n: number): string {
  const d = parseIso(iso)
  if (!d) return ''
  d.setDate(d.getDate() + n)
  return isoDate(d)
}

/** Số ngày của chuyến (tính cả ngày đi và ngày về); null nếu ngày sai hoặc về trước đi. */
export function tripDays(start: string, end: string): number | null {
  const a = parseIso(start)
  const b = parseIso(end)
  if (!a || !b) return null
  // Dùng UTC để không lệch 1 ngày khi đổi giờ mùa hè
  const days = Math.round((Date.UTC(b.getFullYear(), b.getMonth(), b.getDate())
    - Date.UTC(a.getFullYear(), a.getMonth(), a.getDate())) / 86_400_000) + 1
  return days >= 1 ? days : null
}

// ---------------------------------------------------------------- kiểm từng bước

const isInt = (n: unknown, min: number, max: number) => Number.isInteger(n) && (n as number) >= min && (n as number) <= max

export function stepErrors(d: AiDraft, step: Step, today: string): FieldErrors {
  const e: FieldErrors = {}
  if (step === 1) {
    if (!parseIso(d.startDate)) e.startDate = 'Chọn ngày đi'
    else if (d.startDate < today) e.startDate = 'Ngày đi không được ở quá khứ'
    else if (d.startDate > addDays(today, MAX_FUTURE_DAYS)) e.startDate = 'Ngày đi tối đa trong vòng 2 năm tới'
    if (!parseIso(d.endDate)) e.endDate = 'Chọn ngày về'
    else if (!e.startDate) {
      const days = tripDays(d.startDate, d.endDate)
      if (days === null) e.endDate = 'Ngày về phải sau hoặc trùng ngày đi'
      else if (days > MAX_DAYS) e.endDate = `Chuyến đi tối đa ${MAX_DAYS} ngày`
    }
    if (!isInt(d.adults, 1, MAX_PEOPLE)) e.adults = `Số người lớn từ 1 đến ${MAX_PEOPLE}`
    if (!isInt(d.children, 0, MAX_PEOPLE)) e.children = `Số trẻ em từ 0 đến ${MAX_PEOPLE}`
    if (d.origin.length > ORIGIN_MAX) e.origin = `Tối đa ${ORIGIN_MAX} ký tự`
  } else if (step === 2) {
    if (d.budgetVnd === null) e.budgetVnd = 'Nhập ngân sách'
    else if (!isInt(d.budgetVnd, MIN_BUDGET_VND, MAX_BUDGET_VND)) {
      e.budgetVnd = d.budgetVnd < MIN_BUDGET_VND ? 'Ngân sách tối thiểu 500.000 đ' : 'Ngân sách quá lớn'
    }
  } else if (step === 3) {
    if (d.interests.length < 1 || d.interests.length > MAX_INTERESTS) e.interests = `Chọn từ 1 đến ${MAX_INTERESTS} sở thích`
  } else {
    if (d.lodgingMode === 'PLACE' && !d.lodgingPlace) e['lodging.placeId'] = 'Chọn khách sạn'
    if (d.mustInclude.length > MAX_MUST_INCLUDE) e.mustInclude = `Tối đa ${MAX_MUST_INCLUDE} địa điểm bắt buộc`
    if (d.exclude.length > MAX_EXCLUDE) e.exclude = `Tối đa ${MAX_EXCLUDE} địa điểm loại trừ`
    else if (d.exclude.some((x) => d.mustInclude.some((m) => m.id === x.id))) {
      e.exclude = 'Một địa điểm vừa bắt buộc vừa bị loại trừ'
    }
    if (d.notes.length > NOTES_MAX) e.notes = `Tối đa ${NOTES_MAX} ký tự`
  }
  return e
}

/** Bước đầu tiên còn lỗi (để "Tạo lịch trình" quay lại đúng bước), null nếu cả form hợp lệ. */
export function firstInvalidStep(d: AiDraft, today: string): Step | null {
  return STEPS.find((s) => Object.keys(stepErrors(d, s, today)).length > 0) ?? null
}

/** Bước chứa trường mà BE báo lỗi (`errors[].field`). */
export function stepOfField(field: string): Step {
  if (['startDate', 'endDate', 'days', 'adults', 'children', 'origin'].includes(field)) return 1
  if (['budgetVnd', 'spendLevel'].includes(field)) return 2
  if (['interests', 'pace'].includes(field)) return 3
  return 4
}

export function toTripRequest(d: AiDraft): TripRequest {
  const origin = d.origin.trim()
  const notes = d.notes.trim()
  return {
    mode: 'AI',
    startDate: d.startDate,
    days: tripDays(d.startDate, d.endDate) ?? 0,
    adults: d.adults,
    children: d.children,
    ...(origin ? { origin } : {}),
    budgetVnd: d.budgetVnd ?? undefined,
    spendLevel: d.spendLevel,
    interests: d.interests,
    pace: d.pace,
    transport: d.transport,
    lodging: d.lodgingMode === 'PLACE' && d.lodgingPlace
      ? { mode: 'PLACE', placeId: d.lodgingPlace.id }
      : { mode: d.lodgingMode === 'PLACE' ? 'AUTO' : d.lodgingMode },
    mustInclude: d.mustInclude.map((p) => p.id),
    exclude: d.exclude.map((p) => p.id),
    ...(notes ? { notes } : {}),
  }
}

// ---------------------------------------------------------------- lưu nháp (localStorage có thể bị chặn → bỏ qua)

const SPEND: readonly SpendLevel[] = ['SAVING', 'STANDARD', 'PREMIUM']
const PACE: readonly Pace[] = ['RELAXED', 'NORMAL', 'PACKED']
const TRANSPORT: readonly Transport[] = ['MOTORBIKE', 'CAR', 'WALK_GRAB']
const LODGING: readonly LodgingMode[] = ['AUTO', 'PLACE', 'NONE']

const str = (v: unknown, max: number) => (typeof v === 'string' ? v.slice(0, max) : '')
const oneOf = <T,>(v: unknown, all: readonly T[], fallback: T): T => (all.includes(v as T) ? (v as T) : fallback)
const intIn = (v: unknown, min: number, max: number, fallback: number) => (isInt(v, min, max) ? (v as number) : fallback)

function placeRef(v: unknown): PlaceRef | null {
  if (!v || typeof v !== 'object') return null
  const o = v as Record<string, unknown>
  return Number.isSafeInteger(o.id) && (o.id as number) > 0 && typeof o.slug === 'string' && typeof o.name === 'string'
    ? { id: o.id as number, slug: o.slug.slice(0, 120), name: o.name.slice(0, 200) }
    : null
}

const placeRefs = (v: unknown, max: number): PlaceRef[] =>
  Array.isArray(v) ? v.map(placeRef).filter((p): p is PlaceRef => p !== null).slice(0, max) : []

/** Đọc nháp từ dữ liệu không tin cậy (localStorage có thể bị sửa tay / phiên bản cũ): giữ trường hợp lệ, bỏ phần sai. */
export function parseDraft(raw: unknown): AiDraft | null {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
  const o = raw as Record<string, unknown>
  const base = emptyDraft()
  const budget = o.budgetVnd
  return {
    step: oneOf(o.step, STEPS, 1),
    startDate: ISO_DATE.test(str(o.startDate, 10)) ? str(o.startDate, 10) : '',
    endDate: ISO_DATE.test(str(o.endDate, 10)) ? str(o.endDate, 10) : '',
    adults: intIn(o.adults, 1, MAX_PEOPLE, base.adults),
    children: intIn(o.children, 0, MAX_PEOPLE, base.children),
    origin: str(o.origin, ORIGIN_MAX),
    budgetVnd: isInt(budget, 0, MAX_BUDGET_VND) ? (budget as number) : null,
    spendLevel: oneOf(o.spendLevel, SPEND, base.spendLevel),
    interests: Array.isArray(o.interests)
      ? [...new Set(o.interests.filter((t): t is string => typeof t === 'string' && t.length > 0 && t.length <= 60))]
        .slice(0, MAX_INTERESTS)
      : [],
    pace: oneOf(o.pace, PACE, base.pace),
    transport: oneOf(o.transport, TRANSPORT, base.transport),
    lodgingMode: oneOf(o.lodgingMode, LODGING, base.lodgingMode),
    lodgingPlace: placeRef(o.lodgingPlace),
    mustInclude: placeRefs(o.mustInclude, MAX_MUST_INCLUDE),
    exclude: placeRefs(o.exclude, MAX_EXCLUDE),
    notes: str(o.notes, NOTES_MAX),
    ...(Number.isFinite(o.savedAt) ? { savedAt: o.savedAt as number } : {}),
  }
}

function storage(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

export function loadDraft(): AiDraft | null {
  try {
    const raw = storage()?.getItem(DRAFT_KEY)
    return raw ? parseDraft(JSON.parse(raw)) : null
  } catch {
    return null
  }
}

export function saveDraft(d: AiDraft, now: number = Date.now()): void {
  try {
    storage()?.setItem(DRAFT_KEY, JSON.stringify({ ...d, savedAt: now }))
  } catch {
    // Hết dung lượng / bị chặn: form vẫn dùng được, chỉ không có nháp
  }
}

export function clearDraft(): void {
  try {
    storage()?.removeItem(DRAFT_KEY)
  } catch {
    // bỏ qua
  }
}

/** Nháp có đáng hiện thanh "Tiếp tục chỉnh sửa" không (đã nhập gì đó khác mặc định). */
export function hasProgress(d: AiDraft): boolean {
  const e = emptyDraft()
  return d.step > 1 || d.startDate !== '' || d.endDate !== '' || d.origin.trim() !== '' || d.budgetVnd !== null
    || d.interests.length > 0 || d.mustInclude.length > 0 || d.notes.trim() !== ''
    || d.adults !== e.adults || d.children !== e.children
}

// ---------------------------------------------------------------- điền sẵn từ URL (/planner?days=3&places=a,b)

/** `?days` (1–5) → ngày đi = mai, ngày về tương ứng; `?places` → danh sách slug (tối đa 5) để tra id. */
export function prefillFromSearch(search: URLSearchParams, today: string): { draft: AiDraft; placeSlugs: string[] } | null {
  const daysRaw = search.get('days')
  const placesRaw = search.get('places')
  const days = daysRaw !== null && /^[1-5]$/.test(daysRaw) ? Number(daysRaw) : null
  const placeSlugs = [...new Set((placesRaw ?? '').split(',').map((s) => s.trim())
    .filter((s) => /^[a-z0-9-]{1,120}$/.test(s)))].slice(0, MAX_MUST_INCLUDE)
  if (days === null && placeSlugs.length === 0) return null
  const draft = emptyDraft()
  if (days !== null) {
    draft.startDate = addDays(today, 1)
    draft.endDate = addDays(today, days)
  }
  return { draft, placeSlugs }
}
