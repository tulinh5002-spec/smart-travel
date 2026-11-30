import type { ChatSessionSummary } from '@/features/chat/api'

/**
 * Lịch sử phiên của KHÁCH (API.md: "khách: FE lưu id phiên trong localStorage"). Chỉ giữ id + tên + thời điểm;
 * nội dung luôn đọc lại từ BE (`GET /chat/sessions/{id}/messages`). Dữ liệu từ localStorage không tin cậy:
 * bỏ mục sai dạng, không lỗi khi storage bị chặn.
 */
const KEY = 'st.chat.guestSessions'
export const MAX_GUEST_SESSIONS = 30
export const MAX_TITLE_LENGTH = 60
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i

function storage(): Storage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

export function isSessionId(v: unknown): v is string {
  return typeof v === 'string' && UUID.test(v)
}

/** Tên phiên từ câu hỏi đầu: gộp khoảng trắng, cắt theo code point (không cắt đôi emoji/surrogate). */
export function titleFrom(message: string): string {
  const s = message.replace(/\s+/g, ' ').trim()
  const cps = [...s]
  return cps.length <= MAX_TITLE_LENGTH ? s : `${cps.slice(0, MAX_TITLE_LENGTH - 1).join('').trimEnd()}…`
}

export function parseGuestSessions(raw: unknown): ChatSessionSummary[] {
  if (!Array.isArray(raw)) return []
  const seen = new Set<string>()
  const out: ChatSessionSummary[] = []
  for (const v of raw) {
    if (!v || typeof v !== 'object') continue
    const { id, title, updatedAt } = v as Record<string, unknown>
    if (!isSessionId(id) || seen.has(id)) continue
    if (typeof updatedAt !== 'string' || Number.isNaN(Date.parse(updatedAt))) continue
    seen.add(id)
    out.push({ id, title: typeof title === 'string' ? titleFrom(title) || null : null, updatedAt })
  }
  return sortSessions(out).slice(0, MAX_GUEST_SESSIONS)
}

export function sortSessions(list: ChatSessionSummary[]): ChatSessionSummary[] {
  return [...list].sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt))
}

export function loadGuestSessions(): ChatSessionSummary[] {
  try {
    const raw = storage()?.getItem(KEY)
    return raw ? parseGuestSessions(JSON.parse(raw)) : []
  } catch {
    return []
  }
}

function save(list: ChatSessionSummary[]) {
  try {
    storage()?.setItem(KEY, JSON.stringify(list.slice(0, MAX_GUEST_SESSIONS)))
  } catch {
    // hết dung lượng / bị chặn: bỏ qua, chỉ mất lịch sử của khách
  }
}

/** Thêm hoặc cập nhật phiên (đưa lên đầu). `title` chỉ đặt khi phiên chưa có tên. */
export function upsertGuestSession(id: string, title: string | null, now = new Date()): ChatSessionSummary[] {
  const list = loadGuestSessions()
  const old = list.find((s) => s.id === id)
  const next = sortSessions([
    { id, title: old?.title ?? (title ? titleFrom(title) : null), updatedAt: now.toISOString() },
    ...list.filter((s) => s.id !== id),
  ])
  save(next)
  return next.slice(0, MAX_GUEST_SESSIONS)
}

export function renameGuestSession(id: string, title: string): ChatSessionSummary[] {
  const next = loadGuestSessions().map((s) => (s.id === id ? { ...s, title: titleFrom(title) } : s))
  save(next)
  return next
}

export function removeGuestSession(id: string): ChatSessionSummary[] {
  const next = loadGuestSessions().filter((s) => s.id !== id)
  save(next)
  return next
}
