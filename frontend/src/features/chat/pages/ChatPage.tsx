import { useQueryClient } from '@tanstack/react-query'
import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import bot20 from '@/assets/figma/icons/bot-20.svg'
import bot32 from '@/assets/figma/icons/bot-32.svg'
import { useAuth } from '@/features/auth/AuthContext'
import {
  chatApi, chatKeys, useAiStatus, useChatQuota, useChatSessions, type ChatSessionSummary,
} from '@/features/chat/api'
import { ChatSidebar } from '@/features/chat/components/ChatSidebar'
import { Composer } from '@/features/chat/components/Composer'
import { AssistantBubble, UserBubble } from '@/features/chat/components/Messages'
import { formatClock } from '@/features/chat/display'
import {
  isSessionId, loadGuestSessions, removeGuestSession, renameGuestSession, upsertGuestSession,
} from '@/features/chat/guestSessions'
import { useChat } from '@/features/chat/useChat'
import { ApiError } from '@/shared/api/client'
import { vi } from '@/shared/i18n/vi'

const t = vi.chat

/** Khoảng cách tới đáy (px) mà vẫn coi là "đang ở cuối" để tự cuộn theo chữ mới. */
const STICK_PX = 80

/**
 * `/chat` theo Figma 04a (màn trống) · 04b (hội thoại) · 04c (đang trả lời). `?s=<uuid>` = phiên đang mở (F5 / chia sẻ
 * link giữ đúng phiên của chính mình), `?q=` = câu hỏi điền sẵn (từ "Hỏi AI về địa điểm này"), không tự gửi.
 */
