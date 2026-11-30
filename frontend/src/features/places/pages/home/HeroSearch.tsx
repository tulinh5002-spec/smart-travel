import { useState, type FormEvent, type ReactNode } from 'react'
import { useNavigate } from 'react-router-dom'
import hero from '@/assets/hero.jpg'
import calendarIcon from '@/assets/figma/icons/calendar.svg'
import checkCircle from '@/assets/figma/icons/check-circle.svg'
import chevronSelect from '@/assets/figma/icons/chevron-select.svg'
import compassIcon from '@/assets/figma/icons/compass.svg'
import mapPin from '@/assets/figma/icons/map-pin.svg'
import searchWhite from '@/assets/figma/icons/search-white.svg'
import sparkles from '@/assets/figma/icons/sparkles-hero.svg'
import walletIcon from '@/assets/figma/icons/wallet.svg'
import { MAX_Q_LENGTH, replaceControlChars } from '@/features/places/searchParams'
import { vi } from '@/shared/i18n/vi'

const vnd = new Intl.NumberFormat('vi-VN')
const BUDGETS = [100_000, 300_000, 500_000, 1_000_000]
const DAYS = [1, 2, 3, 4, 5]

function SearchField({ icon, label, last, children }: { icon: string; label: string; last?: boolean; children: ReactNode }) {
  return (
    <label className={`flex items-center gap-3 px-4 py-3 ${last ? '' : 'border-b md:border-b-0 lg:border-r'}`}>
      <img src={icon} alt="" aria-hidden className="h-5 w-5 shrink-0" />
      <span className="flex min-w-0 flex-1 flex-col">
        <span className="text-xs leading-4 font-semibold text-foreground">{label}</span>
        {children}
      </span>
    </label>
  )
}

function Select({ value, onChange, children }: { value: string; onChange: (v: string) => void; children: ReactNode }) {
  return (
    <span className="relative flex h-5 items-center">
      <select
        value={value}
        onChange={(e) => onChange(e.target.value)}
        className="h-5 w-full cursor-pointer appearance-none bg-transparent pr-6 pl-1 text-sm text-foreground outline-none"
      >
        {children}
      </select>
      <img src={chevronSelect} alt="" aria-hidden className="pointer-events-none absolute right-1 h-1.5 w-2.5" />
    </span>
  )
}

export function HeroSearch() {
  const t = vi.home
  const navigate = useNavigate()
  const [q, setQ] = useState('')
  const [category, setCategory] = useState('')
  const [days, setDays] = useState('')
  const [priceMax, setPriceMax] = useState('')

  function onSubmit(e: FormEvent) {
    e.preventDefault()
    const params = new URLSearchParams()
    // Ký tự điều khiển (vd tab dán vào) thành dấu cách cho URL gọn; /search cũng tự xử lý nếu URL vẫn còn
    const text = replaceControlChars(q).trim()
    if (text) params.set('q', text)
    if (category) params.set('category', category)
    // `days` không lọc kết quả (GET /places không có tham số này); /search chỉ chuyển nó sang planner để điền sẵn.
    if (days) params.set('days', days)
    if (priceMax) params.set('priceMax', priceMax)
    navigate(`/search?${params}`)
  }

  return (
    <section>
      <div className="relative h-[560px] overflow-hidden md:h-[680px]">
        <img src={hero} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-hero" />
        <div className="container-page relative flex h-full flex-col items-start justify-center pb-32">
          <p className="flex items-center gap-2 rounded-full bg-white/15 px-4 py-1.5 text-sm leading-5 text-cloud backdrop-blur-[8px]">
            <img src={sparkles} alt="" aria-hidden className="h-4 w-4" />
            {t.badge}
          </p>
          <h1 className="mt-5 max-w-3xl text-4xl leading-tight font-extrabold tracking-[-1.5px] text-cloud md:text-6xl md:leading-[66px]">
            {t.titleLine1}
            <br />
            {t.titleLine2}
          </h1>
          <p className="mt-5 max-w-xl text-lg leading-7 text-cloud/90">{t.subtitle}</p>
        </div>
      </div>

      <div className="container-page relative z-10 -mt-36">
        <form
          role="search"
          onSubmit={onSubmit}
          className="grid gap-2 rounded-card bg-background p-3 shadow-float md:grid-cols-2 lg:grid-cols-[1fr_1fr_1fr_1fr_auto] lg:gap-0"
        >
          <SearchField icon={mapPin} label={t.search.destination}>
            <input
              value={q}
              maxLength={MAX_Q_LENGTH}
              onChange={(e) => setQ(e.target.value)}
              placeholder={t.search.destinationPlaceholder}
              className="h-5 w-full bg-transparent text-sm text-foreground outline-none placeholder:text-muted-foreground"
            />
          </SearchField>
          <SearchField icon={compassIcon} label={t.search.category}>
            <Select value={category} onChange={setCategory}>
              <option value="">{t.search.allCategories}</option>
              {Object.entries(vi.categories).map(([k, label]) => (
                <option key={k} value={k}>{label}</option>
              ))}
            </Select>
          </SearchField>
          <SearchField icon={calendarIcon} label={t.search.days}>
            <Select value={days} onChange={setDays}>
              <option value="">{t.search.anyDays}</option>
              {DAYS.map((d) => (
                <option key={d} value={d}>{t.search.dayOption(d)}</option>
              ))}
            </Select>
          </SearchField>
          <SearchField icon={walletIcon} label={t.search.budget} last>
            <Select value={priceMax} onChange={setPriceMax}>
              <option value="">{t.search.anyBudget}</option>
              {BUDGETS.map((b) => (
                <option key={b} value={b}>{t.search.budgetOption(`${vnd.format(b)}đ`)}</option>
              ))}
            </Select>
          </SearchField>
          <button
            type="submit"
            className="flex h-14 items-center justify-center gap-2 self-center rounded-3xl bg-sunset px-7 text-base leading-6 font-semibold text-sunset-foreground shadow-btn transition hover:brightness-105 md:col-span-2 lg:col-span-1 lg:ml-1"
          >
            <img src={searchWhite} alt="" aria-hidden className="h-4 w-4" />
            {t.search.submit}
          </button>
        </form>
        <ul className="mx-auto mt-5 flex w-fit flex-col gap-2 rounded-3xl bg-background px-7 py-3 shadow-pop sm:flex-row sm:gap-8 sm:rounded-full">
          {t.promises.map((p) => (
            <li key={p} className="flex items-center gap-2 text-sm leading-5 font-medium">
              <img src={checkCircle} alt="" aria-hidden className="h-4 w-4" />
              {p}
            </li>
          ))}
        </ul>
      </div>
    </section>
  )
}
