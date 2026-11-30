import type { ReactNode } from 'react'
import pinIcon from '@/assets/figma/icons/map-pin-16.svg'
import { useTags } from '@/features/places/api'
import { isVisitCategory, useHotels } from '@/features/planner/api'
import {
  boxClass, Chip, Counter, FieldError, inputClass, OptionCards, PlacePicker,
} from '@/features/planner/components/fields'
import {
  addDays, MAX_DAYS, MAX_EXCLUDE, MAX_FUTURE_DAYS, MAX_INTERESTS, MAX_MUST_INCLUDE, MAX_PEOPLE, NOTES_MAX, ORIGIN_MAX, tripDays,
  type AiDraft, type FieldErrors,
} from '@/features/planner/draft'
import type { LodgingMode, Pace, SpendLevel, Transport } from '@/shared/api/types'
import { formatVnd } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.planner.ai

export interface StepProps {
  draft: AiDraft
  update: (patch: Partial<AiDraft>) => void
  errors: FieldErrors
}

/** Thuộc tính a11y cho ô có thể báo lỗi. */
const invalid = (id: string, error?: string) =>
  error ? { 'aria-invalid': true as const, 'aria-describedby': `${id}-error` } : {}

export function StepTitle({ icon, children }: { icon: string | ReactNode; children: string }) {
  return (
    <span className="flex items-center gap-3">
      {typeof icon === 'string' ? <img src={icon} alt="" className="size-5" /> : icon}
      {children}
    </span>
  )
}

// ---------------------------------------------------------------- bước 1 (Figma 05a)

export function StepWhen({ draft, update, errors, today }: StepProps & { today: string }) {
  const s = t.step1
  const days = tripDays(draft.startDate, draft.endDate)
  const setStart = (startDate: string) => {
    // Giữ độ dài chuyến khi đổi ngày đi; chưa có ngày về hợp lệ thì gợi ý 3 ngày
    const length = days && days <= MAX_DAYS ? days : 3
    update({ startDate, endDate: startDate ? addDays(startDate, length - 1) : draft.endDate })
  }
  return (
    <div className="space-y-5">
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <div>
          <label className={`${boxClass} block ${errors.startDate ? 'border-destructive' : ''}`}>
            <span className="text-sm font-medium text-muted-foreground">{s.start}</span>
            <input id="f-startDate" type="date" min={today} max={addDays(today, MAX_FUTURE_DAYS)} value={draft.startDate} required
              className={inputClass} {...invalid('f-startDate', errors.startDate)}
              onChange={(e) => setStart(e.target.value)} />
          </label>
          <FieldError id="f-startDate-error" message={errors.startDate} />
        </div>
        <div>
          <label className={`${boxClass} block ${errors.endDate ? 'border-destructive' : ''}`}>
            <span className="text-sm font-medium text-muted-foreground">{s.end}</span>
            <input id="f-endDate" type="date" min={draft.startDate || today}
              max={draft.startDate ? addDays(draft.startDate, MAX_DAYS - 1) : undefined}
              value={draft.endDate} required className={inputClass} {...invalid('f-endDate', errors.endDate)}
              onChange={(e) => update({ endDate: e.target.value })} />
          </label>
          <FieldError id="f-endDate-error" message={errors.endDate} />
        </div>
      </div>
      <p className="text-muted-foreground" aria-live="polite">
        {days && days <= MAX_DAYS ? s.length(days) : s.lengthHint}
      </p>
      <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">
        <Counter id="f-adults" label={s.adults} value={draft.adults} min={1} max={MAX_PEOPLE}
          onChange={(adults) => update({ adults })} error={errors.adults} />
        <Counter id="f-children" label={s.children} value={draft.children} min={0} max={MAX_PEOPLE}
          onChange={(children) => update({ children })} error={errors.children} />
      </div>
      <div>
        <label className={`${boxClass} block ${errors.origin ? 'border-destructive' : ''}`}>
          <span className="flex items-center gap-1.5 text-sm font-medium text-muted-foreground">
            <img src={pinIcon} alt="" className="size-4" />
            {s.origin}
          </span>
          <input id="f-origin" type="text" value={draft.origin} maxLength={ORIGIN_MAX} autoComplete="address-level2"
            placeholder={s.originPlaceholder} className={inputClass} {...invalid('f-origin', errors.origin)}
            onChange={(e) => update({ origin: e.target.value })} />
        </label>
        <FieldError id="f-origin-error" message={errors.origin} />
      </div>
    </div>
  )
}