export function ChatPage() {
  const { user, ready } = useAuth()
  const qc = useQueryClient()
  const [params, setParams] = useSearchParams()
  const raw = params.get('s')
  const sessionId = isSessionId(raw) ? raw : null

  const [draft, setDraft] = useState(() => params.get('q')?.slice(0, 500) ?? '')
  const [showHistory, setShowHistory] = useState(false)
  /** Lần gửi gần nhất bị 401 vì mất phiên đăng nhập: báo + mời đăng nhập lại. Tắt khi gửi lại, đổi phiên hoặc đăng nhập. */
  const [expired, setExpired] = useState(false)
  const [guest, setGuest] = useState<ChatSessionSummary[]>(loadGuestSessions)
  const inputRef = useRef<HTMLTextAreaElement | null>(null)

  // `q` chỉ dùng một lần: bỏ khỏi URL để F5 / Back không điền lại
  useEffect(() => {
    if (!params.has('q')) return
    setParams((p) => {
      const n = new URLSearchParams(p)
      n.delete('q')
      return n
    }, { replace: true })
  }, [params, setParams])

  const status = useAiStatus()
  const online = status.isPending ? true : status.data?.online === true
  // Chờ khôi phục phiên đăng nhập: gọi sớm (chưa có token) thì phiên của user → 404 và bộ đếm là của khách
  const viewer = !ready ? null : user ? `u${user.id}` : 'guest'
  // Đăng nhập lại → tắt cờ (điều chỉnh trong lúc render, không cần effect); đăng xuất sau đó không bật lại báo cũ
  const [seenUser, setSeenUser] = useState(user)
  if (seenUser !== user) {
    setSeenUser(user)
    if (user) setExpired(false)
  }
  const quota = useChatQuota(viewer)
  const serverSessions = useChatSessions(ready && user !== null)

  const chat = useChat({
    sessionId,
    viewer,
    onSessionStarted: (id, question) => {
      if (!user) setGuest(upsertGuestSession(id, question))
      setParams({ s: id }, { replace: true })
    },
    onSettled: (id) => {
      void qc.invalidateQueries({ queryKey: chatKeys.quota })
      if (user) void qc.invalidateQueries({ queryKey: chatKeys.sessions })
      else if (id && loadGuestSessions().some((s) => s.id === id)) setGuest(upsertGuestSession(id, null))
    },
    onAiUnavailable: () => void qc.invalidateQueries({ queryKey: ['ai', 'status'] }),
    // Phiên của khách không còn trên BE (đã xoá / hết hạn) → bỏ khỏi lịch sử cục bộ
    onSessionMissing: (id) => {
      if (!user) setGuest(removeGuestSession(id))
    },
    // Danh sách tin bị tải lại dưới quyền khách: đưa câu hỏi về ô nhập để không mất chữ
    onUnauthorized: (question) => {
      setDraft(question)
      setExpired(true)
    },
  })

  const sessions = user ? serverSessions.data ?? [] : guest
  const sidebarStatus: 'ready' | 'loading' | 'error' = !ready
    ? 'loading'
    : user ? (serverSessions.isPending ? 'loading' : serverSessions.isError ? 'error' : 'ready') : 'ready'

  const q = quota.data
  const lastError = chat.messages.at(-1)?.error
  // Có bộ đếm thì tin bộ đếm (sau 429 bộ đếm được tải lại; qua `resetAt` thì hết khoá); chưa có thì dựa vào lỗi 429
  const limited = q != null ? q.limit > 0 && q.used >= q.limit : lastError === 'RATE_LIMITED'
  // Lịch sử đang tải / không tìm thấy / lỗi tải: không cho gửi (câu trả lời sẽ không hiện và câu hỏi bị mất)
  const disabled = !online || limited || !ready || chat.history !== 'idle'
  const placeholder = !online ? t.placeholderOffline : limited ? t.placeholderLimited : t.placeholder

  const firstQuestion = chat.messages.find((m) => m.role === 'user')?.content
  const activeTitle = sessions.find((s) => s.id === sessionId)?.title?.trim() || firstQuestion || t.assistantName

  // ---------------------------------------------------------------- cuộn theo câu trả lời
  const scroller = useRef<HTMLDivElement>(null)
  const stick = useRef(true)
  useLayoutEffect(() => {
    const el = scroller.current
    if (el && stick.current) el.scrollTop = el.scrollHeight
  }, [chat.messages])

  // ---------------------------------------------------------------- thông báo cho trình đọc màn hình
  const [announce, setAnnounce] = useState('')
  const wasBusy = useRef(false)
  useEffect(() => {
    if (chat.busy && !wasBusy.current) setAnnounce(t.typing)
    if (!chat.busy && wasBusy.current) setAnnounce(chat.messages.at(-1)?.status === 'done' ? t.answered : '')
    wasBusy.current = chat.busy
  }, [chat.busy, chat.messages])

  const send = (text: string) => {
    if (disabled || chat.busy || !text.trim()) return
    stick.current = true
    setExpired(false)
    chat.send(text)
    setDraft('')
  }

  const openSession = (id: string | null) => {
    setShowHistory(false)
    if (id === sessionId) return
    setExpired(false)
    setParams(id ? { s: id } : {})
    if (!id) requestAnimationFrame(() => inputRef.current?.focus())
  }

  const rename = async (id: string, title: string) => {
    await chatApi.rename(id, title)
    if (user) {
      qc.setQueryData<ChatSessionSummary[]>(chatKeys.sessions, (old) => old?.map((s) => (s.id === id ? { ...s, title } : s)))
      void qc.invalidateQueries({ queryKey: chatKeys.sessions })
    } else {
      setGuest(renameGuestSession(id, title))
    }
  }

  const remove = async (id: string) => {
    try {
      await chatApi.remove(id)
    } catch (e) {
      // Đã bị xoá ở nơi khác: vẫn bỏ khỏi danh sách
      if (!(e instanceof ApiError && e.problem.status === 404)) throw e
    }
    if (user) {
      qc.setQueryData<ChatSessionSummary[]>(chatKeys.sessions, (old) => old?.filter((s) => s.id !== id))
      void qc.invalidateQueries({ queryKey: chatKeys.sessions })
    } else {
      setGuest(removeGuestSession(id))
    }
    if (id === sessionId) openSession(null)
  }

  const empty = chat.messages.length === 0 && chat.history === 'idle'
  const lastIndex = chat.messages.length - 1

  return (
    <div className="container-page py-6">
      <h1 className="sr-only">{t.pageTitle}</h1>
      <div className="flex flex-col gap-4 lg:flex-row lg:gap-6">
        <div className="flex gap-2 lg:hidden">
          <button type="button" onClick={() => openSession(null)}
            className="flex-1 rounded-full bg-primary px-4 py-2.5 text-sm font-semibold text-primary-foreground shadow-btn">
            {t.newChat}
          </button>
          <button type="button" onClick={() => setShowHistory((v) => !v)} aria-expanded={showHistory} aria-controls="chat-history"
            className="rounded-full border px-4 py-2.5 text-sm font-medium">
            {t.showHistory}{sessions.length > 0 ? ` (${sessions.length})` : ''}
          </button>
        </div>

        <div id="chat-history" className={`${showHistory ? 'flex' : 'hidden'} lg:flex lg:w-72 lg:shrink-0`}>
          <ChatSidebar
            className="flex max-h-80 w-full lg:sticky lg:top-24 lg:h-[calc(100dvh-8rem)] lg:max-h-[56rem] lg:min-h-[30rem]"
            sessions={sessions} status={sidebarStatus} activeId={sessionId}
            onNew={() => openSession(null)} onSelect={(id) => openSession(id)}
            onRename={rename} onDelete={remove}
            onRetry={() => void serverSessions.refetch()} />
        </div>

        <section aria-label={t.assistantName}
          className="flex h-[calc(100dvh-10rem)] min-h-[30rem] min-w-0 flex-1 flex-col overflow-hidden rounded-card border bg-background shadow-soft lg:h-[calc(100dvh-8rem)] lg:max-h-[56rem]">
          <header className="flex items-center gap-3 border-b px-4 py-3">
            <span className="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-gradient-ocean" aria-hidden>
              <img src={bot20} alt="" className="h-5 w-5" />
            </span>
            <div className="min-w-0 flex-1">
              <h2 className="truncate text-base leading-6 font-semibold">{activeTitle}</h2>
              <p className="flex flex-wrap items-center gap-1 text-xs leading-4">
                <span className={`whitespace-nowrap ${online ? 'text-turquoise' : 'text-muted-foreground'}`}>● {online ? t.online : t.offline} ·</span>
                <span className="rounded-full bg-accent px-1.5 py-0.5 text-[10px] leading-[13px] font-semibold whitespace-nowrap text-accent-foreground">{t.demo}</span>
              </p>
            </div>
            {q && (
              // Màn hẹp chỉ hiện "x/N" để tiêu đề còn chỗ; trình đọc màn hình luôn đọc câu đầy đủ
              <span className={`shrink-0 rounded-full border px-3 py-1 text-xs leading-4 ${limited ? 'border-destructive/40 text-destructive' : 'text-muted-foreground'}`}>
                <span aria-hidden className="sm:hidden">{Math.min(q.used, q.limit)}/{q.limit}</span>
                <span className="sr-only sm:not-sr-only">{t.quota(Math.min(q.used, q.limit), q.limit)}</span>
              </span>
            )}
          </header>

          {expired && !user && (
            <p role="alert" className="border-b bg-destructive/5 px-4 py-2.5 text-sm leading-5 text-destructive">
              {t.sessionExpired}{' '}
              <Link to="/login" state={{ from: loginReturn(sessionId, draft) }} className="font-semibold underline">{t.loginAgain}</Link>
            </p>
          )}
          {!online && (
            <p role="status" className="border-b bg-sunset/10 px-4 py-2.5 text-sm leading-5">🛠️ {t.maintenance}</p>
          )}
          {online && limited && (
            <p role="status" className="border-b bg-destructive/5 px-4 py-2.5 text-sm leading-5 text-destructive">
              {t.limitReached(q?.resetAt ? formatClock(q.resetAt) || null : null)}{' '}
              <Link to="/pricing" className="font-semibold underline">{t.seePlans}</Link>
            </p>
          )}

          <div ref={scroller} className="min-h-0 flex-1 overflow-y-auto p-4 sm:p-6"
            onScroll={(e) => {
              const el = e.currentTarget
              stick.current = el.scrollHeight - el.scrollTop - el.clientHeight < STICK_PX
            }}>
            {chat.history === 'loading' && <p className="py-10 text-center text-sm text-muted-foreground">{t.loadingHistory}</p>}
            {chat.history === 'not_found' && (
              <div className="py-10 text-center text-sm text-muted-foreground">
                <p>{t.notFound}</p>
                <button type="button" onClick={() => openSession(null)} className="mt-3 font-semibold text-primary underline">{t.newChat}</button>
              </div>
            )}
            {chat.history === 'error' && (
              <div className="py-10 text-center text-sm text-muted-foreground">
                <p>{t.historyLoadFailed}</p>
                <button type="button" onClick={chat.retryHistory} className="mt-3 font-semibold text-primary underline">{t.retry}</button>
              </div>
            )}
            {empty && <EmptyState disabled={disabled} onPick={send} />}
            {chat.history === 'idle' && chat.messages.length > 0 && (
              <ol className="space-y-5" aria-label={t.history}>
                {chat.messages.map((m, i) => (
                  <li key={m.key}>
                    {m.role === 'user'
                      ? <UserBubble m={m} />
                      : <AssistantBubble m={m}
                          canRegenerate={i === lastIndex && !chat.busy && online && !limited}
                          onRegenerate={() => {
                            stick.current = true
                            chat.regenerate()
                          }} />}
                  </li>
                ))}
              </ol>
            )}
          </div>
          <p className="sr-only" aria-live="polite">{announce}</p>

          <Composer inputRef={inputRef} value={draft} onChange={setDraft} onSend={() => send(draft)} onStop={chat.stop}
            busy={chat.busy} disabled={disabled} placeholder={placeholder} />
        </section>
      </div>
    </div>
  )
}

