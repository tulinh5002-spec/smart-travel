import { useState } from 'react'
import { Link } from 'react-router-dom'
import heroImg from '@/assets/hero.jpg'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import { useForecast, useWeatherSuggestions } from '@/features/weather/api'
import { Icon } from '@/features/weather/icons'
import { clockTime, dayLabel, iconColor, longDate, temp, wmoInfo, type TempUnit } from '@/features/weather/weather'
import type { CurrentWeather, DayForecast, PlaceCard } from '@/shared/api/types'
import { formatPriceFrom, NO_PRICE } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.weather
const card = 'rounded-card border border-border bg-background shadow-card'

/** /weather (PRD US6.1, Figma "08 · Thời tiết Đà Nẵng"). Open-Meteo lỗi: hiện thông báo + "Thử lại" thay cho thời tiết, dự báo và gợi ý. */
export function WeatherPage() {
  const [unit, setUnit] = useState<TempUnit>('C')
  // Ngày ở tiêu đề: lấy một lần khi mở trang
  const [now] = useState(() => new Date())
  const forecast = useForecast()
  const suggestions = useWeatherSuggestions()
  const fc = forecast.data
  const retry = () => {
    void forecast.refetch()
    if (suggestions.isError) void suggestions.refetch()
  }

  return (
    <div className="pb-16">
      <section className="relative overflow-hidden text-primary-foreground">
        <img src={heroImg} alt="" aria-hidden className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-ocean opacity-85" />
        <div className="relative container-page flex flex-wrap items-end justify-between gap-4 pt-10 pb-32 sm:pt-12">
          <div className="min-w-0">
            <p className="text-xs font-bold tracking-[0.12em] uppercase opacity-90">{t.eyebrow}</p>
            <h1 className="mt-2 text-3xl font-bold sm:text-5xl">{longDate(now)}</h1>
            <p className="mt-2 text-sm opacity-90 sm:text-base">
              {fc ? t.updated(clockTime(fc.current.updatedAt)) : t.source}
            </p>
          </div>
          <UnitToggle unit={unit} onChange={setUnit} />
        </div>
      </section>

      <div className="relative container-page -mt-24 space-y-6">
        {forecast.isError ? (
          <ForecastUnavailable onRetry={retry} retrying={forecast.isFetching} />
        ) : (
          <div className="grid grid-cols-1 gap-6 lg:grid-cols-[1.25fr_1fr]">
            {fc ? (
              <CurrentCard current={fc.current} today={fc.days[0]} unit={unit} />
            ) : (
              <div className={`${card} h-72 animate-pulse bg-muted`} aria-busy="true" aria-label={t.loading} />
            )}
            <SuggestionsCard query={suggestions} />
          </div>
        )}

        {fc && <ForecastStrip days={fc.days} unit={unit} />}
      </div>
    </div>
  )
}

function UnitToggle({ unit, onChange }: { unit: TempUnit; onChange: (u: TempUnit) => void }) {
  return (
    <div role="group" aria-label={t.unit} className="flex rounded-full bg-white/20 p-1 backdrop-blur">
      {(['C', 'F'] as const).map((u) => (
        <button key={u} type="button" aria-pressed={unit === u} onClick={() => onChange(u)}
          className={`h-10 w-14 rounded-full text-sm font-semibold transition focus-visible:outline-2 focus-visible:outline-white ${
            unit === u ? 'bg-background text-primary shadow-btn' : 'text-primary-foreground hover:bg-white/10'}`}>
          °{u}
        </button>
      ))}
    </div>
  )
}

function CurrentCard({ current, today, unit }: {
  current: CurrentWeather
  today: DayForecast | undefined
  unit: TempUnit
}) {
  const info = wmoInfo(current.code)
  const rainProb = current.rainProb ?? today?.rainProb ?? null
  const stats = [
    { icon: 'droplet' as const, label: t.rainProb, value: rainProb == null ? '—' : `${rainProb}%` },
    { icon: 'droplet' as const, label: t.humidity, value: `${current.humidity}%` },
    { icon: 'wind' as const, label: t.wind, value: `${Math.round(current.windKmh)} km/h` },
    ...(today ? [{ icon: 'sun' as const, label: t.lowHigh, value: `${temp(today.tMin, unit)}° / ${temp(today.tMax, unit)}°` }] : []),
  ]
  return (
    <section aria-labelledby="weather-now" className={`${card} p-6 sm:p-7`}>
      <h2 id="weather-now" className="sr-only">{t.now}</h2>
      <p className="flex items-center gap-1.5 text-sm text-muted-foreground">
        <Icon name="pin" className="h-4 w-4" />{t.location}
      </p>
      <div className="mt-4 flex items-center gap-5">
        <span className={iconColor(info.icon)}><Icon name={info.icon} className="h-16 w-16 sm:h-20 sm:w-20" /></span>
        <div>
          <p className="text-6xl leading-none font-bold sm:text-7xl">{temp(current.temp, unit)}°</p>
          <p className="mt-2 text-base font-medium">{info.label} · {t.feelsLike(temp(current.feelsLike, unit))}</p>
        </div>
      </div>
      <dl className="mt-6 grid grid-cols-2 gap-3 sm:grid-cols-4">
        {stats.map((st) => (
          <div key={st.label} className="rounded-2xl bg-muted p-3.5">
            <dt className="text-xs text-muted-foreground">
              <Icon name={st.icon} className={`mb-1.5 h-4 w-4 ${st.icon === 'sun' ? 'text-sunset' : 'text-primary'}`} />
              {st.label}
            </dt>
            <dd className="mt-1 text-lg font-bold">{st.value}</dd>
          </div>
        ))}
      </dl>
    </section>
  )
}

