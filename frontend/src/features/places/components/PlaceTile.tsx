import { Link } from 'react-router-dom'
import heartIcon from '@/assets/figma/icons/heart.svg'
import starSmall from '@/assets/figma/icons/star-small.svg'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import type { PlaceCard } from '@/shared/api/types'
import { formatRating } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

/**
 * Thẻ ảnh phủ chữ (Figma: "Những nơi không thể bỏ lỡ" 3:4, "Địa điểm lân cận" 16:9):
 * ảnh nền, lớp tối dần, tên + rating (+ km nếu có) ở đáy.
 */
export function PlaceTile({ place, aspect = 'aspect-video' }: { place: PlaceCard; aspect?: string }) {
  const rating = formatRating(place.avgRating, place.reviewCount)
  return (
    <article className={`group relative overflow-hidden rounded-3xl shadow-card ${aspect}`}>
      <PlaceImage src={place.imageUrl} name={place.name} category={place.category}
        className="h-full w-full object-cover transition duration-500 group-hover:scale-105" />
      <div className="absolute inset-0 bg-gradient-fade" />
      {/* Yêu thích cần bảng yêu thích (D18) */}
      <button type="button" disabled title={vi.search.favoriteSoon} aria-label={vi.search.favoriteSoon}
        className="absolute top-3 right-3 z-10 grid h-9 w-9 place-items-center rounded-full bg-white/95 shadow-icon disabled:cursor-not-allowed">
        <img src={heartIcon} alt="" aria-hidden className="h-4 w-4" />
      </button>
      <div className="absolute inset-x-0 bottom-0 p-4 text-cloud">
        <h3 className="text-lg leading-[22.5px] font-semibold">
          <Link to={`/places/${place.slug}`} className="after:absolute after:inset-0">{place.name}</Link>
        </h3>
        <p className="mt-1 flex items-center gap-1 text-xs leading-4 opacity-90">
          <img src={starSmall} alt="" aria-hidden className="h-3.5 w-3.5" />
          {rating ? `${rating} ${vi.place.reviews(place.reviewCount)}` : vi.place.noReviews}
          {place.distanceKm != null && <> · {place.distanceKm.toLocaleString('vi-VN')} km</>}
        </p>
      </div>
    </article>
  )
}
