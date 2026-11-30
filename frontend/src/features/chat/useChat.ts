import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react'
import { chatApi, streamChat, type ChatRequest } from '@/features/chat/api'
import {
  fromDto, lastQuestion, patch, pendingAnswer, userMessage, withDone, withError, withMeta, withToken, type UiMessage,
} from '@/features/chat/chatState'
import { sanitizeQuestion } from '@/features/chat/text'
import { tokenStore } from '@/shared/api/auth-token'
import { ApiError } from '@/shared/api/client'

export type HistoryState = 'idle' | 'loading' | 'not_found' | 'error'

export const STOPPED = 'STOPPED'

interface Options {
  /** Phiên đang mở (từ URL); null = cuộc trò chuyện mới */
  sessionId: string | null
  /**
   * Người đang xem: null khi phiên đăng nhập chưa khôi phục xong (chưa tải gì — gọi lúc chưa có token thì phiên của
   * user bị coi là của người khác → 404), `'guest'` hoặc `u{id}`. Đổi người xem thì tải lại lịch sử.
   */
  viewer: string | null
  /** BE vừa tạo phiên mới cho câu hỏi đầu (event `meta`) */
  onSessionStarted: (id: string, firstQuestion: string) => void
  /** Một lượt hỏi đã xong hoặc lỗi (cập nhật bộ đếm, lịch sử) */
  onSettled: (sessionId: string | null) => void
  onAiUnavailable: () => void
  /** Phiên không còn / không phải của mình (404/403 khi tải lịch sử) */
  onSessionMissing?: (id: string) => void
  /**
   * Gửi bị 401 và phiên đăng nhập đã mất (token bị xoá): người xem sắp đổi thành khách nên danh sách tin bị tải lại —
   * trả câu hỏi để trang đưa lại vào ô nhập. Làm mới lỗi tạm thời (token còn) thì không gọi.
   */
  onUnauthorized?: (question: string) => void
}

/**
 * Trạng thái một cuộc trò chuyện: tải lịch sử khi đổi phiên, gửi câu hỏi / tạo lại và nhận stream.
 * Đổi phiên hoặc rời trang thì huỷ stream đang chạy. Phiên do chính hook vừa tạo (URL đổi sang id mới sau `meta`)
 * không bị tải lại, để không mất câu trả lời đang hiện dần.
 */
