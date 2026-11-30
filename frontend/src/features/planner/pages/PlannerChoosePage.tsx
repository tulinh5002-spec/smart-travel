import { useState, type ReactNode } from 'react'
import { Link, useLocation } from 'react-router-dom'
import banaImg from '@/assets/bana.jpg'
import hoianImg from '@/assets/hoian.jpg'
import checkIcon from '@/assets/figma/icons/check-turquoise.svg'
import clockIcon from '@/assets/figma/icons/clock.svg'
import sparklesWhite from '@/assets/figma/icons/sparkles-white.svg'
import { hasProgress, loadDraft, tripDays, type AiDraft } from '@/features/planner/draft'
import { vi } from '@/shared/i18n/vi'

const t = vi.planner.choose

/** /planner (PRD US4.0, Figma 07a): chọn "Tự lập" hoặc "Nhờ AI lập"; có nháp thì hiện thanh "Tiếp tục chỉnh sửa". */
export function PlannerChoosePage() {
  // Tham số điền sẵn (?days, ?places từ trang chủ / tìm kiếm) chuyển tiếp sang form AI
  const { search } = useLocation()
  const [draft] = useState(() => {
    const d = loadDraft()
    return d && hasProgress(d) ? d : null
  })

  return (
    <div className="container-page pt-12 pb-20 sm:pt-16">
      <header className="mx-auto max-w-4xl text-center">
        <p className="eyebrow">{t.eyebrow}</p>
        <h1 className="mt-3 text-3xl font-bold sm:text-[2.5rem] sm:leading-tight">{t.title}</h1>
        <p className="mt-3 text-muted-foreground sm:text-lg">{t.subtitle}</p>
      </header>

      <div className="mx-auto mt-10 grid max-w-5xl grid-cols-1 gap-6 md:grid-cols-2">
        <ModeCard
          image={hoianImg} copy={t.manual} to="/planner/manual" ctaClass="bg-primary text-primary-foreground"
          icon={<GridIcon />}
        />
        <ModeCard
          image={banaImg} copy={t.ai} to={`/planner/ai${search}`} highlighted
          ctaClass="bg-sunset text-sunset-foreground" icon={<img src={sparklesWhite} alt="" className="size-6" />}
        />
      </div>

      {draft && <DraftBar draft={draft} />}
    </div>
  )
}

interface ModeCopy {
  badge: string
  title: string
  desc: string
  points: readonly string[]
  time: string
  cta: string
}

function ModeCard({ image, copy, to, highlighted = false, ctaClass, icon }: {
  image: string
  copy: ModeCopy
  to: string
  highlighted?: boolean
  ctaClass: string
  icon: ReactNode
}) {
  return (
    <article className={`flex flex-col overflow-hidden rounded-card bg-background shadow-card ${
      highlighted ? 'border-2 border-primary' : 'border border-border'}`}>
      <div className="relative h-48">
        <img src={image} alt="" className="h-full w-full object-cover" />
        <span className={`absolute top-4 left-4 rounded-full px-3 py-1 text-xs font-semibold ${
          highlighted ? 'bg-sunset text-sunset-foreground' : 'bg-background/90 text-foreground'}`}>
          {copy.badge}
        </span>
        <span className="absolute -bottom-6 left-6 grid size-14 place-items-center rounded-2xl border-4 border-background bg-gradient-ocean text-primary-foreground shadow-icon">
          {icon}
        </span>
      </div>
      <div className="flex flex-1 flex-col px-6 pt-10 pb-6">
        <h2 className="text-2xl font-bold">{copy.title}</h2>
        <p className="mt-2 text-muted-foreground">{copy.desc}</p>
        <ul className="mt-5 space-y-3">
          {copy.points.map((p) => (
            <li key={p} className="flex items-start gap-3 text-sm">
              <img src={checkIcon} alt="" className="mt-0.5 size-4 shrink-0" />
              {p}
            </li>
          ))}
        </ul>
        <div className="mt-auto flex items-center justify-between gap-4 pt-8">
          <span className="flex items-center gap-2 text-sm text-muted-foreground">
            <img src={clockIcon} alt="" className="size-4" />
            {copy.time}
          </span>
          <Link to={to}
            className={`inline-flex items-center gap-2 rounded-full px-7 py-3.5 font-semibold shadow-btn transition hover:brightness-110 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring ${ctaClass}`}>
            {copy.cta}
            <span aria-hidden>›</span>
          </Link>
        </div>
      </div>
    </article>
  )
}

function DraftBar({ draft }: { draft: AiDraft }) {
  const days = tripDays(draft.startDate, draft.endDate)
  const parts = [
    draft.savedAt ? t.draftSaved(new Date(draft.savedAt).toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })) : null,
    days ? t.draftDays(days) : null,
    t.draftPeople(draft.adults, draft.children),
  ].filter(Boolean)
  return (
    <section aria-label={t.draftContinue}
      className="mx-auto mt-8 flex max-w-5xl flex-wrap items-center gap-4 rounded-card bg-ocean-soft px-6 py-5">
      <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-gradient-ocean text-primary-foreground">
        <RouteIcon />
      </span>
      <div className="min-w-0 flex-1">
        <p className="font-semibold">{t.draftTitle(t.draftName(days))}</p>
        <p className="text-sm text-muted-foreground">{parts.join(' · ')}</p>
      </div>
      <Link to="/planner/ai"
        className="rounded-full border border-border bg-background px-5 py-2.5 text-sm font-semibold shadow-btn hover:bg-muted focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring">
        {t.draftContinue}
      </Link>
    </section>
  )
}

function GridIcon() {
  return (
    <svg viewBox="0 0 24 24" className="size-6" fill="currentColor" aria-hidden>
      {[7, 12, 17].flatMap((y) => [9, 15].map((x) => <circle key={`${x}-${y}`} cx={x} cy={y} r="1.6" />))}
    </svg>
  )
}

function RouteIcon() {
  return (
    <svg viewBox="0 0 24 24" className="size-5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden>
      <circle cx="6" cy="19" r="2.5" />
      <circle cx="18" cy="5" r="2.5" />
      <path d="M8.5 19H17a3.5 3.5 0 0 0 0-7H7a3.5 3.5 0 0 1 0-7h8.5" />
    </svg>
  )
}