function ForecastUnavailable({ onRetry, retrying }: { onRetry: () => void; retrying: boolean }) {
  return (
    <section role="status" className={`${card} flex flex-col justify-center gap-3 p-6 sm:p-7`}>
      <span className="text-muted-foreground"><Icon name="cloud" className="h-12 w-12" /></span>
      <h2 className="text-xl font-semibold">{t.unavailableTitle}</h2>
      <p className="text-sm text-muted-foreground">{t.unavailableBody}</p>
      <button type="button" onClick={onRetry} disabled={retrying}
        className="mt-1 self-start rounded-full border border-primary px-5 py-2 text-sm font-semibold text-primary hover:bg-primary/5 disabled:opacity-60">
        {retrying ? t.retrying : t.retry}
      </button>
    </section>
  )
}

function SuggestionsCard({ query }: { query: ReturnType<typeof useWeatherSuggestions> }) {
  const data = query.data
  const subtitle = !data ? t.suggestHint : data.rainy ? t.todayRainy : t.todayDry
  return (
    <section aria-labelledby="weather-suggest" className={`${card} flex flex-col p-6`}>
      <div className="flex items-start gap-3">
        <span className="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-gradient-ocean text-primary-foreground">
          <Icon name="sparkles" className="h-5 w-5" />
        </span>
        <div>
          <h2 id="weather-suggest" className="text-lg font-semibold">{t.suggestTitle}</h2>
          <p className="text-xs text-muted-foreground">{subtitle}</p>
        </div>
      </div>
      <div className="mt-4 flex-1 space-y-3" aria-busy={query.isPending}>
        {query.isPending && [0, 1, 2].map((i) => <div key={i} className="h-[78px] animate-pulse rounded-2xl bg-muted" />)}
        {query.isError && (
          <p className="text-sm text-muted-foreground">
            {t.suggestError}{' '}
            <button type="button" onClick={() => query.refetch()} className="font-semibold text-primary underline">{t.retry}</button>
          </p>
        )}
        {data && data.places.length === 0 && <p className="text-sm text-muted-foreground">{t.suggestEmpty}</p>}
        {data?.places.map((p) => <SuggestionRow key={p.id} place={p} />)}
      </div>
      <Link to="/chat" className="mt-4 flex items-center justify-center gap-2 rounded-full border border-primary px-5 py-3 text-sm font-semibold text-primary hover:bg-primary/5">
        <Icon name="sparkles" className="h-4 w-4" />{data?.rainy ? t.askAiRain : t.askAi}
      </Link>
    </section>
  )
}

function SuggestionRow({ place }: { place: PlaceCard }) {
  const price = formatPriceFrom(place.priceFrom, place.tags) ?? NO_PRICE
  return (
    <article className="relative flex items-center gap-3 rounded-2xl border border-border p-2.5 pr-4 transition hover:border-primary/40 hover:shadow-soft">
      <PlaceImage src={place.imageUrl} name={place.name} category={place.category}
        className="h-14 w-14 shrink-0 rounded-xl object-cover text-[10px]" />
      <div className="min-w-0 flex-1">
        <h3 className="truncate text-sm font-semibold">
          <Link to={`/places/${place.slug}`} className="after:absolute after:inset-0">{place.name}</Link>
        </h3>
        <p className="truncate text-xs text-muted-foreground">
          {vi.categories[place.category]} · {place.area.name}{place.indoor ? ` · ${t.indoor}` : ''}
        </p>
      </div>
      <p className={`shrink-0 text-sm font-semibold ${price === NO_PRICE ? 'text-muted-foreground' : 'text-primary'}`}>{price}</p>
    </article>
  )
}

function ForecastStrip({ days, unit }: { days: DayForecast[]; unit: TempUnit }) {
  return (
    <section aria-labelledby="weather-7d" className={`${card} p-6`}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 id="weather-7d" className="text-2xl font-bold">{t.forecastTitle(days.length)}</h2>
        <p className="text-xs text-muted-foreground">{t.forecastHint}</p>
      </div>
      <ol className="mt-5 flex snap-x gap-3 overflow-x-auto pb-1 lg:grid lg:grid-cols-7 lg:overflow-visible">
        {days.map((d, i) => {
          const info = wmoInfo(d.code)
          const label = dayLabel(d.date, i)
          return (
            <li key={d.date} aria-current={i === 0 ? 'date' : undefined}
              className={`relative flex min-w-[112px] snap-start flex-col items-center gap-1.5 rounded-2xl border p-4 text-center ${
                i === 0 ? 'border-primary bg-ocean-soft' : 'border-border'}`}>
              <p className="text-base font-semibold">{label.name}</p>
              <p className="text-xs text-muted-foreground">{label.short}</p>
              <span className={`my-1.5 ${iconColor(info.icon)}`}><Icon name={info.icon} className="h-7 w-7" /></span>
              <p className="text-xs font-medium">{info.label}</p>
              <p className="text-lg font-semibold whitespace-nowrap">
                <span className="sr-only">{t.lowHigh} </span>{temp(d.tMin, unit)}° <span className="font-normal text-muted-foreground">/</span> {temp(d.tMax, unit)}°
              </p>
              <p className="flex items-center gap-1 text-xs text-primary">
                <Icon name="droplet" className="h-3 w-3" />
                <span className="sr-only">{t.rainProb} </span>{d.rainProb == null ? '—' : `${d.rainProb}%`}
              </p>
            </li>
          )
        })}
      </ol>
    </section>
  )
}
