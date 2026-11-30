import { useState, type ReactNode } from 'react'
import { Link, useParams } from 'react-router-dom'
import { NotFoundPage } from '@/app/NotFoundPage'
import calendarPlus from '@/assets/figma/icons/calendar-plus.svg'
import checkIcon from '@/assets/figma/icons/check-highlight.svg'
import clockIcon from '@/assets/figma/icons/clock.svg'
import heartIcon from '@/assets/figma/icons/heart.svg'
import bulbIcon from '@/assets/figma/icons/lightbulb.svg'
import pinIcon from '@/assets/figma/icons/map-pin-16.svg'
import shareIcon from '@/assets/figma/icons/share.svg'
import star16 from '@/assets/figma/icons/star-16.svg'
import ticketIcon from '@/assets/figma/icons/ticket.svg'
import timerIcon from '@/assets/figma/icons/timer.svg'
import { usePlace, useTags } from '@/features/places/api'
import { PlaceCardView } from '@/features/places/components/PlaceCardView'
import { Gallery } from '@/features/places/components/Gallery'
import { PlaceDetailSkeleton } from '@/features/places/components/PlaceDetailSkeleton'
import { PlaceTile } from '@/features/places/components/PlaceTile'
import {
  directionsLink, hoursRows, hoursSummary, osmEmbedUrl, osmLink, priceRange, surveyedLabel, todayDow,
} from '@/features/places/placeDetail'
import { ReviewSection } from '@/features/reviews/components/ReviewSection'
import { ApiError } from '@/shared/api/client'
import type { PlaceDetail } from '@/shared/api/types'
import { NO_PRICE, formatPriceFrom, formatRating, formatVisit } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.place

function Section({ title, icon, children }: { title: string; icon?: string; children: ReactNode }) {
  return (
    <section className="mt-10 first:mt-0">
      <h2 className="flex items-center gap-2 text-2xl leading-8 font-bold">
        {icon && <img src={icon} alt="" aria-hidden className="h-6 w-6" />}
        {title}
      </h2>
      <div className="mt-4">{children}</div>
    </section>
  )
}

function ShareButton({ name }: { name: string }) {
  const [copied, setCopied] = useState(false)
  async function share() {
    const url = window.location.href
    try {
      if (navigator.share) {
        await navigator.share({ title: name, url })
        return
      }
      await navigator.clipboard.writeText(url)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      // Người dùng huỷ chia sẻ hoặc trình duyệt chặn clipboard: không cần báo lỗi.
    }
  }
  return (
    <span className="relative">
      <button type="button" onClick={() => void share()} aria-label={t.share} title={t.share}
        className="grid h-10 w-10 place-items-center rounded-full border transition hover:border-primary">
        <img src={shareIcon} alt="" aria-hidden className="h-4 w-4" />
      </button>
      {copied && (
        <span role="status" className="absolute top-12 right-0 rounded-full bg-navy px-3 py-1 text-xs whitespace-nowrap text-cloud">
          {t.copied}
        </span>
      )}
    </span>
  )
}

function InfoRow({ icon, label, value }: { icon: string; label: string; value: ReactNode }) {
  return (
    <div className="flex gap-3 pt-3 first:pt-0">
      <img src={icon} alt="" aria-hidden className="mt-0.5 h-4 w-4 shrink-0" />
      <p className="text-sm leading-5">
        <span className="block text-muted-foreground">{label}</span>
        <span className="block font-medium">{value}</span>
      </p>
    </div>
  )
}

function PriceSidebar({ place, today }: { place: PlaceDetail; today: number }) {
  const summary = hoursSummary(place.openingHours, today)
  const surveyed = place.prices[0]?.surveyedAt
  return (
    // Màn hẹp (1 cột): đưa thẻ giá lên ngay sau gallery thay vì cuối trang
    <aside className="order-first self-start rounded-card border bg-background p-6 shadow-pop lg:sticky lg:top-24 lg:order-none">
      <p className="text-sm leading-5 text-muted-foreground">{t.estimate}</p>
      <p className="text-3xl leading-9 font-extrabold text-primary">{formatPriceFrom(place.priceFrom, place.tags) ?? NO_PRICE}</p>
      {place.prices.length > 0 && (
        <p className="mt-1 text-xs leading-4 text-muted-foreground">
          {place.prices.map((p) => `${p.label} ${priceRange(p)}`).join(' · ')}
        </p>
      )}
      <div className="mt-5 border-y py-5">
        <InfoRow icon={clockIcon} label={t.hours} value={
          <>
            {summary ?? t.noHours}
            {summary && (
              <span className={`ml-2 rounded-full px-2 py-0.5 text-xs font-semibold ${place.openNow ? 'bg-accent text-accent-foreground' : 'bg-muted text-muted-foreground'}`}>
                {place.openNow ? t.openNow : t.closedNow}
              </span>
            )}
          </>
        } />
        <InfoRow icon={timerIcon} label={t.visitTime} value={formatVisit(place.avgVisitMinutes)} />
        {surveyed && <InfoRow icon={ticketIcon} label={t.priceSurvey} value={surveyedLabel(surveyed)} />}
      </div>
      {/* "Điểm muốn đi" cần đăng nhập + bảng wishlist (D18) */}
      <button type="button" disabled title={t.addToTripSoon}
        className="mt-5 flex h-[52px] w-full items-center justify-center gap-2 rounded-full bg-sunset text-base font-semibold text-sunset-foreground shadow-btn disabled:cursor-not-allowed disabled:opacity-60">
        <img src={calendarPlus} alt="" aria-hidden className="h-5 w-5" />
        {t.addToTrip}
      </button>
      <Link to={`/chat?q=${encodeURIComponent(t.askAiQuestion(place.name))}`}
        className="mt-5 flex w-full justify-center rounded-full border border-primary py-3 text-base font-semibold text-primary transition hover:bg-primary hover:text-primary-foreground">
        {t.askAi}
      </Link>
    </aside>
  )
}

