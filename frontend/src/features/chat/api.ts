import { useQuery } from '@tanstack/react-query'
import { tokenStore } from '@/shared/api/auth-token'
import { api, ApiError, notifySessionExpired, refreshSession, type ProblemDetail } from '@/shared/api/client'
import type { PlaceCard } from '@/shared/api/types'
import { createSseParser } from '@/features/chat/sse'

// ---------------------------------------------------------------- kiểu dữ liệu (docs/API.md + TECH 7.3)

/** `meta.sources[]`: `key` dạng `P12` (địa điểm) / `G3` (bài hướng dẫn) — khớp trích dẫn `[P12]` trong câu trả lời. */
export interface ChatSource {
  key: string
  placeId?: number | null
  slug?: string | null
  name: string
}

/** `GET /chat/sessions/{id}/messages` */
export interface ChatMessageDto {
  id: number
  role: 'USER' | 'ASSISTANT'
  content: string
  sources: ChatSource[]
  places: PlaceCard[]
  suggestPlanner: boolean
  /** Cảnh báo đã lưu cùng câu trả lời (D15 BE đọc từ `chat_message.meta`), cùng dạng `done.warnings` */
  warnings?: unknown
  createdAt: string
}

export interface ChatSessionSummary {
  id: string
  title: string | null
  updatedAt: string
}

export interface ChatQuota {
  used: number
  limit: number
  /** null khi chưa dùng lượt nào trong kỳ */
  resetAt: string | null
}

export interface ChatRequest {
  sessionId?: string
  message: string
  regenerate?: boolean
}

export interface ChatMeta {
  sessionId: string
  sources: ChatSource[]
}

/** `done.warnings[]` (D14): `PRICE_MISMATCH` kèm `text` = số tiền đúng như trong câu trả lời. */
export interface ChatWarning {
  code: string
  text?: string
}

export interface ChatDone {
  messageId: number
  warnings: ChatWarning[]
  places: PlaceCard[]
  suggestPlanner: boolean
}

export interface StreamHandlers {
  onMeta: (m: ChatMeta) => void
  onToken: (t: string) => void
  onDone: (d: ChatDone) => void
  /** Sự kiện `error {code}` của BE, hoặc `STREAM_INTERRUPTED` khi stream đóng mà chưa có `done`/`error`. */
  onError: (code: string) => void
}

export const MAX_MESSAGE_LENGTH = 500
export const STREAM_INTERRUPTED = 'STREAM_INTERRUPTED'

export const chatKeys = {
  all: ['chat'] as const,
  quota: ['chat', 'quota'] as const,
  sessions: ['chat', 'sessions'] as const,
}

// ---------------------------------------------------------------- query

/** BE cache trạng thái 30 s; FE hỏi lại mỗi 30 s. Lỗi (BE tắt, mạng) coi như AI tắt. */
export function useAiStatus() {
  return useQuery({
    queryKey: ['ai', 'status'],
    queryFn: () => api<{ online: boolean }>('/ai/status', undefined, { timeoutMs: 8000 }),
    refetchInterval: 30_000,
    retry: false,
  })
}

/** {@code viewer}: null khi phiên đăng nhập chưa khôi phục xong (khách và user có bộ đếm khác nhau). */
export function useChatQuota(viewer: string | null) {
  return useQuery({
    queryKey: [...chatKeys.quota, viewer],
    enabled: viewer !== null,
    queryFn: () => api<ChatQuota>('/chat/quota', undefined, { timeoutMs: 8000 }),
    retry: false,
    staleTime: 15_000,
    // Tải lại ngay sau `resetAt` (lượt được trả lại) để mở khoá ô nhập mà không cần F5
    refetchInterval: (query) => quotaRefetchMs(query.state.data),
  })
}

/** ms tới lúc tải lại bộ đếm: 1 s sau `resetAt`, tối thiểu 5 s; không có `resetAt` thì không hẹn. */
export function quotaRefetchMs(q: ChatQuota | undefined, now = Date.now()): number | false {
  const at = q?.resetAt ? Date.parse(q.resetAt) : NaN
  return Number.isNaN(at) ? false : Math.max(at - now + 1000, 5000)
}

/** Lịch sử phiên của user đã đăng nhập (khách giữ danh sách ở localStorage, xem `guestSessions.ts`). */
export function useChatSessions(enabled: boolean) {
  return useQuery({
    queryKey: chatKeys.sessions,
    queryFn: () => api<ChatSessionSummary[]>('/chat/sessions', undefined, { timeoutMs: 10_000 }),
    enabled,
  })
}

export const chatApi = {
  messages: (id: string, signal?: AbortSignal) =>
    api<ChatMessageDto[]>(`/chat/sessions/${encodeURIComponent(id)}/messages`, { signal }, { timeoutMs: 15_000 }),
  rename: (id: string, title: string) =>
    api<void>(`/chat/sessions/${encodeURIComponent(id)}`, { method: 'PATCH', body: JSON.stringify({ title }) }),
  remove: (id: string) => api<void>(`/chat/sessions/${encodeURIComponent(id)}`, { method: 'DELETE' }),
}

