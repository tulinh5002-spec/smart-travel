import { useEffect, useMemo, useState, type ReactNode } from 'react'
import { Link, useSearchParams } from 'react-router-dom'
import hero from '@/assets/hero.jpg'
import chevronSort from '@/assets/figma/icons/chevron-sort.svg'
import filterIcon from '@/assets/figma/icons/filter.svg'
import { useAreas, usePlaces, usePublicStats, useTags } from '@/features/places/api'
import { Pagination } from '@/features/places/components/Pagination'
import { PlaceCardView } from '@/features/places/components/PlaceCardView'
import { SearchBox } from '@/features/places/components/SearchBox'
import {
  BUDGET_STEPS, CATEGORIES, EMPTY_FILTERS, PAGE_SIZE, RATING_OPTIONS, SORTS, hasFilters, parseFilters, toApiQuery,
  toSearchParams, type SearchFilters,
} from '@/features/places/searchParams'
import { formatVnd } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.search

function Chip({ active, onClick, children }: { active: boolean; onClick: () => void; children: ReactNode }) {
  return (
    <button type="button" aria-pressed={active} onClick={onClick}
      className={`rounded-full border px-3 py-1.5 text-xs leading-4 font-medium transition ${
        active ? 'border-primary bg-primary text-primary-foreground' : 'hover:border-primary hover:text-primary'}`}>
      {children}
    </button>
  )
}

function Group({ title, aside, children }: { title: string; aside?: ReactNode; children: ReactNode }) {
  return (
    <fieldset className="mt-8 min-w-0">
      <legend className="flex w-full items-center justify-between text-sm leading-5 font-semibold">
        <span>{title}</span>
        {aside}
      </legend>
      <div className="mt-3">{children}</div>
    </fieldset>
  )
}

/** Vị trí trên thanh trượt ngân sách gần nhất với priceMax trên URL (giá trị lạ vẫn hiển thị được). */
function budgetIndex(priceMax: number | null): number {
  if (priceMax == null) return BUDGET_STEPS.length - 1
  const i = BUDGET_STEPS.findIndex((s) => s != null && s >= priceMax)
  return i === -1 ? BUDGET_STEPS.length - 1 : i
}

function Filters({ f, update }: { f: SearchFilters; update: (patch: Partial<SearchFilters>) => void }) {
  const { data: areas } = useAreas()
  const { data: tags } = useTags()
  const toggleTag = (slug: string) =>
    update({ tags: f.tags.includes(slug) ? f.tags.filter((s) => s !== slug) : [...f.tags, slug] })
  return (
    <>
      <Group title={t.category}>
        <div className="flex flex-wrap gap-2">
          {CATEGORIES.map((c) => (
            <Chip key={c} active={f.category === c} onClick={() => update({ category: f.category === c ? null : c })}>
              {vi.categories[c]}
            </Chip>
          ))}
        </div>
      </Group>
      <Group title={t.area}>
        <span className="relative flex">
          <select aria-label={t.area} value={f.area ?? ''} onChange={(e) => update({ area: e.target.value || null })}
            className="h-10 w-full cursor-pointer appearance-none rounded-full border bg-background pr-9 pl-4 text-sm outline-none focus:border-primary">
            <option value="">{t.allAreas}</option>
            {areas?.map((a) => <option key={a.slug} value={a.slug}>{a.name}</option>)}
          </select>
          <img src={chevronSort} alt="" aria-hidden className="pointer-events-none absolute top-1/2 right-4 h-1.5 w-2.5 -translate-y-1/2" />
        </span>
      </Group>
      <Group title={t.tags}>
        <div className="flex flex-wrap gap-2">
          {tags?.map((tag) => (
            <Chip key={tag.slug} active={f.tags.includes(tag.slug)} onClick={() => toggleTag(tag.slug)}>{tag.name}</Chip>
          ))}
        </div>
      </Group>
      <Group title={t.budget} aside={
        <span className="font-semibold text-primary">{f.priceMax == null ? t.noLimit : formatVnd(f.priceMax)}</span>}>
        <input type="range" aria-label={t.budget} min={0} max={BUDGET_STEPS.length - 1} step={1}
          value={budgetIndex(f.priceMax)}
          aria-valuetext={f.priceMax == null ? t.noLimit : formatVnd(f.priceMax)}
          onChange={(e) => update({ priceMax: BUDGET_STEPS[Number(e.target.value)] ?? null })}
          className="h-1.5 w-full cursor-pointer accent-primary" />
        <div className="mt-2 flex justify-between text-xs leading-4 text-muted-foreground">
          <span>{t.budgetMin}</span>
          <span>{t.budgetMax}</span>
        </div>
      </Group>
      <Group title={t.rating}>
        <div className="flex flex-wrap gap-2">
          <Chip active={f.ratingMin == null} onClick={() => update({ ratingMin: null })}>{t.anyRating}</Chip>
          {RATING_OPTIONS.map((r) => (
            <Chip key={r} active={f.ratingMin === r} onClick={() => update({ ratingMin: f.ratingMin === r ? null : r })}>
              {t.ratingOption(r)}
            </Chip>
          ))}
        </div>
      </Group>
    </>
  )
}