// ---------------------------------------------------------------- bước 2 (Figma 05b)

const BUDGET_PRESETS = [2_000_000, 3_500_000, 5_000_000, 8_000_000, 15_000_000]

export function StepBudget({ draft, update, errors, minBudgetVnd }: StepProps & { minBudgetVnd: number | null }) {
  const s = t.step2
  const levels = (Object.keys(s.levels) as SpendLevel[]).map((value) => ({
    value, title: s.levels[value][0], desc: s.levels[value][1],
  }))
  // Gợi ý mức tối thiểu (422) giữ khi sửa ngân sách, chỉ ẩn khi ngân sách đã đủ
  const showMin = minBudgetVnd !== null && !errors.budgetVnd && (draft.budgetVnd ?? 0) < minBudgetVnd
  return (
    <div className="space-y-5">
      <div>
        <label className={`${boxClass} block ${errors.budgetVnd || showMin ? 'border-destructive' : ''}`}>
          <span className="text-sm font-medium text-muted-foreground">{s.budget}</span>
          <input id="f-budgetVnd" type="text" inputMode="numeric" autoComplete="off" maxLength={14}
            value={draft.budgetVnd === null ? '' : String(draft.budgetVnd)} placeholder={s.budgetPlaceholder}
            className={`${inputClass} text-xl font-semibold`}
            {...invalid('f-budgetVnd', errors.budgetVnd ?? (showMin ? 'min' : undefined))}
            onChange={(e) => {
              const digits = e.target.value.replace(/\D/g, '').replace(/^0+(?=\d)/, '')
              update({ budgetVnd: digits ? Number(digits) : null })
            }} />
        </label>
        {draft.budgetVnd !== null && draft.budgetVnd > 0 && !errors.budgetVnd && (
          <p className="mt-1.5 text-sm text-muted-foreground">{s.budgetHint(formatVnd(draft.budgetVnd))}</p>
        )}
        <FieldError id="f-budgetVnd-error" message={errors.budgetVnd} />
        {showMin && (
          <div id="f-budgetVnd-error" role="alert"
            className="mt-2 flex flex-wrap items-center gap-3 rounded-field bg-sunset/10 px-4 py-3 text-sm">
            <span className="flex-1">{s.minBudget(formatVnd(minBudgetVnd))}</span>
            <button type="button" onClick={() => {
              update({ budgetVnd: minBudgetVnd })
              // Khung gợi ý (chứa nút này) ẩn khi ngân sách đủ → đưa focus về ô ngân sách, không rơi về body
              document.getElementById('f-budgetVnd')?.focus()
            }}
              className="rounded-full bg-sunset px-4 py-1.5 font-semibold text-sunset-foreground focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring">
              {s.useMin(formatVnd(minBudgetVnd))}
            </button>
          </div>
        )}
      </div>
      <div role="group" aria-label={s.presets} className="flex flex-wrap gap-2">
        {BUDGET_PRESETS.map((v) => (
          <Chip key={v} pressed={draft.budgetVnd === v} onClick={() => update({ budgetVnd: v })}>{formatVnd(v)}</Chip>
        ))}
      </div>
      <OptionCards name="spendLevel" legend={s.spend} value={draft.spendLevel} options={levels}
        onChange={(spendLevel) => update({ spendLevel })} />
    </div>
  )
}

// ---------------------------------------------------------------- bước 3 (Figma 05c)

export function StepInterests({ draft, update, errors }: StepProps) {
  const s = t.step3
  const tags = useTags()
  const paces = (Object.keys(s.paces) as Pace[]).map((value) => ({ value, title: s.paces[value][0], desc: s.paces[value][1] }))
  const full = draft.interests.length >= MAX_INTERESTS
  const toggle = (slug: string) => update({
    interests: draft.interests.includes(slug) ? draft.interests.filter((x) => x !== slug) : [...draft.interests, slug],
  })
  return (
    <div className="space-y-6">
      <div>
        <div id="f-interests" role="group" aria-labelledby="f-interests-hint" tabIndex={-1}
          aria-describedby={errors.interests ? 'f-interests-error' : undefined} className="flex flex-wrap gap-2 outline-none">
          {tags.isPending && <p className="text-muted-foreground">{s.interestsLoading}</p>}
          {tags.isError && <p className="text-destructive">{s.interestsError}</p>}
          {tags.data?.map((tag) => {
            const on = draft.interests.includes(tag.slug)
            return <Chip key={tag.slug} pressed={on} disabled={!on && full} onClick={() => toggle(tag.slug)}>{tag.name}</Chip>
          })}
        </div>
        <p id="f-interests-hint" className="mt-2 text-sm text-muted-foreground">{s.interestsHint}</p>
        <FieldError id="f-interests-error" message={errors.interests} />
      </div>
      <OptionCards name="pace" legend={s.pace} value={draft.pace} options={paces} onChange={(pace) => update({ pace })} />
    </div>
  )
}

