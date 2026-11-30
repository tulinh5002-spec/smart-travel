import { useState } from 'react'
import messagePlus from '@/assets/figma/icons/message-plus.svg'
import { Modal } from '@/components/Modal'
import type { ChatSessionSummary } from '@/features/chat/api'
import { MAX_TITLE_LENGTH } from '@/features/chat/guestSessions'
import { vi } from '@/shared/i18n/vi'

const t = vi.chat

const titleOf = (s: ChatSessionSummary) => s.title?.trim() || t.untitled

/** Cột trái Figma 04a–04c: tạo mới, chọn, đổi tên, xoá phiên. */
export function ChatSidebar({ sessions, status, activeId, onNew, onSelect, onRename, onDelete, onRetry, className }: {
  sessions: ChatSessionSummary[]
  status: 'ready' | 'loading' | 'error'
  activeId: string | null
  onNew: () => void
  onSelect: (id: string) => void
  onRename: (id: string, title: string) => Promise<void>
  onDelete: (id: string) => Promise<void>
  onRetry: () => void
  className?: string
}) {
  const [renaming, setRenaming] = useState<ChatSessionSummary | null>(null)
  const [deleting, setDeleting] = useState<ChatSessionSummary | null>(null)

  return (
    <aside aria-label={t.history} className={`flex-col rounded-card border bg-background p-4 shadow-btn ${className ?? ''}`}>
      <button type="button" onClick={onNew}
        className="hidden w-full items-center justify-center gap-2 rounded-full bg-primary px-4 py-2.5 text-sm leading-5 font-semibold text-primary-foreground shadow-btn hover:brightness-95 lg:flex">
        <img src={messagePlus} alt="" aria-hidden className="h-4 w-4" />
        {t.newChat}
      </button>
      {/* Màn hẹp: nút "Cuộc trò chuyện mới" nằm trên trang (ChatPage), không lặp ở đây */}
      <h2 className="eyebrow lg:pt-6">{t.history}</h2>
      <div className="min-h-0 flex-1 overflow-y-auto pt-3">
        {status === 'loading' && <p className="px-3 py-2 text-sm text-muted-foreground">{vi.trips.loading}</p>}
        {status === 'error' && (
          <p className="px-3 py-2 text-sm text-muted-foreground">
            {t.historyFailed}{' '}
            <button type="button" onClick={onRetry} className="font-semibold text-primary underline">{t.retry}</button>
          </p>
        )}
        {status === 'ready' && sessions.length === 0 && (
          <p className="px-3 py-6 text-center text-sm text-muted-foreground">{t.noHistory}</p>
        )}
        {status === 'ready' && sessions.length > 0 && (
          <ul className="space-y-1">
            {sessions.map((s) => {
              const active = s.id === activeId
              const title = titleOf(s)
              return (
                <li key={s.id}
                  className={`group flex items-center rounded-[20px] ${active ? 'bg-primary/10' : 'hover:bg-muted'}`}>
                  <button type="button" onClick={() => onSelect(s.id)} aria-current={active ? 'page' : undefined}
                    className={`min-w-0 flex-1 truncate px-3 py-2.5 text-left text-sm leading-5 ${active ? 'font-medium text-primary' : ''}`}>
                    {title}
                  </button>
                  <span role="group" aria-label={t.sessionActions(title)}
                    className={`flex shrink-0 items-center pr-1 ${active ? '' : 'opacity-0 group-focus-within:opacity-100 group-hover:opacity-100'}`}>
                    <button type="button" onClick={() => setRenaming(s)} title={t.rename} aria-label={`${t.rename}: ${title}`}
                      className="grid h-7 w-7 place-items-center rounded-full text-sm leading-none text-muted-foreground hover:bg-background hover:text-primary">
                      <span aria-hidden>✎</span>
                    </button>
                    <button type="button" onClick={() => setDeleting(s)} title={t.remove} aria-label={`${t.remove}: ${title}`}
                      className="grid h-7 w-7 place-items-center rounded-full text-base leading-none text-muted-foreground hover:bg-background hover:text-destructive">
                      <span aria-hidden>×</span>
                    </button>
                  </span>
                </li>
              )
            })}
          </ul>
        )}
      </div>

      {renaming && (
        <RenameDialog session={renaming} onClose={() => setRenaming(null)}
          onSubmit={async (title) => {
            await onRename(renaming.id, title)
            setRenaming(null)
          }} />
      )}
      {deleting && (
        <DeleteDialog session={deleting} onClose={() => setDeleting(null)}
          onConfirm={async () => {
            await onDelete(deleting.id)
            setDeleting(null)
          }} />
      )}
    </aside>
  )
}

function RenameDialog({ session, onClose, onSubmit }: {
  session: ChatSessionSummary
  onClose: () => void
  onSubmit: (title: string) => Promise<void>
}) {
  const [value, setValue] = useState(titleOf(session))
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const trimmed = value.trim()
  const valid = trimmed.length > 0 && [...trimmed].length <= MAX_TITLE_LENGTH
  return (
    <Modal title={t.renameTitle} onClose={() => { if (!busy) onClose() }} initialFocus="input">
      <form onSubmit={async (e) => {
        e.preventDefault()
        if (!valid || busy) return
        setBusy(true)
        setError(null)
        try {
          await onSubmit(trimmed)
        } catch {
          setError(t.actionFailed)
          setBusy(false)
        }
      }}>
        <label className="block text-sm font-medium">
          {t.renameLabel}
          <input value={value} onChange={(e) => setValue(e.target.value)} maxLength={MAX_TITLE_LENGTH * 2} required
            className="mt-1 w-full rounded-field border px-3 py-2 text-sm outline-none focus:border-primary focus:ring-2 focus:ring-ring/20" />
        </label>
        {error && <p role="alert" className="mt-2 text-sm text-destructive">{error}</p>}
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" onClick={onClose} disabled={busy} className="rounded-full border px-4 py-2 text-sm font-medium disabled:opacity-50">{t.cancel}</button>
          <button type="submit" disabled={!valid || busy}
            className="rounded-full bg-primary px-4 py-2 text-sm font-semibold text-primary-foreground disabled:opacity-50">
            {busy ? t.saving : t.save}
          </button>
        </div>
      </form>
    </Modal>
  )
}

function DeleteDialog({ session, onClose, onConfirm }: {
  session: ChatSessionSummary
  onClose: () => void
  onConfirm: () => Promise<void>
}) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)
  return (
    <Modal title={t.removeTitle} onClose={() => { if (!busy) onClose() }}>
      <p className="text-sm text-muted-foreground">{t.removeBody(titleOf(session))}</p>
      {error && <p role="alert" className="mt-2 text-sm text-destructive">{error}</p>}
      <div className="mt-5 flex justify-end gap-2">
        <button type="button" onClick={onClose} disabled={busy} className="rounded-full border px-4 py-2 text-sm font-medium disabled:opacity-50">{t.cancel}</button>
        <button type="button" disabled={busy}
          onClick={async () => {
            setBusy(true)
            setError(null)
            try {
              await onConfirm()
            } catch {
              setError(t.actionFailed)
              setBusy(false)
            }
          }}
          className="rounded-full bg-destructive px-4 py-2 text-sm font-semibold text-white disabled:opacity-50">
          {busy ? t.removing : t.remove}
        </button>
      </div>
    </Modal>
  )
}
