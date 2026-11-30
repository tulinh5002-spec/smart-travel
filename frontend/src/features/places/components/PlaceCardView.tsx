import { Link } from 'react-router-dom'
import heartIcon from '@/assets/figma/icons/heart.svg'
import pinIcon from '@/assets/figma/icons/map-pin-small.svg'
import starIcon from '@/assets/figma/icons/star-small.svg'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import type { PlaceCard } from '@/shared/api/types'
import { NO_PRICE, formatPriceFrom, formatRating, formatVisit } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.search

/** Thẻ địa điểm theo Figma "02 · Khám phá". `tagNames` để hiện tên chủ đề thay cho slug. */
export function PlaceCardView({ place, tagNames }: { place: PlaceCard; tagNames?: Map<string, string> }) {
  const rating = formatRating(place.avgRating, place.reviewCount)
  const price = formatPriceFrom(place.priceFrom, place.tags)
  const topics = place.tags.map((s) => tagNames?.get(s) ?? s).join(' · ')
  return (
    <article className="group relative flex flex-col overflow-hidden rounded-3xl border bg-background shadow-soft transition hover:-translate-y-0.5 hover:shadow-card">
      <div className="relative aspect-[4/3] overflow-hidden">
        <PlaceImage src={place.imageUrl} name={place.name} category={place.category}
          className="h-full w-full object-cover transition duration-500 group-hover:scale-105" />
        <span className="absolute top-3 left-3 rounded-full bg-white/95 px-3 py-1 text-xs leading-4 font-medium text-primary">
          {vi.categories[place.category]}
        </span>
        {/* Yêu thích cần đăng nhập + bảng yêu thích (D18): nút hiển thị theo Figma nhưng chưa bấm được */}
        <button type="button" disabled title={t.favoriteSoon} aria-label={t.favoriteSoon}
          className="absolute top-3 right-3 z-10 grid h-9 w-9 place-items-center rounded-full bg-white/95 shadow-icon disabled:cursor-not-allowed">
          <img src={heartIcon} alt="" aria-hidden className="h-4 w-4" />
        </button>
      </div>
      <div className="flex flex-1 flex-col p-4">
        <div className="flex items-center justify-between gap-2 text-xs leading-4">
          <span className="flex min-w-0 items-center gap-1 text-muted-foreground">
            <img src={pinIcon} alt="" aria-hidden className="h-3.5 w-3.5 shrink-0" />
            <span className="truncate">
              {place.area.name}
              {place.distanceKm != null && ` (${place.distanceKm.toLocaleString('vi-VN')} km)`}
            </span>
          </span>
          <span className="flex shrink-0 items-center gap-1 font-medium">
            <img src={starIcon} alt="" aria-hidden className="h-3.5 w-3.5" />
            {rating ?? t.newPlace}
          </span>
        </div>
        <h3 className="mt-2 text-base leading-[22px] font-semibold">
          {/* Liên kết phủ cả thẻ (::after), nút yêu thích nằm trên (z-10) */}
          <Link to={`/places/${place.slug}`} className="after:absolute after:inset-0 focus-visible:outline-none">
            {place.name}
          </Link>
        </h3>
        {topics && <p className="mt-1 line-clamp-2 text-sm leading-5 text-muted-foreground">{topics}</p>}
        <div className="mt-auto flex items-end justify-between pt-4">
          <p>
            {/* "Từ" chỉ khi có giá > 0; giữ chiều cao dòng để các thẻ thẳng hàng */}
            <span className="block min-h-4 text-xs leading-4 text-muted-foreground">{place.priceFrom ? t.from : ''}</span>
            {price
              ? <span className="block text-base leading-6 font-bold text-primary">{price}</span>
              : <span className="block text-sm leading-6 text-muted-foreground">{NO_PRICE}</span>}
          </p>
          <span className="text-xs leading-4 text-muted-foreground">{formatVisit(place.avgVisitMinutes)}</span>
        </div>
      </div>
    </article>
  )
}