export function SearchPage() {
  const [params, setParams] = useSearchParams()
  const f = useMemo(() => parseFilters(params), [params])
  const { data, isPending, isError, isPlaceholderData, refetch } = usePlaces(toApiQuery(f))
  const { data: stats } = usePublicStats()
  const { data: tags } = useTags()
  const tagNames = useMemo(() => new Map(tags?.map((x) => [x.slug, x.name])), [tags])
  const [filtersOpen, setFiltersOpen] = useState(false)
  const days = params.get('days')

  // Đổi bộ lọc thì về trang 1; đổi trang thì cuộn lên đầu danh sách.
  function update(patch: Partial<SearchFilters>) {
    const next = { ...f, page: 1, ...patch }
    // Đổi bộ lọc/trang không phải sang trang mới: giữ vị trí cuộn (ScrollRestoration), trang thì tự cuộn tới danh sách
    setParams(toSearchParams(next, params), { preventScrollReset: true })
    if ('page' in patch) document.getElementById('results')?.scrollIntoView({ behavior: 'smooth', block: 'start' })
  }

  const totalPages = data ? Math.ceil(data.total / PAGE_SIZE) : 0

  // Link cũ / gõ tay ?page=9 khi chỉ có 2 trang: về trang 1 (replace) thay vì báo "không tìm thấy".
  const pageOutOfRange = !!data && !isPlaceholderData && data.total > 0 && data.items.length === 0 && f.page > 1
  useEffect(() => {
    if (pageOutOfRange) setParams(toSearchParams({ ...f, page: 1 }, params), { replace: true, preventScrollReset: true })
  }, [pageOutOfRange, f, params, setParams])

  return (
    <div>
      <section className="relative h-72 overflow-hidden">
        <img src={hero} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-hero" />
        <div className="container-page relative flex h-full flex-col justify-center pb-6 text-cloud">
          <p className="text-sm leading-5 opacity-80">
            <Link to="/" className="hover:underline">{vi.nav.home}</Link> / {vi.nav.explore}
          </p>
          <h1 className="mt-2 text-4xl leading-tight font-extrabold md:text-5xl md:leading-[48px]">{t.title}</h1>
          {stats && <p className="mt-2 max-w-xl text-base leading-6 opacity-90">{t.subtitle(stats.places)}</p>}
        </div>
      </section>

      <div className="container-page relative z-20 -mt-8">
        <SearchBox initial={f.q} onSubmit={(q) => update({ q })} />
      </div>

      <div className="container-page mt-10 grid gap-8 lg:grid-cols-[280px_1fr]">
        <aside className="self-start rounded-3xl border bg-background p-6 shadow-btn" aria-label={t.filters}>
          <div className="flex items-center justify-between">
            <h2 className="flex items-center gap-2 text-base leading-6 font-semibold">
              <img src={filterIcon} alt="" aria-hidden className="h-4 w-4" />
              {t.filters}
            </h2>
            <div className="flex items-center gap-4">
              <button type="button" onClick={() => setParams(toSearchParams({ ...EMPTY_FILTERS, q: f.q }, params), { preventScrollReset: true })}
                className="text-xs leading-4 font-semibold text-primary hover:underline">{t.reset}</button>
              <button type="button" aria-expanded={filtersOpen} onClick={() => setFiltersOpen(!filtersOpen)}
                className="text-xs leading-4 font-semibold text-primary lg:hidden">
                {filtersOpen ? '▲' : '▼'} {t.showFilters}
              </button>
            </div>
          </div>
          <div className={`${filtersOpen ? 'block' : 'hidden'} lg:block`}>
            <Filters f={f} update={update} />
          </div>
        </aside>

        <section id="results" className="min-w-0 scroll-mt-24" aria-busy={isPending || isPlaceholderData}>
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="text-sm leading-5 text-muted-foreground" aria-live="polite">
              {data && <>{t.found[0]}<b className="font-bold text-foreground">{data.total}</b>{t.found[1]}</>}
            </p>
            <span className="relative flex">
              <select aria-label={t.sortLabel} value={f.sort} onChange={(e) => update({ sort: e.target.value as SearchFilters['sort'] })}
                className="h-[38px] cursor-pointer appearance-none rounded-full border bg-background pr-10 pl-5 text-sm outline-none focus:border-primary">
                {SORTS.map((s) => <option key={s} value={s}>{t.sorts[s]}</option>)}
              </select>
              <img src={chevronSort} alt="" aria-hidden className="pointer-events-none absolute top-1/2 right-4 h-1.5 w-2.5 -translate-y-1/2" />
            </span>
          </div>

          {days && (
            <Link to={`/planner?days=${encodeURIComponent(days)}`}
              className="mt-4 inline-flex rounded-full bg-sunset px-5 py-2.5 text-sm font-semibold text-sunset-foreground shadow-btn hover:brightness-105">
              {t.planWithDays(days)}
            </Link>
          )}

          {isError && !data ? (
            <div className="mt-6 rounded-3xl border p-10 text-center">
              <p className="text-muted-foreground">{t.error}</p>
              <button type="button" onClick={() => void refetch()} className="mt-4 font-semibold text-primary hover:underline">{t.retry}</button>
            </div>
          ) : data && data.total === 0 ? (
            <div className="mt-6 rounded-3xl border p-10 text-center">
              <p className="text-lg font-semibold">{t.emptyTitle}</p>
              <p className="mt-2 text-sm text-muted-foreground">{t.emptyBody}</p>
              {(hasFilters(f) || f.q) && (
                <button type="button" onClick={() => setParams(toSearchParams(EMPTY_FILTERS, params), { preventScrollReset: true })}
                  className="mt-5 rounded-full border px-5 py-2 text-sm font-semibold hover:border-primary hover:text-primary">
                  {t.clearFilters}
                </button>
              )}
            </div>
          ) : (
            <div className={`mt-6 grid gap-6 sm:grid-cols-2 xl:grid-cols-3 ${isPlaceholderData ? 'opacity-60' : ''}`}>
              {/* Còn kết quả nhưng trang này rỗng (?page vượt, đang chuyển về trang 1) → khung chờ thay vì lưới trống */}
              {data && data.items.length > 0
                ? data.items.map((p) => <PlaceCardView key={p.id} place={p} tagNames={tagNames} />)
                : Array.from({ length: 6 }, (_, i) => (
                    <div key={i} className="h-[380px] animate-pulse rounded-3xl bg-muted" aria-hidden />
                  ))}
            </div>
          )}

          <Pagination page={f.page} totalPages={totalPages} onChange={(page) => update({ page })} />
        </section>
      </div>
    </div>
  )
}
