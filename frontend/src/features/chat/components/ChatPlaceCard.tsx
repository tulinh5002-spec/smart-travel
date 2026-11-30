import { Link } from 'react-router-dom'
import calendarPlus from '@/assets/figma/icons/calendar-plus-14.svg'
import heartIcon from '@/assets/figma/icons/heart-14.svg'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import type { PlaceCard } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.chat

/** Thẻ địa điểm dưới câu trả lời (Figma 04b). ♥ và "Thêm vào chuyến đi" chờ Yêu thích/Điểm muốn đi (D18). */
export function ChatPlaceCard({ place }: { place: PlaceCard }) {
  return (
    <article className="relative flex w-56 shrink-0 flex-col overflow-hidden rounded-3xl border bg-background shadow-soft">
      <div className="relative h-28">
        <PlaceImage src={place.imageUrl} name={place.name} category={place.category} className="h-full w-full object-cover" />
        <button type="button" disabled title={t.favoriteSoon} aria-label={t.favoriteSoon}
          className="absolute top-2 right-2 z-10 grid h-7 w-7 place-items-center rounded-full bg-white/95 shadow-icon disabled:cursor-not-allowed">
          <img src={heartIcon} alt="" aria-hidden className="h-3.5 w-3.5" />
        </button>
      </div>
      <div className="flex flex-1 flex-col p-3">
        <h4 className="flex-1 text-sm leading-[19px] font-semibold">
          <Link to={`/places/${place.slug}`} className="line-clamp-2 hover:text-primary">{place.name}</Link>
        </h4>
        <button type="button" disabled title={t.addToTripSoon}
          className="mt-2 flex w-full items-center justify-center gap-1.5 rounded-full border border-primary py-1.5 text-xs leading-4 font-semibold text-primary disabled:cursor-not-allowed disabled:opacity-60">
          <img src={calendarPlus} alt="" aria-hidden className="h-3.5 w-3.5" />
          {t.addToTrip}
        </button>
      </div>
    </article>
  )
}
