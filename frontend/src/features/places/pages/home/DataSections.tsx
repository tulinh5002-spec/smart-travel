import { forwardRef, useId, useRef, useState, type CSSProperties, type KeyboardEvent } from 'react'
import { Link } from 'react-router-dom'
import dragon from '@/assets/dragon.jpg'
import arrowRight from '@/assets/figma/icons/arrow-right.svg'
import clockDays from '@/assets/figma/icons/clock-days.svg'
import themeBeach from '@/assets/figma/icons/theme-beach.svg'
import themeCulture from '@/assets/figma/icons/theme-culture.svg'
import themeFood from '@/assets/figma/icons/theme-food.svg'
import themeFun from '@/assets/figma/icons/theme-fun.svg'
import themeNature from '@/assets/figma/icons/theme-nature.svg'
import themeNight from '@/assets/figma/icons/theme-night.svg'
import hoian from '@/assets/hoian.jpg'
import sontra from '@/assets/sontra.jpg'
import { usePlaces } from '@/features/places/api'
import { PlaceCardView } from '@/features/places/components/PlaceCardView'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import { PlaceTile } from '@/features/places/components/PlaceTile'
import { NO_PRICE, formatPriceFrom } from '@/shared/format'
import type { PlaceCard } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.home

function Heading({ eyebrow, title, body, action }: { eyebrow: string; title: string; body?: string; action?: React.ReactNode }) {
  return (
    <div className="flex flex-wrap items-end justify-between gap-4">
      <div className="max-w-2xl">
        <p className="eyebrow">{eyebrow}</p>
        <h2 className="mt-2 text-3xl font-bold tracking-tight md:text-4xl">{title}</h2>
        {body && <p className="mt-3 text-base leading-6 text-muted-foreground">{body}</p>}
      </div>
      {action}
    </div>
  )
}

function Skeletons({ n, className }: { n: number; className: string }) {
  return <>{Array.from({ length: n }, (_, i) => <div key={i} aria-hidden className={`animate-pulse rounded-3xl bg-muted ${className}`} />)}</>
}

/** "Những nơi không thể bỏ lỡ": 8 địa điểm điểm cao nhất (sort=rating). */
export function FeaturedSection() {
  const { data } = usePlaces('sort=rating&page=0&size=8')
  if (data && data.items.length === 0) return null
  return (
    <section className="container-page mt-24">
      <Heading eyebrow={t.featured.eyebrow} title={t.featured.title} action={
        <Link to="/search" className="flex items-center gap-1 text-sm leading-5 font-semibold text-primary hover:underline">
          {t.featured.all}
          <img src={arrowRight} alt="" aria-hidden className="h-4 w-4" />
        </Link>
      } />
      <div className="mt-10 grid grid-cols-2 gap-4 md:gap-6 lg:grid-cols-4">
        {data
          ? data.items.map((p) => <PlaceTile key={p.id} place={p} aspect="aspect-[3/4]" />)
          : <Skeletons n={8} className="aspect-[3/4]" />}
      </div>
    </section>
  )
}

const THEME_ICONS: Record<string, string> = {
  beach: themeBeach, culture: themeCulture, nature: themeNature, food: themeFood, fun: themeFun, night: themeNight,
}

/** Icon SVG một màu đổi màu theo trạng thái (currentColor) bằng CSS mask, giữ nguyên hình của Figma. */
function MaskIcon({ src, className }: { src: string; className: string }) {
  const style = { maskImage: `url("${src}")`, WebkitMaskImage: `url("${src}")` } as CSSProperties
  return <span aria-hidden style={style} className={`inline-block bg-current [mask-repeat:no-repeat] [mask-size:contain] ${className}`} />
}

function themeQuery(tags: readonly string[], size: number) {
  return `tags=${encodeURIComponent(tags.join(','))}&sort=rating&page=0&size=${size}`
}

