import { useEffect, useId, useState } from 'react'
import { moveItem } from '@/features/itinerary/edit'
import { SLOTS } from '@/features/itinerary/itinerary'
import { usePlaceSearch } from '@/features/planner/api'
import type { ItineraryItem, PlaceCard, TripPlan } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.itinerary
const e = vi.itinerary.edit
type Slot = ItineraryItem['slot']

/** Các thao tác sửa ItineraryView gọi lên trang; mọi thao tác đều qua recompute ở BE. */
export interface ItineraryEditor {
  /** Đang tính lại / lưu: khoá các nút để thao tác không chồng nhau */
  busy: boolean
  onMove: (day: number, index: number, dir: -1 | 1) => void
  onRemove: (day: number, index: number) => void
  onMoveTo: (from: { day: number; index: number }, to: { day: number; slot: Slot; before?: number }) => void
  onAdd: (day: number, slot: Slot, place: PlaceCard) => void
  /** Chỉ có ở lộ trình AI (tự lập không có thuật toán xếp ngày) */
  onRegenerate?: (day: number) => void
  /** Id điểm tham quan đã có trong lộ trình */
  taken: ReadonlySet<number>
}

const iconBtn = 'grid size-8 place-items-center rounded-full border bg-background text-sm font-semibold transition hover:bg-muted disabled:cursor-not-allowed disabled:opacity-40 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'
const smallBtn = 'rounded-full px-4 py-2 text-sm font-semibold transition disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'
const field = 'rounded-xl border bg-background px-3 py-2 text-sm focus-visible:outline-2 focus-visible:outline-ring'

