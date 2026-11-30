import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'
import bana from '@/assets/bana.jpg'
import botAvatar from '@/assets/figma/icons/bot-avatar.svg'
import botWhite from '@/assets/figma/icons/bot-white.svg'
import checkPlan from '@/assets/figma/icons/check-plan.svg'
import checkTurquoise from '@/assets/figma/icons/check-turquoise.svg'
import chevronFaq from '@/assets/figma/icons/chevron-faq.svg'
import cloudSun from '@/assets/figma/icons/cloud-sun.svg'
import languages from '@/assets/figma/icons/languages.svg'
import shieldWhite from '@/assets/figma/icons/shield-white.svg'
import sparklesWhite from '@/assets/figma/icons/sparkles-white.svg'
import star from '@/assets/figma/icons/star.svg'
import walletWhite from '@/assets/figma/icons/wallet-white.svg'
import zap from '@/assets/figma/icons/zap.svg'
import { useAuth } from '@/features/auth/AuthContext'
import { usePublicStats } from '@/features/places/api'
import { vi } from '@/shared/i18n/vi'

const t = vi.home

function SectionHeading({ eyebrow, title, light, center }: { eyebrow: string; title: string; light?: boolean; center?: boolean }) {
  return (
    <div className={center ? 'text-center' : ''}>
      <p className="eyebrow">{eyebrow}</p>
      <h2 className={`mt-2 text-3xl font-bold tracking-tight md:text-4xl ${light ? 'text-cloud' : 'text-foreground'}`}>{title}</h2>
    </div>
  )
}

function Bubble({ mine, children }: { mine?: boolean; children: ReactNode }) {
  return mine ? (
    <div className="mt-4 flex justify-end">
      <p className="max-w-md rounded-3xl rounded-br-xl bg-primary px-4 py-3 text-sm leading-5 text-primary-foreground">{children}</p>
    </div>
  ) : (
    <div className="mt-4 max-w-md rounded-3xl rounded-bl-xl bg-muted px-4 py-3 text-sm leading-5 text-foreground">{children}</div>
  )
}

/** Giới thiệu trợ lý AI kèm khung hội thoại minh hoạ (frame 01, khối "Trợ lý du lịch AI"). */
export function AiIntroSection() {
  const a = t.ai
  return (
    <section className="container-page mt-24 grid items-center gap-12 lg:grid-cols-2">
      <div>
        <SectionHeading eyebrow={a.eyebrow} title={a.title} />
        <p className="mt-4 text-base leading-6 text-muted-foreground">{a.body}</p>
        <ul className="mt-6 space-y-3">
          {a.points.map((p) => (
            <li key={p} className="flex gap-3 text-base leading-6">
              <img src={checkTurquoise} alt="" aria-hidden className="mt-0.5 h-5 w-5 shrink-0" />
              {p}
            </li>
          ))}
        </ul>
        <Link to="/chat"
          className="mt-8 inline-flex h-12 items-center gap-2 rounded-full bg-primary px-6 text-base leading-6 font-semibold text-primary-foreground shadow-btn transition hover:brightness-110">
          <img src={botWhite} alt="" aria-hidden className="h-5 w-5" />
          {a.cta}
        </Link>
      </div>
      <div aria-hidden className="rounded-card bg-gradient-ocean p-1.5 shadow-float">
        <div className="rounded-[22.4px] bg-background p-6">
          <div className="flex items-center gap-3 border-b pb-4">
            <span className="grid h-10 w-10 place-items-center rounded-full bg-gradient-ocean">
              <img src={botAvatar} alt="" className="h-5 w-5" />
            </span>
            <span>
              <span className="block text-base leading-6 font-semibold">{a.botName}</span>
              <span className="block text-xs leading-4 text-turquoise">{a.demoLabel}</span>
            </span>
          </div>
          <Bubble mine>{a.question}</Bubble>
          <Bubble>
            <span className="block">{a.answerIntro}</span>
            {a.answerItems.map((it, i) => (
              <span key={it.name} className="block">
                {i + 1}. <b>{it.name}</b>{it.rest}
              </span>
            ))}
            <span className="block">{a.answerOutro}</span>
          </Bubble>
          <div className="mt-4 flex flex-wrap gap-2">
            {a.chips.map((c) => (
              <span key={c} className="rounded-full border px-3 py-1.5 text-xs leading-4 text-muted-foreground">{c}</span>
            ))}
          </div>
        </div>
      </div>
    </section>
  )
}