/** Một ô chủ đề: số điểm đến lấy từ `total` của API (không đoán). Roving tabIndex: chỉ tab đang chọn nhận Tab. */
const ThemeTab = forwardRef<HTMLButtonElement, {
  theme: (typeof t.themes.items)[number]
  active: boolean
  id: string
  panelId: string
  onSelect: () => void
  onKeyDown: (e: KeyboardEvent<HTMLButtonElement>) => void
}>(function ThemeTab({ theme, active, id, panelId, onSelect, onKeyDown }, ref) {
  const { data } = usePlaces(themeQuery(theme.tags, 3))
  return (
    <button ref={ref} id={id} type="button" role="tab" aria-selected={active} aria-controls={panelId}
      tabIndex={active ? 0 : -1} onClick={onSelect} onKeyDown={onKeyDown}
      className={`flex flex-col items-center gap-3 rounded-3xl border p-5 text-center transition ${
        active ? 'border-primary bg-primary text-white shadow-pop' : 'bg-background text-foreground hover:border-primary'}`}>
      <MaskIcon src={THEME_ICONS[theme.key]} className="h-7 w-7" />
      <span className="text-sm leading-5 font-semibold">{theme.label}</span>
      <span className="min-h-4 text-xs leading-4 opacity-70">{data ? t.themes.count(data.total) : ''}</span>
    </button>
  )
})

/** "Bạn thích kiểu du lịch nào?": tab theo chủ đề (tag), hiện tối đa 3 thẻ. Mẫu ARIA tabs (←/→/Home/End). */
export function ThemesSection() {
  const [active, setActive] = useState(0)
  const tabs = useRef<(HTMLButtonElement | null)[]>([])
  const baseId = useId()
  const items = t.themes.items
  const theme = items[active]
  // Cùng queryKey với ThemeTab nên không gọi API lần nữa
  const { data } = usePlaces(themeQuery(theme.tags, 3))

  function onKeyDown(e: KeyboardEvent<HTMLButtonElement>) {
    const next = { ArrowRight: active + 1, ArrowLeft: active - 1, Home: 0, End: items.length - 1 }[e.key]
    if (next === undefined) return
    e.preventDefault()
    const i = (next + items.length) % items.length
    setActive(i)
    tabs.current[i]?.focus()
  }

  return (
    <section className="mt-24 bg-ocean-soft py-20">
      <div className="container-page">
        <Heading eyebrow={t.themes.eyebrow} title={t.themes.title} body={t.themes.body} />
        <div role="tablist" aria-label={t.themes.title} className="mt-10 grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-6">
          {items.map((th, i) => (
            <ThemeTab key={th.key} ref={(el) => { tabs.current[i] = el }} theme={th} active={i === active}
              id={`${baseId}-tab-${i}`} panelId={`${baseId}-panel`} onSelect={() => setActive(i)} onKeyDown={onKeyDown} />
          ))}
        </div>
        <div role="tabpanel" id={`${baseId}-panel`} aria-labelledby={`${baseId}-tab-${active}`} tabIndex={0}
          className="mt-8 grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
          {data ? data.items.map((p) => <PlaceCardView key={p.id} place={p} />) : <Skeletons n={3} className="h-[380px]" />}
        </div>
        <Link to={`/search?tags=${encodeURIComponent(theme.tags.join(','))}`}
          className="mt-6 inline-flex text-sm font-semibold text-primary hover:underline">
          {t.themes.seeAll(theme.label)}
        </Link>
      </div>
    </section>
  )
}

/** "Từ 40.000đ" / "Miễn phí" / "Chưa có giá" */
function priceLine(p: PlaceCard): string {
  const price = formatPriceFrom(p.priceFrom, p.tags)
  if (!price) return NO_PRICE
  return p.priceFrom ? `${vi.search.from} ${price}` : price
}

/** "Hương vị Đà Nẵng": địa điểm gắn tag ẩm thực, giá "từ" lấy từ dữ liệu. */
export function FoodSection() {
  const { data } = usePlaces('tags=am-thuc&sort=rating&page=0&size=4')
  if (data && data.items.length === 0) return null
  return (
    <section className="container-page mt-24">
      <Heading eyebrow={t.food.eyebrow} title={t.food.title} body={t.food.body} />
      <div className="mt-10 grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
        {data
          ? data.items.map((p) => (
              <article key={p.id} className="group relative overflow-hidden rounded-3xl border bg-background shadow-soft">
                <PlaceImage src={p.imageUrl} name={p.name} category={p.category} className="aspect-square w-full object-cover" />
                <div className="p-4">
                  <h3 className="text-base leading-6 font-semibold">
                    <Link to={`/places/${p.slug}`} className="after:absolute after:inset-0">{p.name}</Link>
                  </h3>
                  <p className="mt-1 text-sm leading-5 text-muted-foreground">{p.area.name}</p>
                  <p className="mt-3 text-sm leading-5 font-bold text-primary">{priceLine(p)}</p>
                </div>
              </article>
            ))
          : <Skeletons n={4} className="h-[400px]" />}
      </div>
    </section>
  )
}

