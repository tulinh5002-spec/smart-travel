import { useState, type FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import sontra from '@/assets/sontra.jpg'
import chevronRight from '@/assets/figma/icons/chevron-right.svg'
import compassBadge from '@/assets/figma/icons/compass-badge.svg'
import compassDark from '@/assets/figma/icons/compass-dark.svg'
import homeWhite from '@/assets/figma/icons/home-white.svg'
import searchIcon from '@/assets/figma/icons/search.svg'
import { btnOutline, btnPrimary } from '@/app/errorStyles'
import { vi } from '@/shared/i18n/vi'

const shortcuts = [
  { to: '/chat', label: vi.nav.chat },
  { to: '/planner', label: vi.nav.planner },
  { to: '/trips', label: vi.nav.trips },
  { to: '/weather', label: vi.nav.weather },
  { to: '/pricing', label: vi.nav.pricing },
]

/** Trang 404 theo Figma frame "12 · Trang 404". */
export function NotFoundPage() {
  const t = vi.notFound
  const navigate = useNavigate()
  const [q, setQ] = useState('')

  function onSearch(e: FormEvent) {
    e.preventDefault()
    navigate(q.trim() ? `/search?q=${encodeURIComponent(q.trim())}` : '/search')
  }

  return (
    <section className="container-page grid items-center gap-14 pt-16 pb-24 lg:grid-cols-[616fr_560fr]">
      <div className="relative h-72 overflow-hidden rounded-[32px] shadow-card sm:h-[440px]">
        <img src={sontra} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-fade" />
        <span className="absolute top-6 left-6 flex items-center gap-1 rounded-full bg-white/92 px-3 py-[7px] text-[11px] leading-[16.5px] font-semibold">
          <img src={compassBadge} alt="" aria-hidden className="h-3.5 w-3.5" />
          {t.badge}
        </span>
        <p aria-hidden className="absolute bottom-6 left-9 text-8xl leading-none font-extrabold tracking-[-0.04em] text-white opacity-95 sm:text-[160px]">
          404
        </p>
      </div>
      <div>
        <p className="eyebrow">{t.eyebrow}</p>
        <h1 className="mt-2 text-3xl leading-tight font-extrabold tracking-[-0.8px] sm:text-[40px] sm:leading-[46px]">{t.title}</h1>
        <p className="mt-3.5 text-[17px] leading-[27.2px] text-muted-foreground">{t.body}</p>
        <form role="search" onSubmit={onSearch}
          className="mt-6.5 flex h-[54px] items-center gap-2.5 rounded-full border bg-background pr-2 pl-[18px] shadow-btn focus-within:border-primary">
          <img src={searchIcon} alt="" aria-hidden className="h-[18px] w-[18px]" />
          <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={t.searchPlaceholder} aria-label={t.searchPlaceholder}
            className="min-w-0 flex-1 bg-transparent text-sm leading-[21px] outline-none placeholder:text-muted-foreground" />
          <button type="submit"
            className="rounded-full bg-sunset px-5 py-[9px] text-sm leading-[21px] font-semibold text-sunset-foreground shadow-btn transition hover:brightness-105">
            {t.search}
          </button>
        </form>
        <div className="mt-5 flex flex-wrap gap-2.5">
          <Link to="/" className={btnPrimary}>
            <img src={homeWhite} alt="" aria-hidden className="h-4 w-4" />
            {t.home}
          </Link>
          <Link to="/search" className={btnOutline}>
            <img src={compassDark} alt="" aria-hidden className="h-4 w-4" />
            {t.explore}
          </Link>
        </div>
        <p className="mt-7 text-[13px] leading-[19.5px] font-semibold text-muted-foreground">{t.maybe}</p>
        <ul className="mt-2.5 flex flex-wrap gap-2">
          {shortcuts.map((s) => (
            <li key={s.to}>
              <Link to={s.to}
                className="flex items-center gap-1.5 rounded-full border bg-background px-3.5 py-[7px] text-[13px] leading-[19.5px] font-medium transition hover:border-primary hover:text-primary">
                {s.label}
                <img src={chevronRight} alt="" aria-hidden className="h-[13px] w-[13px]" />
              </Link>
            </li>
          ))}
        </ul>
      </div>
    </section>
  )
}
