import { parseWarnings, type ChatDone, type ChatMessageDto, type ChatSource, type ChatWarning } from '@/features/chat/api'
import type { PlaceCard } from '@/shared/api/types'

/** Tin nhắn hiển thị (gộp tin đọc từ BE và tin đang stream). Hàm thuần bên dưới để kiểm từng bước. */
export interface UiMessage {
  key: string
  role: 'user' | 'assistant'
  content: string
  createdAt: string
  sources: ChatSource[]
  places: PlaceCard[]
  suggestPlanner: boolean
  warnings: ChatWarning[]
  status: 'done' | 'streaming' | 'error'
  /** Mã lỗi (`RATE_LIMITED`, `AI_UNAVAILABLE`, `STREAM_INTERRUPTED`…) khi status = error */
  error?: string
  /** Đã nhận `meta` (BE đã nhận câu hỏi) → thử lại bằng `regenerate`, chưa thì gửi lại câu hỏi. */
  accepted?: boolean
}

let seq = 0
const nextKey = (p: string) => `${p}${++seq}`

export function fromDto(list: ChatMessageDto[]): UiMessage[] {
  return list.map((m) => ({
    key: `m${m.id}`,
    role: String(m.role).toUpperCase() === 'USER' ? 'user' : 'assistant',
    content: m.content ?? '',
    createdAt: m.createdAt,
    sources: Array.isArray(m.sources) ? m.sources : [],
    places: Array.isArray(m.places) ? m.places : [],
    suggestPlanner: m.suggestPlanner === true,
    warnings: parseWarnings(m.warnings),
    status: 'done',
    accepted: true,
  }))
}

export function userMessage(text: string, now = new Date()): UiMessage {
  return {
    key: nextKey('u'), role: 'user', content: text, createdAt: now.toISOString(),
    sources: [], places: [], suggestPlanner: false, warnings: [], status: 'done',
  }
}

export function pendingAnswer(now = new Date()): UiMessage {
  return {
    key: nextKey('a'), role: 'assistant', content: '', createdAt: now.toISOString(),
    sources: [], places: [], suggestPlanner: false, warnings: [], status: 'streaming',
  }
}

/** Cập nhật tin trả lời có `key` (tin khác giữ nguyên tham chiếu). */
export function patch(list: UiMessage[], key: string, f: (m: UiMessage) => UiMessage): UiMessage[] {
  return list.map((m) => (m.key === key ? f(m) : m))
}

export const withMeta = (sources: ChatSource[]) => (m: UiMessage): UiMessage => ({ ...m, sources, accepted: true })
export const withToken = (t: string) => (m: UiMessage): UiMessage => ({ ...m, content: m.content + t })
export const withDone = (d: ChatDone) => (m: UiMessage): UiMessage => ({
  ...m,
  status: 'done',
  places: d.places,
  suggestPlanner: d.suggestPlanner,
  warnings: d.warnings,
})
export const withError = (code: string) => (m: UiMessage): UiMessage => ({ ...m, status: 'error', error: code })

/** Câu hỏi của người dùng ngay trước câu trả lời cuối (dùng cho "Tạo lại"). */
export function lastQuestion(list: UiMessage[]): string | null {
  for (let i = list.length - 1; i >= 0; i--) if (list[i].role === 'user') return list[i].content
  return null
}
