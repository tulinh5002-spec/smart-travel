import { useEffect, useRef, useState, type FormEvent, type ReactNode } from 'react'
import { Link, useBlocker, useNavigate, useParams } from 'react-router-dom'
import checkIcon from '@/assets/figma/icons/check-white.svg'
import chevronLeft from '@/assets/figma/icons/chevron-left-page.svg'
import { Modal } from '@/components/Modal'
import {
  useDeleteItinerary, useDuplicateItinerary, useItinerary, useRecompute, useRenameItinerary, useShareItinerary,
  useUpdateItinerary,
} from '@/features/itinerary/api'
import type { ItineraryEditor } from '@/features/itinerary/components/EditControls'
import { ItineraryView } from '@/features/itinerary/components/ItineraryView'
import { loadDraft, saveDraft, type Draft } from '@/features/itinerary/draft'
import { useAuth } from '@/features/auth/AuthContext'
import { addPlace, moveItem, moveTo, regenerateDay, removeItem, visitPlaceIds } from '@/features/itinerary/edit'
import { formatUpdated, shareUrl, toRecomputeBody } from '@/features/itinerary/itinerary'
import { useGenerateTrip } from '@/features/planner/api'
import { ApiError } from '@/shared/api/client'
import type { Itinerary, RecomputeBody, TripPlan } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.itinerary
const a = vi.itinerary.actions
const btn = 'inline-flex items-center justify-center rounded-full px-6 py-3 font-semibold transition disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'
const navyBtn = `${btn} border border-cloud/30 px-5 py-2.5 text-sm text-cloud hover:bg-cloud/10`
const field = 'w-full rounded-xl border bg-background px-3 py-2 focus-visible:outline-2 focus-visible:outline-ring'

/** Lỗi BE có câu tiếng Việt cho người dùng (4xx trừ 401/403/404) thì hiện câu đó, còn lại câu chung. */
function errorText(err: unknown, fallback: string): string {
  if (err instanceof ApiError) {
    const { status, detail } = err.problem
    if (status >= 400 && status < 500 && ![401, 403, 404].includes(status) && detail) return detail
  }
  return fallback
}

const isConflict = (err: unknown) => err instanceof ApiError && err.problem.status === 409 && err.problem.code === 'VERSION_CONFLICT'

/** /itineraries/:id (Figma 06b, PRD US4.4–4.7). */
export function ItineraryPage() {
  const { id: rawId } = useParams()
  const id = /^[1-9]\d{0,14}$/.test(rawId ?? '') ? Number(rawId) : NaN
  const query = useItinerary(id)
  const notFound = Number.isNaN(id) || (query.error instanceof ApiError && query.error.problem.status === 404)

  if (notFound) {
    return (
      <div className="container-page py-16 text-center">
        <h1 className="text-2xl font-bold">{t.notFound}</h1>
        <p className="mt-2 text-muted-foreground">{t.notFoundBody}</p>
        <Link to="/trips" className={`${btn} mt-6 bg-primary text-primary-foreground shadow-btn hover:brightness-110`}>{t.backToTrips}</Link>
      </div>
    )
  }
  if (query.isError && !query.data) {
    return (
      <div role="alert" className="container-page py-16 text-center">
        <p>{t.loadFailed}</p>
        <button type="button" onClick={() => void query.refetch()} className={`${btn} mt-4 border hover:bg-muted`}>{t.retry}</button>
      </div>
    )
  }
  if (!query.data) {
    return (
      <div aria-busy="true" className="container-page pt-10 pb-20">
        <span className="sr-only">{t.loading}</span>
        <div className="h-56 animate-pulse rounded-card bg-muted motion-reduce:animate-none" />
        <div className="mt-8 h-96 animate-pulse rounded-card bg-muted motion-reduce:animate-none" />
      </div>
    )
  }
  // key theo id: sang lộ trình khác (vd sau Nhân bản) thì bỏ bản nháp của lộ trình cũ
  return <SavedItinerary key={query.data.id} itinerary={query.data} reload={() => void query.refetch()} />
}