/** Đường quay về sau khi đăng nhập lại: giữ phiên đang mở và câu hỏi chưa gửi (`?q=` được điền vào ô nhập rồi xoá khỏi URL). */
function loginReturn(sessionId: string | null, draft: string): string {
  const p = new URLSearchParams()
  if (sessionId) p.set('s', sessionId)
  if (draft.trim()) p.set('q', draft.slice(0, 500))
  const qs = p.toString()
  return qs ? `/chat?${qs}` : '/chat'
}

function EmptyState({ disabled, onPick }: { disabled: boolean; onPick: (q: string) => void }) {
  return (
    <div className="flex min-h-full flex-col items-center justify-center pb-5 text-center">
      <span className="grid h-16 w-16 place-items-center rounded-card bg-gradient-ocean shadow-float" aria-hidden>
        <img src={bot32} alt="" className="h-8 w-8" />
      </span>
      <p className="pt-5 text-xl leading-8 font-bold sm:text-2xl">{t.greeting}</p>
      <p className="pt-2 text-sm leading-5 text-muted-foreground">{t.greetingSub}</p>
      <ul className="flex max-w-lg flex-wrap justify-center gap-2 pt-6">
        {t.suggestions.map((s) => (
          <li key={s}>
            <button type="button" disabled={disabled} onClick={() => onPick(s)}
              className="rounded-full border bg-background px-4 py-2 text-sm leading-5 hover:border-primary hover:text-primary disabled:cursor-not-allowed disabled:opacity-50">
              {s}
            </button>
          </li>
        ))}
      </ul>
    </div>
  )
}