/**
 * "Hành trình được yêu thích": lịch trình mẫu gồm địa điểm có thật trong seed. Không hiện tổng tiền vì con số phải do
 * thuật toán tính (PRD 1.5); "Tùy chỉnh" mở planner điền sẵn số ngày + địa điểm.
 */
export function TripsSection() {
  return (
    <section className="container-page mt-24">
      <Heading eyebrow={t.trips.eyebrow} title={t.trips.title} />
      <div className="mt-10 grid gap-6 md:grid-cols-3">
        {t.trips.items.map((trip) => {
          const slugs = trip.places.map(([slug]) => slug).join(',')
          return (
            <article key={trip.title} className="overflow-hidden rounded-card border bg-background shadow-soft">
              <div className="relative">
                <img src={trip.image} alt="" loading="lazy" className="h-56 w-full object-cover" />
                <span className="absolute top-4 left-4 flex items-center gap-1 rounded-full bg-white/95 px-3 py-1 text-xs leading-4 font-semibold">
                  <img src={clockDays} alt="" aria-hidden className="h-3.5 w-3.5" />
                  {t.trips.days(trip.days)}
                </span>
              </div>
              <div className="p-5">
                <h3 className="text-lg leading-7 font-semibold">{trip.title}</h3>
                <ul className="mt-3 flex flex-wrap gap-2">
                  {trip.places.map(([slug, name]) => (
                    <li key={slug}>
                      <Link to={`/places/${slug}`}
                        className="rounded-full bg-accent px-3 py-1 text-xs leading-4 text-accent-foreground hover:underline">{name}</Link>
                    </li>
                  ))}
                </ul>
                <div className="mt-5 flex items-center justify-between gap-3">
                  <p className="text-xs leading-4 text-muted-foreground">{t.trips.costNote}</p>
                  <Link to={`/planner?days=${trip.days}&places=${encodeURIComponent(slugs)}`}
                    className="shrink-0 rounded-full border border-primary px-4 py-2 text-sm leading-5 font-semibold text-primary transition hover:bg-primary hover:text-primary-foreground">
                    {t.trips.customize}
                  </Link>
                </div>
              </div>
            </article>
          )
        })}
      </div>
    </section>
  )
}

const STORIES = [
  { title: 'Một đêm rằm lang thang phố Hội', tag: 'Về đêm', image: hoian, to: '/places/pho-co-hoi-an' },
  { title: 'Săn voọc chà vá trên bán đảo Sơn Trà', tag: 'Thiên nhiên', image: sontra, to: '/search?area=son-tra' },
  { title: 'Trải nghiệm Đà Nẵng về đêm', tag: 'Về đêm', image: dragon, to: '/search?tags=ve-dem' },
]

/** "Câu chuyện từ Đà Nẵng": nội dung biên tập tĩnh, dẫn sang địa điểm / trang tìm kiếm liên quan. */
export function StoriesSection() {
  return (
    <section className="container-page mt-24">
      <Heading eyebrow={t.stories.eyebrow} title={t.stories.title} />
      <div className="mt-10 grid gap-6 md:grid-cols-3">
        {STORIES.map((s) => (
          <article key={s.title} className="group relative h-80 overflow-hidden rounded-card">
            <img src={s.image} alt="" loading="lazy" className="h-full w-full object-cover transition duration-500 group-hover:scale-105" />
            <div className="absolute inset-0 bg-gradient-fade" />
            <div className="absolute inset-x-0 bottom-0 p-6">
              <span className="rounded-full bg-turquoise px-3 py-1 text-xs leading-4 font-semibold text-cloud">{s.tag}</span>
              <h3 className="mt-3 text-xl leading-7 font-semibold text-cloud">
                <Link to={s.to} className="after:absolute after:inset-0">{s.title}</Link>
              </h3>
            </div>
          </article>
        ))}
      </div>
    </section>
  )
}