function Detail({ place }: { place: PlaceDetail }) {
  const today = todayDow()
  const { data: tags } = useTags()
  const tagNames = new Map(tags?.map((x) => [x.slug, x.name]))
  const rating = formatRating(place.avgRating, place.reviewCount)
  const rows = hoursRows(place.openingHours, today)
  return (
    <div className="container-page pt-8 pb-4">
      <nav aria-label="Breadcrumb" className="text-sm leading-5 text-muted-foreground">
        <Link to="/" className="hover:text-primary">{vi.nav.home}</Link> /{' '}
        <Link to="/search" className="hover:text-primary">{vi.nav.explore}</Link> /{' '}
        <span className="text-foreground">{place.name}</span>
      </nav>

      <div className="mt-4 flex flex-wrap items-end justify-between gap-4">
        <div className="min-w-0">
          <span className="inline-block rounded-full bg-accent px-3 py-1 text-xs leading-4 font-semibold text-accent-foreground">
            {vi.categories[place.category]}
          </span>
          <h1 className="mt-3 text-3xl leading-tight font-extrabold tracking-[-1.2px] md:text-5xl md:leading-[48px]">{place.name}</h1>
          <div className="mt-3 flex flex-wrap items-center gap-x-4 gap-y-1 text-sm leading-5">
            <span className="flex items-center gap-1">
              <img src={star16} alt="" aria-hidden className="h-4 w-4" />
              {rating ? <><b>{rating}</b> <span className="text-muted-foreground">{t.reviews(place.reviewCount)}</span></>
                : <span className="text-muted-foreground">{t.noReviews}</span>}
            </span>
            <span className="flex items-center gap-1 text-muted-foreground">
              <img src={pinIcon} alt="" aria-hidden className="h-4 w-4" />
              {place.area.name}
            </span>
          </div>
        </div>
        <div className="flex gap-2">
          <ShareButton name={place.name} />
          <button type="button" disabled title={vi.search.favoriteSoon} aria-label={vi.search.favoriteSoon}
            className="grid h-10 w-10 place-items-center rounded-full border bg-white/95 shadow-icon disabled:cursor-not-allowed">
            <img src={heartIcon} alt="" aria-hidden className="h-4 w-4" />
          </button>
        </div>
      </div>

      <Gallery images={place.images} name={place.name} category={place.category} />

      <div className="mt-10 grid gap-10 lg:grid-cols-[1fr_360px]">
        <div className="min-w-0">
          {(place.description || place.tags.length > 0) && (
            <Section title={t.about}>
              {place.description && <p className="mb-4 text-base leading-[26px] text-muted-foreground">{place.description}</p>}
              {place.tags.length > 0 && (
                <ul className="flex flex-wrap gap-2">
                  {place.tags.map((s) => (
                    <li key={s}>
                      <Link to={`/search?tags=${encodeURIComponent(s)}`}
                        className="rounded-full border px-3 py-1 text-xs font-medium hover:border-primary hover:text-primary">
                        {tagNames.get(s) ?? s}
                      </Link>
                    </li>
                  ))}
                </ul>
              )}
            </Section>
          )}

          {place.highlights.length > 0 && (
            <Section title={t.highlights}>
              <ul className="grid gap-3 sm:grid-cols-2">
                {place.highlights.map((h) => (
                  <li key={h} className="flex items-center gap-3 rounded-3xl border p-4 text-base leading-6">
                    <img src={checkIcon} alt="" aria-hidden className="h-5 w-5 shrink-0" />
                    {h}
                  </li>
                ))}
              </ul>
            </Section>
          )}

          {place.tips.length > 0 && (
            <section className="mt-10 rounded-card bg-ocean-soft p-6">
              <h2 className="flex items-center gap-2 text-2xl leading-8 font-bold">
                <img src={bulbIcon} alt="" aria-hidden className="h-6 w-6" />
                {t.tips}
              </h2>
              <ul className="mt-4 space-y-2">
                {place.tips.map((tip) => (
                  <li key={tip} className="flex gap-2 text-base leading-6">
                    <span className="text-primary" aria-hidden>•</span>
                    {tip}
                  </li>
                ))}
              </ul>
            </section>
          )}

          {place.prices.length > 0 && (
            <Section title={t.prices}>
              <div className="overflow-hidden rounded-3xl border">
                <table className="w-full text-sm leading-5">
                  <tbody>
                    {place.prices.map((p) => (
                      <tr key={`${p.type}-${p.label}`} className="border-b last:border-b-0">
                        <th scope="row" className="p-4 text-left font-medium">{p.label}</th>
                        <td className="p-4 text-right">
                          <span className="block font-bold text-primary">{priceRange(p)}</span>
                          <span className="block text-xs text-muted-foreground">{surveyedLabel(p.surveyedAt)}</span>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <p className="mt-2 text-xs text-muted-foreground">{t.priceNote}</p>
            </Section>
          )}

          <Section title={t.hours}>
            {place.openingHours.length === 0 ? (
              <p className="text-sm text-muted-foreground">{t.noHours}</p>
            ) : (
              <div className="overflow-hidden rounded-3xl border">
                <table className="w-full text-sm leading-5">
                  <tbody>
                    {rows.map((r) => (
                      <tr key={r.dow} aria-current={r.today ? 'date' : undefined}
                        className={`border-b last:border-b-0 ${r.today ? 'bg-muted font-semibold' : ''}`}>
                        <th scope="row" className="px-4 py-3 text-left font-medium">
                          {r.day}
                          {r.today && (
                            <span className={`ml-2 rounded-full px-2 py-0.5 text-xs font-semibold ${place.openNow ? 'bg-accent text-accent-foreground' : 'bg-background text-muted-foreground'}`}>
                              {t.today} · {place.openNow ? t.openNow : t.closedNow}
                            </span>
                          )}
                        </th>
                        <td className={`px-4 py-3 text-right ${r.hours ? '' : 'text-muted-foreground'}`}>{r.hours ?? t.closed}</td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </Section>

          <Section title={t.location}>
            <div className="relative overflow-hidden rounded-card border">
              <iframe title={t.mapTitle(place.name)} src={osmEmbedUrl(place.lat, place.lng)} loading="lazy"
                className="h-80 w-full border-0" referrerPolicy="no-referrer" />
              <div className="absolute bottom-4 left-4 max-w-[calc(100%-2rem)] rounded-2xl bg-background px-4 py-3.5 shadow-pop sm:w-[308px]">
                <p className="text-[15px] leading-[22.5px] font-bold">{place.name}</p>
                <p className="mt-0.5 text-[13px] leading-[19.5px] text-muted-foreground">
                  {[place.address, place.area.name].filter(Boolean).join(' · ')}
                </p>
                <div className="mt-3 flex gap-2 text-[13px] leading-[19.5px] font-semibold">
                  <a href={directionsLink(place.lat, place.lng)} target="_blank" rel="noopener noreferrer"
                    className="rounded-full bg-primary px-4 py-2 text-primary-foreground hover:brightness-110">{t.directions}</a>
                  <a href={osmLink(place.lat, place.lng)} target="_blank" rel="noopener noreferrer"
                    className="rounded-full border px-4 py-2 hover:border-primary hover:text-primary">{t.openMap}</a>
                </div>
              </div>
            </div>
          </Section>

          {place.nearby.length > 0 && (
            <Section title={t.nearby}>
              <div className="grid gap-4 sm:grid-cols-2">
                {place.nearby.map((p) => <PlaceTile key={p.id} place={p} />)}
              </div>
            </Section>
          )}
        </div>

        <PriceSidebar place={place} today={today} />
      </div>

      {place.similar.length > 0 && (
        <section className="mt-16">
          <h2 className="text-2xl leading-8 font-bold">{t.similar}</h2>
          <div className="mt-6 grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
            {place.similar.map((p) => <PlaceCardView key={p.id} place={p} tagNames={tagNames} />)}
          </div>
        </section>
      )}

      <ReviewSection place={place} />
    </div>
  )
}

export function PlaceDetailPage() {
  const { slug = '' } = useParams()
  const { data, error, isPending, refetch } = usePlace(slug)
  if (error instanceof ApiError && error.problem.status === 404) return <NotFoundPage />
  if (isPending) return <PlaceDetailSkeleton />
  if (!data) {
    return (
      <div className="container-page py-20 text-center">
        <p className="text-muted-foreground">{t.error}</p>
        <button type="button" onClick={() => void refetch()} className="mt-4 font-semibold text-primary hover:underline">{t.retry}</button>
      </div>
    )
  }
  // key: chuyển sang địa điểm khác (lân cận/tương tự) thì gallery về ảnh đầu
  return <Detail key={data.slug} place={data} />
}
