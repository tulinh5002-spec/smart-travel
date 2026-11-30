import { useEffect, useRef, useState } from 'react'
import { useNavigate, useSearchParams } from 'react-router-dom'
import calendarIcon from '@/assets/figma/icons/calendar.svg'
import heartIcon from '@/assets/figma/icons/heart.svg'
import sparklesWhite from '@/assets/figma/icons/sparkles-white.svg'
import walletIcon from '@/assets/figma/icons/wallet.svg'
import { resolvePlaceSlugs, useGenerateTrip } from '@/features/planner/api'
import { PlanResult } from '@/features/planner/components/PlanResult'
import {
  StepBudget, StepInterests, StepTitle, StepTravel, StepWhen,
} from '@/features/planner/components/Steps'
import {
  emptyDraft, firstInvalidStep, isoDate, loadDraft, MAX_MUST_INCLUDE, prefillFromSearch, saveDraft, stepErrors,
  stepOfField, STEPS, toTripRequest, type AiDraft, type Field, type FieldErrors, type Step,
} from '@/features/planner/draft'
import { clearPendingSave, loadResult, saveResult } from '@/features/planner/result'
import { ApiError } from '@/shared/api/client'
import type { TripPlan } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.planner.ai
const stepIcons = { 1: calendarIcon, 2: walletIcon, 3: heartIcon } as const
const btnBase = 'inline-flex items-center justify-center gap-2 rounded-full px-6 py-3 font-semibold transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring disabled:cursor-not-allowed disabled:opacity-50'

const FIELDS: readonly string[] = ['startDate', 'endDate', 'days', 'adults', 'children', 'origin', 'budgetVnd',
  'spendLevel', 'interests', 'pace', 'transport', 'lodging.mode', 'lodging.placeId', 'mustInclude', 'exclude', 'notes']

/** Các trường không ảnh hưởng mức ngân sách tối thiểu (422 BUDGET_TOO_LOW). */
const KEEPS_MIN_BUDGET = new Set(['budgetVnd', 'origin', 'notes', 'step'])

/** Ô cần focus khi trường có lỗi (`days` của BE hiển thị ở ô ngày về). */
const inputIdOf = (field: Field) => `f-${field === 'days' ? 'endDate' : field}`

