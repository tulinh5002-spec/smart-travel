import { tokenStore } from '@/shared/api/auth-token'

export interface ProblemDetail {
  status: number
  title?: string
  detail?: string
  code?: string
  errors?: { field: string; message: string }[]
}

export class ApiError extends Error {
  readonly problem: ProblemDetail

  constructor(problem: ProblemDetail) {
    super(problem.detail ?? problem.title ?? `HTTP ${problem.status}`)
    this.problem = problem
  }
}

const BASE = '/api/v1'
const REFRESH_TIMEOUT_MS = 10_000

export interface AuthUser {
  id: number
  email: string
  displayName: string
  role: 'USER' | 'ADMIN'
}
export interface AuthResponse {
  accessToken: string
  user: AuthUser
}

// `retry`: gọi lại sau khi đã có phiên mới. Khi đó Authorization do caller tự truyền (token cũ, đã bị 401)
// phải bị thay bằng Bearer hiện tại, nếu không lần gọi lại vẫn 401.
async function raw(path: string, init?: RequestInit, retry = false, timeoutMs?: number): Promise<Response> {
  // Không gửi Bearer tới /auth/*: BE (resource server) trả 401 nếu token đính kèm đã hết hạn,
  // kể cả với endpoint permitAll (login/register/refresh/logout). Các endpoint này không cần token.
  const token = path.startsWith('/auth/') ? null : tokenStore.get()
  // `headers` của caller có thể là object, Headers hoặc mảng cặp: chuẩn hóa về object (tên chữ thường) rồi
  // để header của caller ghi đè mặc định, không phân biệt hoa thường.
  const extra: Record<string, string> = {}
  new Headers(init?.headers).forEach((v, k) => {
    extra[k] = v
  })
  if (retry && token) delete extra.authorization
  const headers: Record<string, string> = {}
  // Chỉ mặc định JSON cho body chuỗi; FormData/Blob/URLSearchParams để trình duyệt tự đặt Content-Type (kèm boundary).
  if (typeof init?.body === 'string' && !('content-type' in extra)) headers['Content-Type'] = 'application/json'
  if (token && !('authorization' in extra)) headers.Authorization = `Bearer ${token}`
  return fetch(`${BASE}${path}`, {
    ...init,
    credentials: 'include',
    headers: { ...headers, ...extra },
    signal: withTimeout(init?.signal, timeoutMs),
  })
}

/** Tín hiệu hết giờ tạo mới cho TỪNG lần fetch (kể cả lần gọi lại sau refresh), gộp với signal của caller nếu có. */
function withTimeout(signal: AbortSignal | null | undefined, timeoutMs?: number): AbortSignal | null | undefined {
  if (!timeoutMs) return signal
  const timeout = AbortSignal.timeout(timeoutMs)
  if (!signal) return timeout
  if (typeof AbortSignal.any === 'function') return AbortSignal.any([signal, timeout])
  // Trình duyệt cũ không có AbortSignal.any: tự gộp, không bỏ mất tín hiệu huỷ của caller
  const merged = new AbortController()
  for (const s of [signal, timeout]) {
    if (s.aborted) merged.abort(s.reason)
    else s.addEventListener('abort', () => merged.abort(s.reason), { once: true })
  }
  return merged.signal
}

async function toError(res: Response): Promise<ApiError> {
  const body = (await res.json().catch(() => ({}))) as Partial<ProblemDetail>
  return new ApiError({ ...body, status: res.status })
}

// "Thế hệ" phiên: tăng mỗi khi đăng nhập/đăng xuất. Một lần refresh bắt đầu ở thế hệ cũ sẽ bị bỏ kết quả,
// để không khôi phục token sau logout hay xóa token của phiên vừa đăng nhập.
let generation = 0
export const bumpAuthGeneration = () => {
  generation++
}

// Gộp các lần refresh đồng thời thành một lời gọi (BE xoay vòng token; gọi song song dễ bị coi là dùng lại).
let refreshing: Promise<AuthResponse | null> | null = null

/** Chờ lần refresh đang bay (nếu có) kết thúc, kể cả khi nó lỗi. */
export const waitForRefresh = async (): Promise<void> => {
  await refreshing
}

// Khi đang đăng xuất không được bắt đầu refresh mới: response refresh có thể Set-Cookie `rt` mới
// sau khi logout đã xóa cookie, làm phiên "sống lại" (BE không thu hồi cookie mới hơn khi logout bằng cookie cũ).
let loggingOut = false
export const setLoggingOut = (v: boolean) => {
  loggingOut = v
}

export function refreshSession(): Promise<AuthResponse | null> {
  if (loggingOut) return Promise.resolve(null)
  if (refreshing) return refreshing
  const run = async (): Promise<AuthResponse | null> => {
    const startedAt = generation
    try {
      const res = await fetch(`${BASE}/auth/refresh`, {
        method: 'POST',
        credentials: 'include',
        signal: AbortSignal.timeout(REFRESH_TIMEOUT_MS),
      })
      if (!res.ok) {
        // Chỉ coi là hết phiên khi BE từ chối (401/403); lỗi 5xx tạm thời không được đăng xuất người dùng.
        if ((res.status === 401 || res.status === 403) && startedAt === generation) tokenStore.set(null)
        return null
      }
      const data = (await res.json()) as AuthResponse
      if (startedAt !== generation) return null
      tokenStore.set(data.accessToken)
      onRefreshed(data.user)
      return data
    } catch {
      // Lỗi mạng hoặc quá thời gian chờ: giữ nguyên token hiện có.
      return null
    }
  }
  // Dọn bằng .finally (chạy bất đồng bộ, SAU khi đã gán) để lỗi đồng bộ trong run() không làm kẹt `refreshing`.
  const p: Promise<AuthResponse | null> = run().finally(() => {
    if (refreshing === p) refreshing = null
  })
  refreshing = p
  return p
}

let onSessionExpired: () => void = () => {}
export const setSessionExpiredHandler = (fn: () => void) => {
  onSessionExpired = fn
}
/** Cho các lời gọi không đi qua `api()` (stream chat): refresh thất bại, token đã bị xoá → người dùng thành khách. */
export const notifySessionExpired = () => onSessionExpired()

let onRefreshed: (user: AuthUser) => void = () => {}
export const setRefreshedHandler = (fn: (user: AuthUser) => void) => {
  onRefreshed = fn
}

export interface ApiOptions {
  /** Hết giờ cho mỗi lần fetch (ms); mặc định không giới hạn. */
  timeoutMs?: number
}

export async function api<T>(path: string, init?: RequestInit, opts?: ApiOptions): Promise<T> {
  const usedToken = tokenStore.get()
  const t = opts?.timeoutMs
  let res = await raw(path, init, false, t)
  // 401 khi đang có token: refresh một lần rồi gọi lại. Bỏ qua các endpoint /auth/*.
  if (res.status === 401 && !path.startsWith('/auth/') && usedToken) {
    const current = tokenStore.get()
    if (current && current !== usedToken) {
      // Một request khác đã refresh xong: dùng token mới, không xoay vòng thêm lần nữa.
      res = await raw(path, init, true, t)
    } else {
      const session = await refreshSession()
      const now = tokenStore.get()
      // Có phiên mới (từ refresh này, hoặc người dùng vừa đăng nhập trong lúc chờ) thì gọi lại với token hiện tại.
      if (session || (now && now !== usedToken)) res = await raw(path, init, true, t)
      else if (!now) onSessionExpired()
    }
  }
  if (!res.ok) throw await toError(res)
  if (res.status === 204) return undefined as T
  return (await res.json()) as T
}