// ---------------------------------------------------------------- stream

async function post(body: ChatRequest, signal: AbortSignal, token: string | null): Promise<Response> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json', Accept: 'text/event-stream' }
  if (token) headers.Authorization = `Bearer ${token}`
  return fetch('/api/v1/chat/messages', {
    method: 'POST',
    credentials: 'include',
    headers,
    body: JSON.stringify(body),
    signal,
  })
}

function parseJson(data: string): Record<string, unknown> | null {
  try {
    const v: unknown = JSON.parse(data)
    return v && typeof v === 'object' ? (v as Record<string, unknown>) : null
  } catch {
    return null
  }
}

const arr = <T,>(v: unknown): T[] => (Array.isArray(v) ? (v as T[]) : [])

/** Nhận cả dạng `{code, text}` (D14) lẫn chuỗi mã; bỏ phần tử sai dạng. */
export function parseWarnings(v: unknown): ChatWarning[] {
  return arr<unknown>(v).flatMap((w): ChatWarning[] => {
    if (typeof w === 'string') return [{ code: w }]
    if (w && typeof w === 'object' && typeof (w as ChatWarning).code === 'string') {
      const { code, text } = w as ChatWarning
      return [typeof text === 'string' && text.trim() ? { code, text: text.trim() } : { code }]
    }
    return []
  })
}

/**
 * `POST /chat/messages` → SSE (`meta` → `token`* → `done` | `error`). Dùng fetch + ReadableStream vì EventSource
 * không gửi được POST/Bearer. Lỗi HTTP trước khi stream (400, 429 `RATE_LIMITED`…) ném `ApiError`; huỷ bằng `signal`
 * ném `AbortError`. 401 khi đang có token: refresh một lần rồi gửi lại (như `api()`); refresh thất bại thì báo hết phiên
 * và ném 401 — KHÔNG gửi lại không kèm token (BE sẽ tạo phiên khách, tính lượt của IP). Khách không có token thì không cần.
 */
export async function streamChat(body: ChatRequest, h: StreamHandlers, signal: AbortSignal): Promise<void> {
  const used = tokenStore.get()
  let res = await post(body, signal, used)
  let expired = false
  if (res.status === 401 && used) {
    const current = tokenStore.get()
    if (current && current !== used) {
      res = await post(body, signal, current) // request khác vừa refresh xong
    } else {
      const session = await refreshSession()
      const now = tokenStore.get()
      if (now && (session || now !== used)) res = await post(body, signal, now)
      else expired = !now
    }
  }
  if (!res.ok) {
    const problem = (await res.json().catch(() => ({}))) as Partial<ProblemDetail>
    // Báo hết phiên SAU khi đọc xong body và ngay trước khi ném (cùng một tick): báo sớm hơn thì trang kịp đổi người xem,
    // huỷ lượt gửi đang chờ body → lỗi 401 bị coi như "Dừng" và câu hỏi mất.
    if (expired) notifySessionExpired()
    throw new ApiError({ ...problem, status: res.status })
  }
  if (!res.body || !(res.headers.get('content-type') ?? '').includes('text/event-stream')) {
    h.onError(STREAM_INTERRUPTED)
    return
  }

  let finished = false
  const parser = createSseParser(({ event, data }) => {
    if (finished) return
    const d = parseJson(data)
    switch (event) {
      case 'meta':
        if (d && typeof d.sessionId === 'string') h.onMeta({ sessionId: d.sessionId, sources: arr<ChatSource>(d.sources) })
        break
      case 'token':
        if (d && typeof d.t === 'string') h.onToken(d.t)
        break
      case 'done':
        finished = true
        h.onDone({
          messageId: typeof d?.messageId === 'number' ? d.messageId : 0,
          warnings: parseWarnings(d?.warnings),
          places: arr<PlaceCard>(d?.places),
          suggestPlanner: d?.suggestPlanner === true,
        })
        break
      case 'error':
        finished = true
        h.onError(typeof d?.code === 'string' ? d.code : 'INTERNAL_ERROR')
        break
    }
  })

  // TextDecoder({stream}) giữ byte dở của ký tự UTF-8 bị cắt giữa 2 chunk (chữ có dấu = 2–3 byte)
  const decoder = new TextDecoder()
  const reader = res.body.getReader()
  try {
    for (;;) {
      const { value, done } = await reader.read()
      if (done) break
      parser.push(decoder.decode(value, { stream: true }))
      if (finished) break
    }
    if (!finished) {
      parser.push(decoder.decode())
      parser.end()
    }
  } finally {
    reader.cancel().catch(() => {})
  }
  if (!finished) h.onError(STREAM_INTERRUPTED)
}