/** /planner/ai (PRD US4.1, Figma 05a–05e): form 4 bước, tự lưu nháp, màn "đang tạo". */
export function AiPlannerPage() {
  const navigate = useNavigate()
  const [searchParams] = useSearchParams()
  const [today] = useState(() => isoDate(new Date()))
  // Tham số URL (từ trang chủ / tìm kiếm) tạo nháp mới; không có thì mở lại nháp đã lưu
  const [prefill] = useState(() => prefillFromSearch(searchParams, today))
  const [draft, setDraft] = useState<AiDraft>(() => prefill?.draft ?? loadDraft() ?? emptyDraft())
  const [errors, setErrors] = useState<FieldErrors>({})
  const [banner, setBanner] = useState<string | null>(null)
  const [minBudgetVnd, setMinBudgetVnd] = useState<number | null>(null)
  // Kết quả gần nhất (sessionStorage): F5 / đăng nhập rồi quay lại vẫn thấy; vào từ link điền sẵn thì bắt đầu form mới
  const [plan, setPlan] = useState<TripPlan | null>(() => (prefill ? null : loadResult()))
  const headingRef = useRef<HTMLHeadingElement>(null)
  const generate = useGenerateTrip()
  const step = draft.step

  // Tự lưu nháp mỗi lần đổi (PRD US4.1)
  useEffect(() => saveDraft(draft), [draft])
  useEffect(() => saveResult(plan), [plan])

  // Điền sẵn: bỏ tham số khỏi URL (F5 không ghi đè nháp đang sửa), tra id cho các slug ?places=
  useEffect(() => {
    if (!prefill) return
    navigate('/planner/ai', { replace: true })
    if (prefill.placeSlugs.length === 0) return
    let alive = true
    void resolvePlaceSlugs(prefill.placeSlugs).then((places) => {
      if (!alive || places.length === 0) return
      setDraft((d) => ({
        ...d,
        mustInclude: [...d.mustInclude, ...places.filter((p) => !d.mustInclude.some((m) => m.id === p.id))]
          .slice(0, MAX_MUST_INCLUDE),
      }))
    })
    return () => {
      alive = false
    }
  }, [prefill, navigate])

  const update = (patch: Partial<AiDraft>) => {
    setDraft((d) => ({ ...d, ...patch }))
    // Sửa trường nào thì bỏ lỗi của trường đó
    setErrors((e) => {
      const next = { ...e }
      for (const k of Object.keys(patch)) delete next[k as Field]
      if ('startDate' in patch || 'endDate' in patch) delete next.days
      if ('lodgingPlace' in patch || 'lodgingMode' in patch) delete next['lodging.placeId']
      return next
    })
    // Mức tối thiểu của BE (không phụ thuộc ngân sách) tính theo ngày, số người, mức chi, phương tiện, lưu trú, địa điểm
    if (Object.keys(patch).some((k) => !KEEPS_MIN_BUDGET.has(k))) setMinBudgetVnd(null)
    setBanner(null)
  }

  const goTo = (next: Step, nextErrors: FieldErrors = {}) => {
    setDraft((d) => ({ ...d, step: next }))
    setErrors(nextErrors)
    const first = Object.keys(nextErrors)[0] as Field | undefined
    // Chờ bước mới render rồi mới focus (ô lỗi đầu tiên, không có thì tiêu đề bước)
    requestAnimationFrame(() => {
      const el = first ? document.getElementById(inputIdOf(first)) : null
      ;(el ?? headingRef.current)?.focus()
    })
  }

  const next = () => {
    const e = stepErrors(draft, step, today)
    if (Object.keys(e).length > 0) goTo(step, e)
    else goTo((step + 1) as Step)
  }

  const submit = () => {
    const bad = firstInvalidStep(draft, today)
    if (bad !== null) {
      goTo(bad, stepErrors(draft, bad, today))
      return
    }
    setBanner(null)
    clearPendingSave() // tạo lịch trình mới: không tự lưu theo cờ của kết quả cũ
    generate.mutate(toTripRequest(draft), {
      onSuccess: setPlan,
      onError: (err) => {
        if (!(err instanceof ApiError)) {
          setBanner(t.errors.network)
          return
        }
        const p = err.problem as ApiError['problem'] & { minBudgetVnd?: unknown }
        if (p.code === 'BUDGET_TOO_LOW' && typeof p.minBudgetVnd === 'number') {
          setMinBudgetVnd(p.minBudgetVnd)
          goTo(2)
          requestAnimationFrame(() => document.getElementById('f-budgetVnd')?.focus())
        } else if (p.status === 400 && p.errors?.length) {
          const known = p.errors.filter((x) => FIELDS.includes(x.field))
          if (known.length === 0) {
            setBanner(`${t.errors.fixField} ${p.errors.map((x) => x.message).join(' ')}`)
            return
          }
          const target = stepOfField(known[0].field)
          const fieldErrors: FieldErrors = {}
          for (const x of known.filter((k) => stepOfField(k.field) === target)) {
            fieldErrors[(x.field === 'days' ? 'endDate' : x.field) as Field] = x.message
          }
          goTo(target, fieldErrors)
          setBanner(t.errors.fixField)
        } else if (p.status === 429) {
          setBanner(t.errors.rateLimited)
        } else {
          setBanner(t.errors.generic)
        }
      },
    })
  }

  if (generate.isPending) return <Generating />
  if (plan) {
    return <PlanResult plan={plan} mustInclude={draft.mustInclude} onEdit={() => {
      clearPendingSave()
      setPlan(null)
    }} />
  }

  const stepTitle = [t.step1.title, t.step2.title, t.step3.title, t.step4.title][step - 1]
  return (
    <div className="container-page pt-12 pb-20 sm:pt-16">
      <header className="mx-auto max-w-4xl text-center">
        <p className="eyebrow">{t.eyebrow}</p>
        <h1 className="mt-3 text-3xl font-bold sm:text-[2.5rem] sm:leading-tight">{t.title}</h1>
        <p className="mt-3 text-muted-foreground sm:text-lg">{t.subtitle}</p>
      </header>

      <div className="mx-auto mt-10 max-w-2xl">
        <ol aria-label={t.progress(step)} className="grid grid-cols-4 gap-2">
          {STEPS.map((s) => (
            <li key={s} aria-current={s === step ? 'step' : undefined}>
              <span className={`block h-1.5 rounded-full ${s <= step ? 'bg-primary' : 'bg-muted'}`} />
              <span className={`mt-2 hidden text-xs sm:block ${s === step ? 'font-semibold text-primary' : 'text-muted-foreground'}`}>
                {s}. {t.steps[s - 1]}
              </span>
            </li>
          ))}
        </ol>
        <p className="mt-2 text-sm font-semibold text-primary sm:hidden">{t.progress(step)} · {t.steps[step - 1]}</p>

        <form noValidate className="mt-6 rounded-card border bg-background p-6 shadow-card sm:p-8"
          onSubmit={(e) => {
            e.preventDefault()
            if (step === 4) submit()
            else next()
          }}>
          <h2 ref={headingRef} tabIndex={-1} className="mb-6 text-xl font-bold outline-none sm:text-2xl">
            <StepTitle icon={step === 4 ? <WindIcon /> : stepIcons[step]}>{stepTitle}</StepTitle>
          </h2>

          {step === 1 && <StepWhen draft={draft} update={update} errors={errors} today={today} />}
          {step === 2 && <StepBudget draft={draft} update={update} errors={errors} minBudgetVnd={minBudgetVnd} />}
          {step === 3 && <StepInterests draft={draft} update={update} errors={errors} />}
          {step === 4 && <StepTravel draft={draft} update={update} errors={errors} />}

          {banner && <p role="alert" className="mt-6 rounded-field bg-destructive/10 px-4 py-3 text-sm text-destructive">{banner}</p>}

          <div className="mt-8 flex items-center justify-between gap-4">
            <button type="button" disabled={step === 1} onClick={() => goTo((step - 1) as Step)}
              className={`${btnBase} border bg-background hover:bg-muted`}>
              {t.back}
            </button>
            {step < 4 ? (
              <button type="submit" className={`${btnBase} bg-primary text-primary-foreground shadow-btn hover:brightness-110`}>
                {t.next}
              </button>
            ) : (
              <button type="submit" className={`${btnBase} bg-sunset text-sunset-foreground shadow-btn hover:brightness-110`}>
                <img src={sparklesWhite} alt="" className="size-4" />
                {t.submit}
              </button>
            )}
          </div>
        </form>
      </div>
    </div>
  )
}

/** Figma 05e */
function Generating() {
  return (
    <div role="status" className="container-page grid min-h-[28rem] place-items-center py-20 text-center">
      <div>
        <span className="mx-auto grid size-16 animate-pulse place-items-center rounded-2xl bg-gradient-ocean shadow-icon motion-reduce:animate-none">
          <img src={sparklesWhite} alt="" className="size-8" />
        </span>
        <p className="mt-6 text-xl font-bold">{t.generating}</p>
        <p className="mt-1 text-muted-foreground">{t.generatingHint}</p>
      </div>
    </div>
  )
}

function WindIcon() {
  return (
    <svg viewBox="0 0 24 24" className="size-5 text-primary" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden>
      <path d="M3 8h10a3 3 0 1 0-3-3M3 12h15a3 3 0 1 1-3 3M3 16h7" />
    </svg>
  )
}
