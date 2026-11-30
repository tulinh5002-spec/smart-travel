import { useRef, useState } from 'react'
import { Link, useLocation } from 'react-router-dom'
import { useAuth } from '@/features/auth/AuthContext'
import { Pagination } from '@/features/places/components/Pagination'
import { REVIEW_PAGE_SIZE, useDeleteReview, useReportReview, useReviews } from '@/features/reviews/api'
import { isEdited, relativeTime } from '@/features/reviews/format'
import { ReviewForm } from '@/features/reviews/components/ReviewForm'
import { Stars } from '@/features/reviews/components/Stars'
import { ApiError } from '@/shared/api/client'
import type { PlaceDetail, Review, ReviewSort } from '@/shared/api/types'
import { formatRating } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.reviews
const SORTS: ReviewSort[] = ['new', 'high', 'low']
const ghost = 'rounded-full px-3 py-1 text-xs font-semibold text-muted-foreground transition hover:bg-muted hover:text-foreground'

function ReviewItem({ review, placeId, slug, onEdit, loginState }: {
  review: Review
  placeId: number
  slug: string
  onEdit: () => void
  loginState: { from: string }
}) {
  const { user } = useAuth()
  const del = useDeleteReview(placeId, slug)
  const report = useReportReview(placeId, slug)
  const [reported, setReported] = useState(false)
  const [error, setError] = useState<string | null>(null)

  function onDelete() {
    if (!window.confirm(t.confirmDelete)) return
    setError(null)
    del.mutate(review.id, {
      // REVIEW_HIDDEN: review đang bị ẩn chờ admin, chưa xoá được
      onError: (e) => setError(e instanceof ApiError && e.problem.code === 'REVIEW_HIDDEN' ? t.hiddenNoDelete : t.actionError),
    })
  }

  function onReport() {
    if (!window.confirm(t.confirmReport)) return
    setError(null)
    report.mutate(review.id, {
      onSuccess: () => setReported(true),
      onError: (e) => {
        // Đã báo cáo trước đó (tab khác) hoặc review vừa bị ẩn: coi như xong
        if (e instanceof ApiError && (e.problem.code === 'ALREADY_REPORTED' || e.problem.status === 404)) setReported(true)
        else setError(t.actionError)
      },
    })
  }

  return (
    <li className={`py-5 first:pt-0 ${review.mine ? 'rounded-3xl bg-ocean-soft px-5 first:pt-5' : ''}`}>
      <div className="flex flex-wrap items-center gap-x-3 gap-y-1 text-sm">
        <Stars value={review.rating} />
        <span className="font-semibold">{review.author.displayName}</span>
        <span className="text-muted-foreground">
          <time dateTime={review.createdAt}>{relativeTime(review.createdAt)}</time>
          {isEdited(review.createdAt, review.updatedAt) && ` · ${t.edited}`}
        </span>
        {review.mine && <span className="rounded-full bg-primary px-2 py-0.5 text-xs font-semibold text-primary-foreground">{t.yours}</span>}
      </div>
      {/* Text thuần (PRD US3.3): React tự escape, giữ xuống dòng */}
      <p className="mt-2 text-base leading-6 break-words whitespace-pre-line">{review.content}</p>
      <div className="mt-2 flex justify-end gap-1">
        {review.mine ? (
          <>
            <button type="button" onClick={onEdit} className={ghost}>{t.edit}</button>
            <button type="button" onClick={onDelete} disabled={del.isPending} className={ghost}>{t.delete}</button>
          </>
        ) : reported ? (
          <span role="status" className="px-3 py-1 text-xs text-muted-foreground">{t.reported}</span>
        ) : user ? (
          <button type="button" onClick={onReport} disabled={report.isPending} className={ghost}>{t.report}</button>
        ) : (
          <Link to="/login" state={loginState} className={ghost}>{t.report}</Link>
        )}
      </div>
      {error && <p role="alert" className="text-right text-xs text-destructive">{error}</p>}
    </li>
  )
}