type Notice = { kind: 'ok' | 'error' | 'conflict'; text: string }

function SavedItinerary({ itinerary: it, reload }: { itinerary: Itinerary; reload: () => void }) {
  const navigate = useNavigate()
  // Bản đang sửa (đã qua recompute) — null = chưa sửa gì, hiện bản đã lưu. `baseVersion` = version của bản đã lưu
  // lúc bắt đầu sửa: PUT gửi số này chứ không phải version trong cache (cache có thể được tải lại khi quay về tab,
  // lúc đó gửi version mới sẽ ghi đè thay đổi ở nơi khác mà không có 409)
  // Khôi phục nháp còn trong sessionStorage (vd hết phiên → đăng nhập lại, F5)
  const { user } = useAuth()
  const userId = user?.id ?? null
  const [draft, setDraft] = useState<Draft | null>(() => loadDraft(userId, it.id))
  const [notice, setNotice] = useState<Notice | null>(() => (draft ? { kind: 'ok', text: a.draftRestored } : null))
  useEffect(() => saveDraft(userId, it.id, draft), [userId, it.id, draft])
  // Số thứ tự của bản nháp: tăng khi Huỷ / Tải lại / lưu xong. Kết quả recompute / generate về sau khi số đã đổi thì
  // bỏ, không để nháp cũ (version cũ) đè lên bản vừa tải hoặc vừa lưu
  const generation = useRef(0)
  const resetDraft = () => {
    generation.current += 1
    setDraft(null)
  }
  const [dialog, setDialog] = useState<'rename' | 'share' | 'delete' | null>(null)
  const leaving = useRef(false)
  const recompute = useRecompute()
  const generate = useGenerateTrip()
  const update = useUpdateItinerary(it.id)
  const duplicate = useDuplicateItinerary()
  const plan: TripPlan = draft?.plan ?? it
  const dirty = draft !== null

  // Rời trang khi còn thay đổi chưa lưu: hỏi lại (trong app) và cảnh báo của trình duyệt (tải lại / đóng tab)
  const blocker = useBlocker(({ currentLocation, nextLocation }) =>
    dirty && !leaving.current && currentLocation.pathname !== nextLocation.pathname)
  useEffect(() => {
    if (blocker.state !== 'blocked') return
    if (window.confirm(a.leaveConfirm)) {
      saveDraft(userId, it.id, null)
      blocker.proceed()
    } else blocker.reset()
  }, [blocker, userId, it.id])
  useEffect(() => {
    if (!dirty) return
    const warn = (e: BeforeUnloadEvent) => e.preventDefault()
    window.addEventListener('beforeunload', warn)
    return () => window.removeEventListener('beforeunload', warn)
  }, [dirty])

  const busy = recompute.isPending || generate.isPending || update.isPending
  const apply = (body: RecomputeBody | null, failText: string = t.edit.recomputeFailed) => {
    if (!body) return
    const baseVersion = draft?.baseVersion ?? it.version
    const gen = generation.current
    recompute.mutate(body, {
      onSuccess: (next) => {
        if (gen !== generation.current) return
        setDraft({ plan: next, baseVersion })
        setNotice(null)
      },
      onError: (err) => { if (gen === generation.current) setNotice({ kind: 'error', text: errorText(err, failText) }) },
    })
  }

  const editor: ItineraryEditor = {
    busy,
    taken: visitPlaceIds(plan),
    onMove: (d, i, dir) => apply(moveItem(plan, d, i, dir)),
    onRemove: (d, i) => apply(removeItem(plan, d, i)),
    onMoveTo: (from, to) => apply(moveTo(plan, from, to)),
    onAdd: (d, slot, place) => apply(addPlace(plan, d, slot, place)),
    // Tạo lại ngày = sinh lại lộ trình từ cùng yêu cầu rồi thay riêng ngày đó (chỉ lộ trình AI)
    onRegenerate: it.mode === 'AI' ? (d) => {
      const gen = generation.current
      generate.mutate(plan.request, {
        onSuccess: (fresh) => { if (gen === generation.current) apply(regenerateDay(plan, d, fresh), t.edit.regenerateFailed) },
        onError: (err) => { if (gen === generation.current) setNotice({ kind: 'error', text: errorText(err, t.edit.regenerateFailed) }) },
      })
    } : undefined,
  }

  const save = () => {
    if (!draft) return
    const gen = generation.current
    update.mutate({ title: it.title, plan: toRecomputeBody(draft.plan), version: draft.baseVersion }, {
      onSuccess: () => { resetDraft(); setNotice({ kind: 'ok', text: a.savedOk }) },
      // Đã Huỷ / Tải lại trong lúc chờ: lỗi của lần lưu này không còn đúng với bản đang hiện
      onError: (err) => {
        if (gen !== generation.current) return
        setNotice(isConflict(err)
          ? { kind: 'conflict', text: a.conflict }
          : { kind: 'error', text: errorText(err, a.saveFailed) })
      },
    })
  }
  const discard = () => { resetDraft(); setNotice(null) }
  const reloadLatest = () => { resetDraft(); setNotice(null); reload() }
  const onDuplicate = () => duplicate.mutate(it.id, {
    onSuccess: (copy) => navigate(`/itineraries/${copy.id}`),
    onError: (err) => setNotice({ kind: 'error', text: errorText(err, a.failed) }),
  })

  const alert = notice && (
    <div role={notice.kind === 'ok' ? 'status' : 'alert'}
      className={`mt-5 flex flex-wrap items-center gap-3 rounded-2xl px-4 py-3 text-sm ${notice.kind === 'ok' ? 'bg-turquoise/20' : 'bg-sunset/20'}`}>
      <span>{notice.text}</span>
      {notice.kind === 'conflict' && (
        <button type="button" onClick={reloadLatest} className={`${navyBtn} py-1.5`}>{a.reload}</button>
      )}
    </div>
  )

  const actions = (
    <>
      {dirty && (
        <>
          <button type="button" onClick={save} disabled={busy}
            className={`${btn} bg-sunset px-5 py-2.5 text-sm text-white shadow-btn hover:brightness-110`}>
            {update.isPending ? a.savingChanges : a.saveChanges}
          </button>
          <button type="button" onClick={discard} disabled={busy} className={navyBtn}>{a.discard}</button>
        </>
      )}
      {/* Khoá khi đang tính lại: kết quả recompute về sau sẽ gán version cũ cho nháp → lưu bị 409 oan */}
      <button type="button" onClick={() => setDialog('rename')} disabled={busy} className={navyBtn}>{a.rename}</button>
      <button type="button" onClick={onDuplicate} disabled={duplicate.isPending} className={navyBtn}>
        {duplicate.isPending ? a.duplicating : a.duplicate}
      </button>
      <button type="button" onClick={() => setDialog('share')} className={navyBtn}>{it.shareToken ? a.shared : a.share}</button>
      <button type="button" onClick={() => window.print()} className={navyBtn}>{a.print}</button>
      <button type="button" onClick={() => setDialog('delete')} className={`${navyBtn} hover:bg-sunset/30`}>{a.delete}</button>
    </>
  )

  return (
    <>
      <div className="container-page flex flex-wrap items-center justify-between gap-2 pt-8 print:hidden">
        <Link to="/trips" className="inline-flex items-center gap-1 text-sm font-semibold text-primary hover:underline">
          <img src={chevronLeft} alt="" className="size-4" />
          {t.backToTrips}
        </Link>
        <p className="text-xs text-muted-foreground">{t.createdBy(it.mode, new Date(it.createdAt).toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' }))}</p>
      </div>
      <ItineraryView
        plan={plan}
        title={it.title}
        editor={editor}
        alert={(
          <>
            {busy && !update.isPending && <p role="status" className="mt-5 text-sm opacity-80">{t.edit.recomputing}</p>}
            {alert}
          </>
        )}
        actions={actions}
        badge={(
          <span className="inline-flex items-center gap-1 rounded-full bg-cloud/15 px-2.5 py-1 text-xs font-medium print:hidden">
            {dirty ? a.unsaved : (
              <>
                <img src={checkIcon} alt="" className="size-3" />
                {t.saved(formatUpdated(it.updatedAt))}
              </>
            )}
          </span>
        )}
      />
      {dialog === 'rename' && (
        <RenameDialog itinerary={it} onClose={() => setDialog(null)}
          onConflict={() => setNotice({ kind: 'conflict', text: a.conflict })}
          // Đổi tên ngay trên bản mà nháp dựa vào: nháp vẫn dựa trên bản mới (chỉ khác tên)
          onRenamed={(from, to) => setDraft((d) => (d && d.baseVersion === from ? { ...d, baseVersion: to } : d))} />
      )}
      {dialog === 'share' && <ShareDialog itinerary={it} onClose={() => setDialog(null)} />}
      {dialog === 'delete' && (
        <DeleteDialog itinerary={it} onClose={() => setDialog(null)} onDeleted={() => {
          leaving.current = true
          saveDraft(userId, it.id, null)
          navigate('/trips', { replace: true })
        }} />
      )}
    </>
  )
}

function Field({ children }: { children: ReactNode }) {
  return <div className="space-y-1">{children}</div>
}

function RenameDialog({ itinerary: it, onClose, onConflict, onRenamed }: {
  itinerary: Itinerary
  onClose: () => void
  onConflict: () => void
  onRenamed: (fromVersion: number, toVersion: number) => void
}) {
  const rename = useRenameItinerary(it.id)
  const [title, setTitle] = useState(it.title)
  const [error, setError] = useState<string | null>(null)
  // Đang đổi tên thì không cho đóng: đóng giữa chừng thì callback onSuccess không chạy → nháp giữ version cũ → 409 oan
  const close = () => { if (!rename.isPending) onClose() }
  const submit = (e: FormEvent) => {
    e.preventDefault()
    const clean = title.trim()
    if (!clean) return setError(a.titleRequired)
    if (clean.length > 100) return setError(a.titleTooLong)
    const from = it.version
    rename.mutate({ title: clean, version: from }, {
      onSuccess: (saved) => {
        onRenamed(from, saved.version)
        onClose()
      },
      onError: (err) => {
        if (isConflict(err)) {
          onClose()
          onConflict()
        } else setError(errorText(err, a.failed))
      },
    })
  }
  return (
    <Modal title={a.renameTitle} onClose={close} initialFocus="input">
      <form onSubmit={submit} noValidate>
        <Field>
          <label htmlFor="rename-title" className="text-sm font-medium">{a.titleLabel}</label>
          <input id="rename-title" className={field} value={title} maxLength={120}
            aria-invalid={error ? true : undefined} aria-describedby={error ? 'rename-error' : undefined}
            onChange={(e) => { setTitle(e.target.value); setError(null) }} />
          {error && <p id="rename-error" className="text-sm text-destructive">{error}</p>}
        </Field>
        <div className="mt-5 flex justify-end gap-2">
          <button type="button" onClick={close} disabled={rename.isPending} className={`${btn} border px-5 py-2.5 text-sm hover:bg-muted`}>{t.edit.cancel}</button>
          <button type="submit" disabled={rename.isPending} className={`${btn} bg-primary px-5 py-2.5 text-sm text-primary-foreground`}>{a.saveName}</button>
        </div>
      </form>
    </Modal>
  )
}

function ShareDialog({ itinerary: it, onClose }: { itinerary: Itinerary; onClose: () => void }) {
  const share = useShareItinerary(it.id)
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState<string | null>(null)
  // Bật / tắt xong thì nút vừa bấm biến mất: đưa focus vào ô link (bật) hoặc nút "Bật chia sẻ" (tắt), không để rơi ra
  // ngoài hộp thoại
  const linkRef = useRef<HTMLInputElement>(null)
  const enableRef = useRef<HTMLButtonElement>(null)
  const refocus = useRef(false)
  const toggle = (on: boolean) => {
    setError(null)
    setCopied(false)
    refocus.current = true
    share.mutate(on, {
      onError: (err) => {
        refocus.current = false
        setError(errorText(err, a.failed))
      },
    })
  }
  const link = it.shareToken ? shareUrl(it.shareToken) : null
  useEffect(() => {
    if (!refocus.current) return
    refocus.current = false
    ;(link ? linkRef.current : enableRef.current)?.focus()
  }, [link])
  const copy = async () => {
    if (!link) return
    try {
      await navigator.clipboard.writeText(link)
      setCopied(true)
    } catch {
      setError(a.failed)
    }
  }
  return (
    <Modal title={a.shareTitle} onClose={onClose}>
      <p className="text-sm text-muted-foreground">{link ? a.shareOn : a.shareOff}</p>
      {link && (
        <Field>
          <label htmlFor="share-link" className="mt-4 block text-sm font-medium">{a.linkLabel}</label>
          <input id="share-link" ref={linkRef} className={field} value={link} readOnly onFocus={(e) => e.currentTarget.select()} />
        </Field>
      )}
      <div aria-live="polite" className="mt-2 min-h-5 text-sm">
        {copied && <span className="text-turquoise">{a.copied}</span>}
        {error && <span role="alert" className="text-destructive">{error}</span>}
      </div>
      <div className="mt-4 flex flex-wrap justify-end gap-2">
        {link ? (
          <>
            <button type="button" onClick={() => toggle(false)} disabled={share.isPending} className={`${btn} border px-5 py-2.5 text-sm hover:bg-muted`}>{a.disableShare}</button>
            <button type="button" onClick={() => void copy()} className={`${btn} bg-primary px-5 py-2.5 text-sm text-primary-foreground`}>{a.copyLink}</button>
          </>
        ) : (
          <button type="button" ref={enableRef} onClick={() => toggle(true)} disabled={share.isPending} className={`${btn} bg-primary px-5 py-2.5 text-sm text-primary-foreground`}>{a.enableShare}</button>
        )}
        <button type="button" onClick={onClose} className={`${btn} border px-5 py-2.5 text-sm hover:bg-muted`}>{a.close}</button>
      </div>
    </Modal>
  )
}

function DeleteDialog({ itinerary: it, onClose, onDeleted }: { itinerary: Itinerary; onClose: () => void; onDeleted: () => void }) {
  const del = useDeleteItinerary()
  const [error, setError] = useState<string | null>(null)
  // Đang xoá thì không cho đóng (Esc / nền / Huỷ): đóng giữa chừng thì xoá xong không chuyển về /trips
  const close = () => { if (!del.isPending) onClose() }
  return (
    <Modal title={a.deleteTitle} onClose={close} initialFocus="[data-cancel]">
      <p className="text-sm">{a.deleteBody(it.title)}</p>
      {error && <p role="alert" className="mt-3 text-sm text-destructive">{error}</p>}
      <div className="mt-5 flex justify-end gap-2">
        <button type="button" data-cancel onClick={close} disabled={del.isPending} className={`${btn} border px-5 py-2.5 text-sm hover:bg-muted`}>{t.edit.cancel}</button>
        <button type="button" disabled={del.isPending}
          onClick={() => del.mutate(it.id, { onSuccess: onDeleted, onError: (err) => setError(errorText(err, a.failed)) })}
          className={`${btn} bg-destructive px-5 py-2.5 text-sm text-white`}>
          {del.isPending ? a.deleting : a.deleteConfirm}
        </button>
      </div>
    </Modal>
  )
}