// ---------------------------------------------------------------- bước 4 (Figma 05d)

export function StepTravel({ draft, update, errors }: StepProps) {
  const s = t.step4
  const hotels = useHotels(draft.lodgingMode === 'PLACE')
  const transports = (['WALK_GRAB', 'MOTORBIKE', 'CAR'] as Transport[]).map((value) => ({ value, title: s.transports[value] }))
  const lodgings = (['AUTO', 'PLACE', 'NONE'] as LodgingMode[]).map((value) => ({ value, title: s.lodgings[value] }))
  return (
    <div className="space-y-6">
      <OptionCards name="transport" legend={s.transport} value={draft.transport} options={transports}
        onChange={(transport) => update({ transport })} />
      <div className="space-y-3">
        <OptionCards name="lodging" legend={s.lodging} value={draft.lodgingMode} options={lodgings}
          onChange={(lodgingMode) => update({ lodgingMode })} />
        {draft.lodgingMode === 'PLACE' && (
          <div>
            <label htmlFor="f-lodging.placeId" className="sr-only">{s.hotel}</label>
            <select id="f-lodging.placeId" value={draft.lodgingPlace?.id ?? ''}
              className={`${boxClass} w-full ${errors['lodging.placeId'] ? 'border-destructive' : ''}`}
              {...invalid('f-lodging.placeId', errors['lodging.placeId'])}
              onChange={(e) => {
                const h = hotels.data?.items.find((p) => p.id === Number(e.target.value))
                update({ lodgingPlace: h ? { id: h.id, slug: h.slug, name: h.name } : null })
              }}>
              <option value="">{hotels.isPending ? s.hotelLoading : s.hotelPlaceholder}</option>
              {/* Khách sạn trong nháp nhưng chưa tải xong danh sách: vẫn hiện để không mất lựa chọn */}
              {draft.lodgingPlace && !hotels.data?.items.some((h) => h.id === draft.lodgingPlace?.id) && (
                <option value={draft.lodgingPlace.id}>{draft.lodgingPlace.name}</option>
              )}
              {hotels.data?.items.map((h) => <option key={h.id} value={h.id}>{h.name} · {h.area.name}</option>)}
            </select>
            <FieldError id="f-lodging.placeId-error" message={errors['lodging.placeId']} />
          </div>
        )}
      </div>
      <PlacePicker id="f-mustInclude" label={s.mustInclude} selected={draft.mustInclude}
        blocked={draft.exclude.map((p) => p.id)} max={MAX_MUST_INCLUDE} accept={(p) => isVisitCategory(p.category)}
        onChange={(mustInclude) => update({ mustInclude })} error={errors.mustInclude} />
      <PlacePicker id="f-exclude" label={s.exclude} selected={draft.exclude}
        blocked={draft.mustInclude.map((p) => p.id)} max={MAX_EXCLUDE} accept={(p) => p.category !== 'HOTEL'}
        onChange={(exclude) => update({ exclude })} error={errors.exclude} />
      <div>
        <label className={`${boxClass} block ${errors.notes ? 'border-destructive' : ''}`}>
          <span className="text-sm font-medium text-muted-foreground">{s.notes}</span>
          <textarea id="f-notes" rows={3} value={draft.notes} maxLength={NOTES_MAX} placeholder={s.notesPlaceholder}
            className={`${inputClass} resize-y font-normal`} {...invalid('f-notes', errors.notes)}
            onChange={(e) => update({ notes: e.target.value })} />
        </label>
        <FieldError id="f-notes-error" message={errors.notes} />
      </div>
    </div>
  )
}