/** Xem trước lập lịch trình (khối navy). Số liệu chỉ là ví dụ minh hoạ, có ghi chú rõ. */
export function PlannerPreviewSection() {
  const p = t.planner
  return (
    <section className="container-page mt-24">
      {/* grid-cols-1 (= minmax(0,1fr)): không có nó cột tự rộng theo min-content của dòng truncate → tràn ngang ở mobile */}
      <div className="grid grid-cols-1 gap-10 overflow-hidden rounded-card bg-navy p-8 md:p-12 lg:grid-cols-[5fr_6fr]">
        <div>
          <SectionHeading eyebrow={p.eyebrow} title={p.title} light />
          <p className="mt-4 text-base leading-6 text-cloud/75">{p.body}</p>
          <Link to="/planner"
            className="mt-8 inline-flex h-12 items-center gap-2 rounded-full bg-sunset px-6 text-base leading-6 font-semibold text-sunset-foreground transition hover:brightness-105">
            <img src={sparklesWhite} alt="" aria-hidden className="h-5 w-5" />
            {p.cta}
          </Link>
        </div>
        <div>
          <ol className="space-y-3">
            {p.days.map((d, i) => (
              <li key={d.route} className="flex items-center gap-4 rounded-3xl bg-cloud/10 p-4">
                <span className="grid h-12 w-12 shrink-0 place-items-center rounded-[20px] bg-turquoise text-sm leading-5 font-bold text-navy">{i + 1}</span>
                <span className="min-w-0 flex-1">
                  <span className="block text-xs leading-4 text-cloud/60">{p.dayLabel(i + 1)}</span>
                  <span className="block truncate text-base leading-6 font-medium text-cloud">{d.route}</span>
                </span>
                <span className="text-sm leading-5 font-semibold text-sunset">{d.cost}</span>
              </li>
            ))}
          </ol>
          <div className="mt-3 flex justify-between rounded-3xl border border-cloud/20 p-4 text-sm leading-5">
            <span className="text-cloud/75">{p.totalLabel}</span>
            <span className="font-bold text-cloud">{p.total}</span>
          </div>
          <p className="mt-3 text-xs leading-4 text-cloud/60">{p.note}</p>
        </div>
      </div>
    </section>
  )
}

const WHY_ICONS = [zap, walletWhite, languages, cloudSun]

/** "Vì sao chọn chúng tôi" + dòng số liệu thật từ GET /stats/public (PRD 1.3: không ghi số giả định). */
export function WhySection() {
  const w = t.why
  const { data: stats } = usePublicStats()
  const figures = stats
    ? [[stats.places, w.stats.places], [stats.foodPlaces, w.stats.foodPlaces], [stats.tags, w.stats.tags], [stats.categories, w.stats.categories]] as const
    : null
  return (
    <section className="mt-24 bg-ocean-soft py-20">
      <div className="container-page">
        <SectionHeading eyebrow={w.eyebrow} title={w.title} />
        <div className="mt-10 grid gap-6 sm:grid-cols-2 lg:grid-cols-4">
          {w.items.map((it, i) => (
            <div key={it.title} className="rounded-3xl bg-background p-6 shadow-btn">
              <span className="grid h-12 w-12 place-items-center rounded-[20px] bg-gradient-ocean">
                <img src={WHY_ICONS[i]} alt="" aria-hidden className="h-6 w-6" />
              </span>
              <h3 className="mt-5 text-base leading-6 font-semibold">{it.title}</h3>
              <p className="mt-2 text-sm leading-5 text-muted-foreground">{it.body}</p>
            </div>
          ))}
        </div>
        {/* Không có số liệu (API lỗi) thì ẩn cả dòng thay vì hiện số đoán */}
        {figures && (
          <dl className="mt-12 grid grid-cols-2 gap-6 lg:grid-cols-4">
            {figures.map(([n, label]) => (
              <div key={label} className="flex flex-col-reverse items-center text-center">
                <dt className="text-sm leading-5 text-muted-foreground">{label}</dt>
                <dd className="text-3xl leading-9 font-extrabold text-primary">{n.toLocaleString('vi-VN')}</dd>
              </div>
            ))}
          </dl>
        )}
      </div>
    </section>
  )
}

