import { useEffect, useId, useState, type ReactNode } from 'react'
import { usePlaceSearch } from '@/features/planner/api'
import type { PlaceRef } from '@/features/planner/draft'
import type { PlaceCard } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

/** Ô nhập kiểu Figma: viền bo, nhãn nhỏ phía trên giá trị. */
export const boxClass = 'rounded-field border bg-background px-4 py-3 transition focus-within:border-primary focus-within:ring-2 focus-within:ring-ring/30'
export const inputClass = 'mt-1 w-full bg-transparent text-base font-medium outline-none placeholder:font-normal placeholder:text-muted-foreground'
const focusRing = 'focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

export function FieldError({ id, message }: { id: string; message?: string }) {
  if (!message) return null
  return <p id={id} className="mt-1.5 text-sm text-destructive">{message}</p>
}

/** Bộ đếm − n + (người lớn / trẻ em). */
export function Counter({ id, label, value, min, max, onChange, error }: {
  id: string
  label: string
  value: number
  min: number
  max: number
  onChange: (v: number) => void
  error?: string
}) {
  const t = vi.planner.ai.step1
  const btn = `grid size-8 place-items-center rounded-full border text-lg leading-none hover:bg-muted disabled:opacity-40 ${focusRing}`
  return (
    <div>
      <div className={`${boxClass} flex items-center gap-3 ${error ? 'border-destructive' : ''}`} role="group" aria-labelledby={`${id}-label`}>
        <span id={`${id}-label`} className="flex-1 font-medium">{label}</span>
        <button type="button" className={btn} aria-label={t.decrease(label)} disabled={value <= min}
          onClick={() => onChange(value - 1)}>−</button>
        <output id={id} className="w-6 text-center text-lg font-semibold" aria-live="polite">{value}</output>
        <button type="button" className={btn} aria-label={t.increase(label)} disabled={value >= max}
          onClick={() => onChange(value + 1)}>+</button>
      </div>
      <FieldError id={`${id}-error`} message={error} />
    </div>
  )
}

/** Nhóm lựa chọn dạng thẻ (radio thật, bàn phím dùng mũi tên được). */
export function OptionCards<T extends string>({ name, legend, value, options, onChange, columns = 3 }: {
  name: string
  legend: string
  value: T
  options: readonly { value: T; title: string; desc?: string }[]
  onChange: (v: T) => void
  columns?: 3 | 4
}) {
  return (
    <fieldset>
      <legend className="mb-3 font-medium">{legend}</legend>
      <div className={`grid grid-cols-1 gap-3 ${columns === 4 ? 'sm:grid-cols-4' : 'sm:grid-cols-3'}`}>
        {options.map((o) => (
          <label key={o.value} className="relative cursor-pointer">
            <input type="radio" name={name} value={o.value} checked={value === o.value}
              onChange={() => onChange(o.value)} className="peer sr-only" />
            <span className="block h-full rounded-field border px-4 py-3 transition hover:border-primary/60 peer-checked:border-primary peer-checked:bg-muted peer-checked:ring-1 peer-checked:ring-primary peer-focus-visible:outline-2 peer-focus-visible:outline-offset-2 peer-focus-visible:outline-ring">
              <span className="block font-semibold">{o.title}</span>
              {o.desc && <span className="mt-0.5 block text-sm text-muted-foreground">{o.desc}</span>}
            </span>
          </label>
        ))}
      </div>
    </fieldset>
  )
}

/** Nút dạng chip bật/tắt (sở thích, ngân sách nhanh). */
export function Chip({ pressed, disabled, onClick, children }: {
  pressed: boolean
  disabled?: boolean
  onClick: () => void
  children: ReactNode
}) {
  return (
    <button type="button" aria-pressed={pressed} disabled={disabled} onClick={onClick}
      className={`rounded-full border px-4 py-2 text-sm font-medium transition disabled:cursor-not-allowed disabled:opacity-40 ${focusRing} ${
        pressed ? 'border-primary bg-primary text-primary-foreground' : 'bg-background hover:border-primary/60'}`}>
      {children}
    </button>
  )
}

function useDebounced(value: string, ms: number) {
  const [v, setV] = useState(value)
  useEffect(() => {
    const id = setTimeout(() => setV(value), ms)
    return () => clearTimeout(id)
  }, [value, ms])
  return v
}

/** Chọn nhiều địa điểm bằng ô tìm kiếm (bắt buộc / loại trừ). `accept` lọc loại hình hợp lệ. */
export function PlacePicker({ id, label, selected, blocked, max, accept, onChange, error }: {
  id: string
  label: string
  selected: PlaceRef[]
  /** Id đã nằm ở danh sách kia (không cho chọn trùng) */
  blocked: readonly number[]
  max: number
  accept: (p: PlaceCard) => boolean
  onChange: (next: PlaceRef[]) => void
  error?: string
}) {
  const t = vi.planner.ai.step4
  const listId = useId()
  const [text, setText] = useState('')
  const term = useDebounced(text, 300)
  const search = usePlaceSearch(term)
  const full = selected.length >= max
  const taken = new Set([...selected.map((p) => p.id), ...blocked])
  const results = (search.data?.items ?? []).filter((p) => accept(p) && !taken.has(p.id))
  const showList = !full && term.trim().length >= 2 && text.trim().length >= 2 && search.isSuccess

  return (
    <div>
      <label htmlFor={id} className="mb-2 block font-medium">{label}</label>
      {selected.length > 0 && (
        <ul className="mb-2 flex flex-wrap gap-2">
          {selected.map((p) => (
            <li key={p.id} className="flex items-center gap-1 rounded-full bg-accent py-1 pr-1 pl-3 text-sm text-accent-foreground">
              {p.name}
              <button type="button" aria-label={t.remove(p.name)}
                className={`grid size-6 place-items-center rounded-full hover:bg-background/60 ${focusRing}`}
                onClick={() => onChange(selected.filter((x) => x.id !== p.id))}>×</button>
            </li>
          ))}
        </ul>
      )}
      <div className={`${boxClass} ${error ? 'border-destructive' : ''}`}>
        <input id={id} type="search" value={text} maxLength={100} disabled={full} autoComplete="off"
          placeholder={t.searchPlaceholder} className="w-full bg-transparent outline-none placeholder:text-muted-foreground disabled:cursor-not-allowed"
          aria-describedby={error ? `${id}-error` : undefined} aria-invalid={error ? true : undefined}
          aria-controls={showList ? listId : undefined}
          onChange={(e) => setText(e.target.value)} />
      </div>
      {showList && (
        <ul id={listId} aria-label={label} className="mt-1 max-h-60 overflow-auto rounded-field border bg-background py-1 shadow-soft">
          {results.length === 0 ? (
            <li className="px-4 py-2 text-sm text-muted-foreground">{t.noResult}</li>
          ) : results.map((p) => (
            <li key={p.id}>
              <button type="button" className={`w-full px-4 py-2 text-left hover:bg-muted ${focusRing}`}
                onClick={() => {
                  onChange([...selected, { id: p.id, slug: p.slug, name: p.name }])
                  setText('')
                }}>
                <span className="font-medium">{p.name}</span>
                <span className="ml-2 text-sm text-muted-foreground">{p.area.name}</span>
              </button>
            </li>
          ))}
        </ul>
      )}
      <FieldError id={`${id}-error`} message={error} />
    </div>
  )
}
