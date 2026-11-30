import { useId, useRef, type KeyboardEvent } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import { useItineraries } from '@/features/itinerary/api'
import { dateRangeFrom } from '@/features/itinerary/itinerary'
import type { ItinerarySummary } from '@/shared/api/types'
import { formatVnd } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.trips
const TABS = ['saved', 'wishlist', 'favorites'] as const
type Tab = (typeof TABS)[number]
const btn = 'inline-flex items-center justify-center rounded-full px-6 py-3 font-semibold transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

/** /trips (Figma 06a, PRD US4.3): tab Lộ trình đã lưu; Điểm muốn đi / Yêu thích chỉ có trạng thái rỗng tới D18. */
export function TripsPage() {
  const [params, setParams] = useSearchParams()
  const raw = params.get('tab')
  const tab: Tab = (TABS as readonly string[]).includes(raw ?? '') ? (raw as Tab) : 'saved'
  const list = useItineraries()
  const base = useId()
  const refs = useRef<(HTMLButtonElement | null)[]>([])

  const select = (next: Tab) => setParams(next === 'saved' ? {} : { tab: next }, { replace: true, preventScrollReset: true })
  const onKey = (e: KeyboardEvent, i: number) => {
    const n = TABS.length
    const next = e.key === 'ArrowRight' ? (i + 1) % n : e.key === 'ArrowLeft' ? (i - 1 + n) % n
      : e.key === 'Home' ? 0 : e.key === 'End' ? n - 1 : null
    if (next === null) return
    e.preventDefault()
    select(TABS[next])
    refs.current[next]?.focus()
  }
  const labels: Record<Tab, string> = {
    saved: t.saved(list.data ? list.data.length : null),
    wishlist: t.wishlist,
    favorites: t.favorites,
  }

  return (
    <div className="container-page pt-10 pb-20">
      <p className="eyebrow">{t.eyebrow}</p>
      <h1 className="mt-2 text-3xl font-bold sm:text-4xl">{t.title}</h1>

      <div role="tablist" aria-label={t.tabsLabel} className="mt-8 inline-flex max-w-full flex-wrap gap-1 rounded-3xl bg-muted p-1">
        {TABS.map((k, i) => (
          <button key={k} ref={(el) => { refs.current[i] = el }} type="button" role="tab" id={`${base}-${k}`}
            aria-selected={tab === k} aria-controls={`${base}-panel`} tabIndex={tab === k ? 0 : -1}
            onClick={() => select(k)} onKeyDown={(e) => onKey(e, i)}
            className={`rounded-full px-3 py-1 text-sm font-medium transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring ${
              tab === k ? 'bg-background text-foreground shadow-btn' : 'text-muted-foreground hover:text-foreground'}`}>
            {labels[k]}
          </button>
        ))}
      </div>

      <div role="tabpanel" id={`${base}-panel`} aria-labelledby={`${base}-${tab}`} className="mt-8">
        {tab === 'saved' ? (
          list.isPending ? (
            <div aria-busy="true" className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
              <span className="sr-only">{t.loading}</span>
              {[0, 1, 2].map((i) => <div key={i} className="h-72 animate-pulse rounded-card bg-muted motion-reduce:animate-none" />)}
            </div>
          ) : list.isError ? (
            <div role="alert" className="rounded-card border p-8 text-center">
              <p>{t.loadFailed}</p>
              <button type="button" onClick={() => void list.refetch()} className={`${btn} mt-4 border hover:bg-muted`}>{t.retry}</button>
            </div>
          ) : list.data.length === 0 ? (
            <Empty title={t.emptySaved} body={t.emptySavedBody} to="/planner" cta={t.plan} />
          ) : (
            <ul className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
              {list.data.map((it) => <TripCard key={it.id} trip={it} />)}
            </ul>
          )
        ) : (
          <Empty title={tab === 'wishlist' ? t.emptyWishlist : t.emptyFavorites} body={t.comingSoon} to="/search" cta={t.explore} />
        )}
      </div>
    </div>
  )
}

function TripCard({ trip }: { trip: ItinerarySummary }) {
  return (
    <li className="relative overflow-hidden rounded-card border bg-background shadow-soft transition hover:shadow-card">
      <div className="relative h-44">
        {trip.coverImageUrl
          ? <img src={trip.coverImageUrl} alt="" loading="lazy" className="size-full object-cover" />
          : <div aria-hidden className="size-full bg-gradient-ocean" />}
        <span className="absolute top-3 left-3 rounded-full bg-background/95 px-3 py-1 text-xs font-semibold">{t.days(trip.days)}</span>
      </div>
      <div className="p-5">
        <h2 className="font-semibold break-words">
          {/* Cả thẻ bấm được (lớp phủ after:) nhưng chỉ một link cho trình đọc màn hình */}
          <Link to={`/itineraries/${trip.id}`}
            className="after:absolute after:inset-0 after:content-[''] focus-visible:outline-none after:focus-visible:rounded-card after:focus-visible:outline-2 after:focus-visible:outline-ring">
            {trip.title}
          </Link>
        </h2>
        <p className="mt-1 text-sm text-muted-foreground">{dateRangeFrom(trip.startDate, trip.days)}</p>
        <p className="mt-3 font-bold text-primary">{formatVnd(trip.grand)}</p>
      </div>
    </li>
  )
}

function Empty({ title, body, to, cta }: { title: string; body: string; to: string; cta: string }) {
  return (
    <div className="rounded-card border border-dashed p-10 text-center">
      <p className="text-lg font-semibold">{title}</p>
      <p className="mt-2 text-muted-foreground">{body}</p>
      <Link to={to} className={`${btn} mt-6 bg-primary text-primary-foreground shadow-btn hover:brightness-110`}>{cta}</Link>
    </div>
  )
}