/** ↑ ↓ ⇄ ✕ của một mục + form "chuyển sang ngày/buổi khác". */
export function ItemControls({ plan, day, index, name, editor }: {
  plan: TripPlan
  day: number
  index: number
  name: string
  editor: ItineraryEditor
}) {
  // Nút ↑/↓ khoá khi không còn chỗ để đi (đầu buổi sáng / cuối buổi tối)
  const isFirst = moveItem(plan, day, index, -1) === null
  const isLast = moveItem(plan, day, index, 1) === null
  const [moving, setMoving] = useState(false)
  const item = plan.days[day].items[index]
  const [toDay, setToDay] = useState(day)
  const [toSlot, setToSlot] = useState<Slot>(item.slot)
  // Thẻ mục dùng key theo chỉ số: lộ trình đổi (vd ✕ một mục phía trên) thì chỉ số này có thể là mục khác,
  // nên đóng form ⇄ và bỏ lựa chọn cũ để không chuyển nhầm mục
  const [shownFor, setShownFor] = useState(plan)
  if (shownFor !== plan) {
    setShownFor(plan)
    setMoving(false)
    setToDay(day)
    setToSlot(item.slot)
  }
  const ids = useId()
  return (
    <div className="mt-3 print:hidden">
      <div className="flex flex-wrap gap-1.5">
        <button type="button" className={iconBtn} aria-label={e.moveUp(name)} title={e.moveUp(name)}
          disabled={editor.busy || isFirst} onClick={() => editor.onMove(day, index, -1)}>↑</button>
        <button type="button" className={iconBtn} aria-label={e.moveDown(name)} title={e.moveDown(name)}
          disabled={editor.busy || isLast} onClick={() => editor.onMove(day, index, 1)}>↓</button>
        <button type="button" className={iconBtn} aria-label={e.moveTo(name)} title={e.moveTo(name)}
          aria-expanded={moving} disabled={editor.busy} onClick={() => setMoving((v) => !v)}>⇄</button>
        <button type="button" className={`${iconBtn} text-sunset`} aria-label={e.remove(name)} title={e.remove(name)}
          disabled={editor.busy} onClick={() => editor.onRemove(day, index)}>✕</button>
      </div>
      {moving && (
        <form className="mt-3 flex flex-wrap items-end gap-2" onSubmit={(ev) => {
          ev.preventDefault()
          setMoving(false)
          editor.onMoveTo({ day, index }, { day: toDay, slot: toSlot })
        }}>
          <div>
            <label className="block text-xs font-medium" htmlFor={`${ids}-day`}>{e.moveDay}</label>
            <select id={`${ids}-day`} className={`${field} mt-1 block`} value={toDay} onChange={(ev) => setToDay(Number(ev.target.value))}>
              {plan.days.map((d, i) => <option key={d.dayIndex} value={i}>{t.day(d.dayIndex)}</option>)}
            </select>
          </div>
          <div>
            <label className="block text-xs font-medium" htmlFor={`${ids}-slot`}>{e.moveSlot}</label>
            <select id={`${ids}-slot`} className={`${field} mt-1 block`} value={toSlot} onChange={(ev) => setToSlot(ev.target.value as Slot)}>
              {SLOTS.map((s) => <option key={s} value={s}>{t.slots[s]}</option>)}
            </select>
          </div>
          <button type="submit" disabled={editor.busy} className={`${smallBtn} bg-primary text-primary-foreground`}>{e.moveConfirm}</button>
          <button type="button" onClick={() => setMoving(false)} className={`${smallBtn} border hover:bg-muted`}>{e.cancel}</button>
        </form>
      )}
    </div>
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

/** "Thêm địa điểm": tìm theo tên (từ 2 ký tự), chọn buổi rồi bấm vào kết quả. Không gồm khách sạn. */
export function AddPlace({ day, dayIndex, editor }: { day: number; dayIndex: number; editor: ItineraryEditor }) {
  const ids = useId()
  const [text, setText] = useState('')
  const [slot, setSlot] = useState<Slot>('AFTERNOON')
  const term = useDebounced(text, 300)
  const search = usePlaceSearch(term)
  const ready = text.trim().length >= 2 && term.trim().length >= 2
  const results = (search.data?.items ?? []).filter((p) => p.category !== 'HOTEL')
  return (
    <section className="mt-8 rounded-card border border-dashed p-4 print:hidden" aria-labelledby={`${ids}-h`}>
      <h3 id={`${ids}-h`} className="font-bold">{e.add}</h3>
      <div className="mt-3 flex flex-wrap gap-2">
        <label htmlFor={`${ids}-q`} className="sr-only">{e.addLabel(dayIndex)}</label>
        <input id={`${ids}-q`} type="search" value={text} maxLength={100} placeholder={e.addPlaceholder}
          onChange={(ev) => setText(ev.target.value)} className={`${field} min-w-0 flex-1`} autoComplete="off" />
        <div className="flex items-center gap-2 text-sm">
          <label htmlFor={`${ids}-slot`}>{e.addSlot}</label>
          <select id={`${ids}-slot`} className={field} value={slot} onChange={(ev) => setSlot(ev.target.value as Slot)}>
            {SLOTS.map((s) => <option key={s} value={s}>{t.slots[s]}</option>)}
          </select>
        </div>
      </div>
      <div aria-live="polite" className="mt-2 text-sm">
        {ready && search.isFetching && !search.data && <p className="text-muted-foreground">{e.searching}</p>}
        {ready && search.isSuccess && results.length === 0 && <p className="text-muted-foreground">{e.noResults}</p>}
      </div>
      {ready && results.length > 0 && (
        <ul className="mt-1 divide-y rounded-xl border">
          {results.map((p) => {
            const taken = editor.taken.has(p.id) && p.category !== 'FOOD'
            return (
              <li key={p.id} className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
                <span className="min-w-0">
                  <span className="font-medium">{p.name}</span>
                  <span className="text-muted-foreground"> · {vi.categories[p.category]} · {p.area.name}</span>
                </span>
                {taken ? (
                  <span className="shrink-0 text-xs text-muted-foreground">{e.added}</span>
                ) : (
                  <button type="button" disabled={editor.busy} aria-label={e.addItem(p.name)}
                    onClick={() => { editor.onAdd(day, slot, p); setText('') }}
                    className={`${smallBtn} shrink-0 bg-primary px-3 py-1 text-primary-foreground`}>+</button>
                )}
              </li>
            )
          })}
        </ul>
      )}
    </section>
  )
}