export function useChat({ sessionId, viewer, onSessionStarted, onSettled, onAiUnavailable, onSessionMissing, onUnauthorized }: Options) {
  const [messages, setMessagesState] = useState<UiMessage[]>([])
  // Trạng thái tải gắn với nhãn `phiên|lần tải lại`: đổi phiên thì tự thành 'loading' mà không cần setState trong effect
  const [hist, setHist] = useState<{ tag: string; state: HistoryState }>({ tag: '', state: 'idle' })
  const [busy, setBusy] = useState(false)
  const [reload, setReload] = useState(0)
  const messagesRef = useRef<UiMessage[]>([])
  const live = useRef<string | null>(null)
  /** Phiên BE vừa tạo trong lượt hỏi đang chạy: URL đổi sang id này thì không tải lại (giữ câu trả lời đang stream). */
  const created = useRef<string | null>(null)
  const abortRef = useRef<AbortController | null>(null)
  const cb = useRef({ onSessionStarted, onSettled, onAiUnavailable, onSessionMissing, onUnauthorized })
  const reloadRef = useRef(reload)
  const viewerRef = useRef(viewer)
  useLayoutEffect(() => {
    cb.current = { onSessionStarted, onSettled, onAiUnavailable, onSessionMissing, onUnauthorized }
    reloadRef.current = reload
    viewerRef.current = viewer
  })
  const histTag = `${sessionId ?? ''}|${reload}|${viewer}`
  const history: HistoryState = !sessionId ? 'idle' : hist.tag === histTag ? hist.state : 'loading'

  const update = useCallback((f: (l: UiMessage[]) => UiMessage[]) => {
    messagesRef.current = f(messagesRef.current)
    setMessagesState(messagesRef.current)
  }, [])

  const abort = useCallback(() => {
    abortRef.current?.abort()
    abortRef.current = null
    setBusy(false)
  }, [])

  useEffect(() => {
    if (sessionId !== null && sessionId === created.current) {
      created.current = null
      return
    }
    created.current = null
    abort()
    live.current = sessionId
    update(() => [])
    if (!sessionId || viewer === null) return
    const tag = `${sessionId}|${reload}|${viewer}`
    const ac = new AbortController()
    chatApi.messages(sessionId, ac.signal).then(
      (list) => {
        update(() => fromDto(list))
        setHist({ tag, state: 'idle' })
      },
      (e: unknown) => {
        if (ac.signal.aborted) return
        const s = e instanceof ApiError ? e.problem.status : 0
        const missing = s === 404 || s === 403
        setHist({ tag, state: missing ? 'not_found' : 'error' })
        if (missing) cb.current.onSessionMissing?.(sessionId)
      },
    )
    return () => ac.abort()
  }, [sessionId, reload, viewer, abort, update])

  useEffect(() => () => abortRef.current?.abort(), [])

  const run = useCallback(async (body: ChatRequest, key: string, question: string) => {
    const ac = new AbortController()
    abortRef.current = ac
    setBusy(true)
    try {
      await streamChat(body, {
        onMeta: (m) => {
          if (!live.current) {
            live.current = m.sessionId
            created.current = m.sessionId
            setHist({ tag: `${m.sessionId}|${reloadRef.current}|${viewerRef.current}`, state: 'idle' })
            cb.current.onSessionStarted(m.sessionId, question)
          }
          update((l) => patch(l, key, withMeta(m.sources)))
        },
        onToken: (t) => update((l) => patch(l, key, withToken(t))),
        onDone: (d) => update((l) => patch(l, key, withDone(d))),
        onError: (code) => {
          update((l) => patch(l, key, withError(code)))
          if (code === 'AI_UNAVAILABLE') cb.current.onAiUnavailable()
        },
      }, ac.signal)
    } catch (e) {
      const status = e instanceof ApiError ? e.problem.status : 0
      // 401 xét trước "đã huỷ": hết phiên làm người xem đổi → effect huỷ lượt này, nhưng câu hỏi vẫn phải được trả lại
      if (status === 401 && !tokenStore.get()) cb.current.onUnauthorized?.(question)
      if (ac.signal.aborted) {
        // Người dùng bấm Dừng (đổi phiên thì danh sách đã được xoá, patch không còn tác dụng)
        update((l) => patch(l, key, (m) => (m.status === 'streaming' ? withError(STOPPED)(m) : m)))
      } else {
        // BE trả 401 kèm `code: UNAUTHORIZED`; quy về một mã để hiện đúng câu báo hết phiên
        const code = status === 401 ? 'UNAUTHORIZED' : e instanceof ApiError ? (e.problem.code ?? `HTTP_${status}`) : 'NETWORK'
        update((l) => patch(l, key, withError(code)))
        if (code === 'AI_UNAVAILABLE') cb.current.onAiUnavailable()
      }
    } finally {
      if (abortRef.current === ac) {
        abortRef.current = null
        setBusy(false)
      }
      cb.current.onSettled(live.current)
    }
  }, [update])

  const send = useCallback((text: string) => {
    const q = sanitizeQuestion(text)
    if (!q || abortRef.current) return
    const u = userMessage(q)
    const a = pendingAnswer()
    update((l) => [...l, u, a])
    void run({ ...(live.current ? { sessionId: live.current } : {}), message: q }, a.key, q)
  }, [run, update])

  /** "Tạo lại" câu trả lời cuối. Nếu BE chưa nhận câu hỏi (lỗi trước `meta`) thì gửi lại câu hỏi đó. */
  const regenerate = useCallback(() => {
    const list = messagesRef.current
    const last = list.at(-1)
    const q = lastQuestion(list)
    if (abortRef.current || !last || last.role !== 'assistant' || !q) return
    if (last.accepted && live.current) {
      const a = pendingAnswer()
      update((l) => [...l.slice(0, -1), a])
      void run({ sessionId: live.current, message: q, regenerate: true }, a.key, q)
    } else {
      update((l) => l.slice(0, -2))
      send(q)
    }
  }, [run, send, update])

  return {
    messages,
    history,
    busy,
    send,
    regenerate,
    stop: abort,
    retryHistory: () => setReload((n) => n + 1),
  }
}