/** Khối review dưới trang chi tiết (wireframe PRD; US3.1–3.3). */
export function ReviewSection({ place }: { place: PlaceDetail }) {
  const { user } = useAuth()
  const location = useLocation()
  const [sort, setSort] = useState<ReviewSort>('new')
  const [page, setPage] = useState(1)
  const [editing, setEditing] = useState(false)
  const sectionRef = useRef<HTMLElement>(null)
  const { data, isPending, isError, isPlaceholderData, refetch } = useReviews(place.id, sort, page - 1)
  // Review của mình luôn đứng đầu trang 0 (BE), nên chỉ cần trang 0 để biết đã viết chưa
  const { data: first } = useReviews(place.id, sort, 0)
  const mine = user ? (first?.items.find((r) => r.mine) ?? null) : null
  const loginState = { from: location.pathname + location.search }
  const totalPages = data ? Math.ceil(data.total / REVIEW_PAGE_SIZE) : 0

  // Trang hiện tại rỗng sau khi tải lại (review cuối của trang bị xoá/ẩn do báo cáo, ở tab này hay người khác):
  // lùi về trang cuối còn dữ liệu. Đặt state ngay lúc render (mẫu "điều chỉnh state theo dữ liệu" của React):
  // trang luôn giảm và dữ liệu giữ chỗ (`isPlaceholderData`) không kích hoạt lại, nên không lặp.
  if (data && !isPlaceholderData && page > 1 && data.items.length === 0) {
    setPage(Math.max(1, Math.min(page - 1, totalPages)))
  }
  const rating = formatRating(place.avgRating, place.reviewCount)

  function changePage(p: number) {
    setPage(p)
    sectionRef.current?.scrollIntoView({ block: 'start' })
  }

  function done() {
    setEditing(false)
    setPage(1)
  }

  return (
    <section ref={sectionRef} aria-labelledby="reviews-title" className="mt-16 scroll-mt-24">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <h2 id="reviews-title" className="flex flex-wrap items-baseline gap-x-3 text-2xl leading-8 font-bold">
          {t.title}
          {rating && (
            <span className="flex items-center gap-1 text-base font-semibold">
              <Stars value={Math.round(place.avgRating)} decorative />
              {rating} <span className="font-normal text-muted-foreground">{t.count(place.reviewCount)}</span>
            </span>
          )}
        </h2>
        <div className="flex flex-wrap items-center gap-3">
          {!user ? (
            <Link to="/login" state={loginState}
              className="rounded-full bg-primary px-5 py-2 text-sm font-semibold text-primary-foreground hover:brightness-110">
              {t.loginToWrite}
            </Link>
          ) : !editing && (
            <button type="button" onClick={() => setEditing(true)}
              className="rounded-full bg-primary px-5 py-2 text-sm font-semibold text-primary-foreground hover:brightness-110">
              {mine ? t.edit : t.write}
            </button>
          )}
          <label className="flex items-center gap-2 text-sm">
            <span className="text-muted-foreground">{t.sort}</span>
            <select value={sort} onChange={(e) => { setSort(e.target.value as ReviewSort); setPage(1) }}
              className="rounded-full border bg-background px-3 py-1.5 text-sm">
              {SORTS.map((s) => <option key={s} value={s}>{t.sorts[s]}</option>)}
            </select>
          </label>
        </div>
      </div>

      {editing && user && (
        <div className="mt-6">
          <ReviewForm key={mine?.id ?? 'new'} placeId={place.id} slug={place.slug} initial={mine} onDone={done} />
        </div>
      )}

      <div className="mt-6" aria-busy={isPending || isPlaceholderData}>
        {isPending ? (
          <p className="text-sm text-muted-foreground">{t.loading}</p>
        ) : isError && !data ? (
          <p className="text-sm text-muted-foreground">
            {t.loadError}{' '}
            <button type="button" onClick={() => void refetch()} className="font-semibold text-primary hover:underline">{t.retry}</button>
          </p>
        ) : data && data.total === 0 ? (
          <p className="text-sm text-muted-foreground">{t.empty}</p>
        ) : (
          <ul className="divide-y">
            {data?.items.map((r) => (
              <ReviewItem key={r.id} review={r} placeId={place.id} slug={place.slug} loginState={loginState}
                onEdit={() => { setEditing(true); sectionRef.current?.scrollIntoView({ block: 'start' }) }} />
            ))}
          </ul>
        )}
      </div>
      <Pagination page={page} totalPages={totalPages} onChange={changePage} />
    </section>
  )
}