/** Giới thiệu gói AI (chỉ giao diện, PRD E8). */
export function PricingSection() {
  const { user } = useAuth()
  const p = t.pricing
  // Đã đăng nhập thì đang dùng gói Free rồi: nút Free dẫn vào lập lịch trình thay vì /register (trang đó sẽ đẩy về trang chủ).
  const freeHref = user ? '/planner' : '/register'
  return (
    <section className="container-page mt-24">
      <SectionHeading eyebrow={p.eyebrow} title={p.title} center />
      <div className="mx-auto mt-10 grid max-w-5xl gap-6 md:grid-cols-3">
        {p.plans.map((plan, i) => {
          const featured = i === 1
          return (
            <div key={plan.name}
              className={`relative flex flex-col rounded-card border bg-background p-7 ${featured ? 'border-primary shadow-float md:-translate-y-3' : 'shadow-btn'}`}>
              {featured && (
                <span className="absolute -top-3 left-1/2 -translate-x-1/2 rounded-full bg-sunset px-3 py-1 text-xs leading-4 font-semibold whitespace-nowrap text-sunset-foreground">
                  {p.popular}
                </span>
              )}
              <h3 className="text-lg leading-7 font-bold">{plan.name}</h3>
              <p className="text-sm leading-5 text-muted-foreground">{plan.subtitle}</p>
              <p className="mt-5">
                <span className="text-4xl leading-10 font-extrabold">{plan.price}</span>
                <span className="text-sm leading-5 text-muted-foreground">{p.perMonth}</span>
              </p>
              <ul className="mt-6 flex-1 space-y-3">
                {plan.features.map((f) => (
                  <li key={f} className="flex gap-2 text-sm leading-5">
                    <img src={checkPlan} alt="" aria-hidden className="h-4 w-4 shrink-0" />
                    {f}
                  </li>
                ))}
              </ul>
              <Link to={i === 0 ? freeHref : '/pricing'}
                className={`mt-7 flex h-12 items-center justify-center rounded-full text-base leading-6 font-semibold transition ${featured ? 'bg-primary text-primary-foreground hover:brightness-110' : 'border hover:border-primary hover:text-primary'}`}>
                {plan.cta}
              </Link>
            </div>
          )
        })}
      </div>
      <p className="mt-6 text-center text-sm leading-5 text-muted-foreground">{p.note}</p>
    </section>
  )
}

/** Câu hỏi thường gặp (accordion) + khối kêu gọi hành động. */
export function FaqCtaSection() {
  const { user } = useAuth()
  const f = t.faq
  const c = t.cta
  return (
    <section className="container-page mt-24 grid gap-12 lg:grid-cols-2">
      <div>
        <SectionHeading eyebrow={f.eyebrow} title={f.title} />
        <div className="mt-6">
          {f.items.map((it) => (
            <details key={it.q} className="group border-b">
              <summary className="flex cursor-pointer list-none items-center justify-between gap-4 py-4 text-sm leading-5 font-semibold [&::-webkit-details-marker]:hidden">
                {it.q}
                <img src={chevronFaq} alt="" aria-hidden className="h-4 w-4 shrink-0 transition group-open:rotate-180" />
              </summary>
              <p className="pb-4 text-sm leading-6 text-muted-foreground">{it.a}</p>
            </details>
          ))}
        </div>
      </div>
      <div className="relative flex min-h-96 flex-col justify-end self-start overflow-hidden rounded-card p-8">
        <img src={bana} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-fade" />
        <div className="relative">
          <div className="flex gap-1" aria-hidden>
            {[0, 1, 2, 3, 4].map((i) => <img key={i} src={star} alt="" className="h-4 w-4" />)}
          </div>
          <h3 className="mt-3 text-2xl leading-9 font-bold text-cloud md:text-3xl">{c.title}</h3>
          <p className="mt-2 text-base leading-6 text-cloud/85">{c.body}</p>
          <div className="mt-6 flex flex-wrap gap-3">
            <Link to="/search" className="rounded-full bg-sunset px-6 py-3 text-base leading-6 font-semibold text-sunset-foreground transition hover:brightness-105">
              {c.explore}
            </Link>
            {!user && (
              <Link to="/register"
                className="flex items-center gap-2 rounded-full bg-white/20 px-6 py-3 text-base leading-6 font-semibold text-cloud backdrop-blur-[8px] transition hover:bg-white/30">
                <img src={shieldWhite} alt="" aria-hidden className="h-4 w-4" />
                {c.register}
              </Link>
            )}
          </div>
        </div>
      </div>
    </section>
  )
}
