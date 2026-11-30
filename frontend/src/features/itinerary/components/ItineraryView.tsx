import {
  lazy, Suspense, useEffect, useId, useMemo, useRef, useState, type DragEvent, type KeyboardEvent, type ReactNode, type Ref,
} from 'react'
import { flushSync } from 'react-dom'
import { AddPlace, ItemControls, type ItineraryEditor } from '@/features/itinerary/components/EditControls'
import { isEditable } from '@/features/itinerary/edit'
import {
  costSegments, dateRange, dayCost, formatDate, groupBySlot, routePoints, SLOTS, type CostKey,
} from '@/features/itinerary/itinerary'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import { budgetUsage, itemCostText, placeNames, warningText } from '@/features/planner/plan'
import type { ItineraryItem, TripPlan } from '@/shared/api/types'
import { formatVnd } from '@/shared/format'
import { vi } from '@/shared/i18n/vi'

const t = vi.itinerary
type Slot = ItineraryItem['slot']
type DragSource = { day: number; index: number }
/** Mục đang được kéo (chỉ kéo thả trong trang, không nhận dữ liệu kéo từ nơi khác) */
interface DragRef {
  get: () => DragSource | null
  set: (v: DragSource | null) => void
}

function useDragSource(): DragRef {
  const [holder] = useState(() => {
    const box: { source: DragSource | null } = { source: null }
    return { get: () => box.source, set: (v: DragSource | null) => { box.source = v } }
  })
  return holder
}

/**
 * Đang in? Phần in (đủ mọi ngày) chỉ render khi trình duyệt sắp in (`beforeprint`, cả khi bấm Ctrl+P), để màn hình và
 * trình đọc màn hình không có nội dung lặp. `flushSync` để DOM có bản in trước khi trình duyệt chụp trang.
 */
function usePrinting(): boolean {
  const [printing, setPrinting] = useState(false)
  useEffect(() => {
    const on = () => flushSync(() => setPrinting(true))
    const off = () => setPrinting(false)
    window.addEventListener('beforeprint', on)
    window.addEventListener('afterprint', off)
    return () => {
      window.removeEventListener('beforeprint', on)
      window.removeEventListener('afterprint', off)
    }
  }, [])
  return printing
}
const RouteMap = lazy(() => import('@/features/itinerary/components/RouteMap'))

/** Màu từng khoản (biểu đồ tròn + chấm chú thích), theo token Figma. */
const COST_COLORS: Record<CostKey, string> = {
  tickets: 'var(--color-primary)',
  meals: 'var(--color-sunset)',
  transport: 'var(--color-turquoise)',
  lodging: 'var(--color-navy)',
  other: 'var(--color-muted-foreground)',
}

/**
 * Lộ trình theo Figma 05f / 06b (PRD US4.2): khối navy (tên, ngày, số người, tổng chi phí, thanh ngân sách, nút), tab
 * ngày, timeline theo buổi, bản đồ tuyến, cơ cấu chi phí, chi phí theo ngày, cảnh báo. Dùng chung cho kết quả AI
 * (chưa lưu) và lộ trình đã lưu; nút do trang truyền vào qua `actions`.
 */
export function ItineraryView({ plan, title, badge, actions, alert, headingRef, extraNames = [], editor }: {
  plan: TripPlan
  title: string
  badge?: ReactNode
  actions?: ReactNode
  /** Thông báo (lỗi lưu…) hiện trong khối navy */
  alert?: ReactNode
  headingRef?: Ref<HTMLHeadingElement>
  /** Tên địa điểm không có trong plan (vd điểm bắt buộc bị bỏ) để câu cảnh báo có tên */
  extraNames?: readonly { id: number; name: string }[]
  /** Có = hiện nút sửa và cho kéo thả (lộ trình đã lưu của chính mình) */
  editor?: ItineraryEditor
}) {
  const [dayIdx, setDayIdx] = useState(0)
  const drag = useDragSource()
  const printing = usePrinting()
  const usage = budgetUsage(plan)
  const day = plan.days[Math.min(dayIdx, plan.days.length - 1)]
  const names = placeNames(plan, extraNames)
  const { adults, children } = plan.request

  return (
    <div className="container-page pt-8 pb-20 sm:pt-10 print:p-0">
      <section className="rounded-card bg-navy p-6 text-cloud shadow-float sm:p-8 print:rounded-none print:bg-transparent print:p-0 print:text-black print:shadow-none">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div className="min-w-0">
            <div className="flex flex-wrap items-center gap-3">
              <h1 ref={headingRef} tabIndex={-1} className="text-2xl font-bold break-words outline-none sm:text-3xl">{title}</h1>
              {badge}
            </div>
            <p className="mt-2 text-sm opacity-80">
              {dateRange(plan)} · {t.daysCount(plan.days.length)} · {t.people(adults ?? 0, children ?? 0)}
            </p>
          </div>
          <div className="sm:text-right">
            <p className="text-xs opacity-70">{t.total}</p>
            <p className="text-2xl font-extrabold text-sunset print:text-black">{formatVnd(plan.totals.grand)}</p>
          </div>
        </div>

        <div className="mt-5 print:hidden">
          <div className="flex flex-wrap justify-between gap-2 text-xs">
            <span className="opacity-80">{plan.budgetVnd ? t.budget(formatVnd(plan.budgetVnd)) : t.noBudget}</span>
            {usage && plan.budgetVnd !== null && (
              <span className={`font-bold ${usage.over ? 'text-sunset' : 'text-turquoise'}`}>
                {usage.over
                  ? t.over(formatVnd(plan.totals.grand - plan.budgetVnd))
                  : t.left(formatVnd(plan.budgetVnd - plan.totals.grand))}
              </span>
            )}
          </div>
          {usage && (
            <div role="progressbar" aria-label={t.budgetBar} aria-valuemin={0} aria-valuemax={100} aria-valuenow={usage.percent}
              className="mt-1.5 h-2.5 overflow-hidden rounded-full bg-cloud/15">
              <div className={`h-full rounded-full ${usage.over ? 'bg-sunset' : 'bg-turquoise'}`} style={{ width: `${usage.percent}%` }} />
            </div>
          )}
        </div>

        <div className="print:hidden">{alert}</div>
        {actions && <div className="mt-6 flex flex-wrap gap-2 print:hidden">{actions}</div>}
      </section>

      <div className="mt-8 grid grid-cols-1 gap-8 lg:grid-cols-[minmax(0,1fr)_20rem] print:hidden">
        <div className="min-w-0">
          {editor && <p className="mb-3 text-sm text-muted-foreground">{t.edit.hint}</p>}
          <DayTabs plan={plan} selected={dayIdx} onSelect={setDayIdx} editor={editor} drag={drag}>
            {day && <DayPanel plan={plan} day={day} dayPos={plan.days.indexOf(day)} editor={editor} drag={drag} />}
          </DayTabs>
        </div>

        <aside className="space-y-6">
          <CostBreakdown totals={plan.totals} />
          <DayCosts plan={plan} />
          <section className="rounded-card border bg-background p-6 shadow-btn">
            <h2 className="font-bold">{t.hotel}</h2>
            <p className="mt-2 text-sm">{plan.hotel ? plan.hotel.name : t.noHotel}</p>
          </section>
          {plan.warnings.length > 0 && (
            <section className="rounded-card border border-sunset/50 bg-sunset/5 p-6">
              <h2 className="font-bold">{t.warnings}</h2>
              <ul className="mt-2 list-disc space-y-1 pl-5 text-sm">
                {plan.warnings.map((w, i) => <li key={i}>{warningText(w, names, plan.hotel !== null)}</li>)}
              </ul>
            </section>
          )}
          <p className="text-xs text-muted-foreground">{t.note}</p>
        </aside>
      </div>

      {printing && <PrintDays plan={plan} />}
    </div>
  )
}

/**
 * Bản in (PRD US4.6): chỉ hiện khi in, mỗi ngày một trang, liệt kê đủ mục của mọi ngày (màn hình chỉ hiện ngày đang
 * chọn) cùng tổng chi phí.
 */
function PrintDays({ plan }: { plan: TripPlan }) {
  return (
    <div className="hidden print:block">
      <dl className="mt-4 grid grid-cols-2 gap-x-8 gap-y-1 text-sm">
        {COST_KEYS.filter((k) => k !== 'other' || plan.totals.other > 0).map((k) => (
          <div key={k} className="flex justify-between gap-4"><dt>{t.costs[k]}</dt><dd>{formatVnd(plan.totals[k])}</dd></div>
        ))}
        {plan.hotel && <div className="col-span-2">{t.hotel}: {plan.hotel.name}</div>}
      </dl>
      {plan.days.map((d) => (
        <section key={d.dayIndex} className="break-before-page pt-4">
          <h2 className="text-lg font-bold">{t.printDay(d.dayIndex, formatDate(d.date))} · {d.title}</h2>
          <p className="text-sm">{t.perDay(formatVnd(dayCost(d)))}</p>
          {d.items.length === 0 ? <p className="mt-3 text-sm">{t.emptyDay}</p> : (
            <table className="mt-3 w-full border-collapse text-left text-sm">
              <tbody>
                {d.items.map((it, i) => (
                  <tr key={i} className="border-b align-top">
                    <td className="py-1.5 pr-3 whitespace-nowrap">{it.start}–{it.end}</td>
                    <td className="py-1.5 pr-3">
                      <span className="font-semibold">{itemName(it, i > 0 ? d.items[i - 1] : null)}</span>
                      {it.place && <span> · {it.place.area.name}</span>}
                      {it.note && <span className="block">{it.note}</span>}
                    </td>
                    <td className="py-1.5 text-right whitespace-nowrap">{itemCostText(it)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      ))}
    </div>
  )
}

const COST_KEYS = ['tickets', 'meals', 'transport', 'lodging', 'other'] as const

function isInPlaceMeal(item: ItineraryItem, prev: ItineraryItem | null): boolean {
  return item.type === 'MEAL' && item.place !== null && prev?.place?.id === item.place.id && prev.type === 'VISIT'
}

function itemName(item: ItineraryItem, prev: ItineraryItem | null): string {
  if (isInPlaceMeal(item, prev)) return t.mealInPlace
  return item.place?.name ?? item.title ?? (item.type === 'MEAL' ? t.mealNoPlace : t.types[item.type])
}

/** Thả được khi đang kéo một mục của trang này. */
function acceptDrop(e: DragEvent, drag: DragRef) {
  if (!drag.get()) return
  e.preventDefault()
  e.dataTransfer.dropEffect = 'move'
}

/** Tab ngày theo mẫu ARIA tabs: mũi tên trái/phải, Home/End, chỉ tab đang chọn nằm trong thứ tự Tab. */
function DayTabs({ plan, selected, onSelect, children, editor, drag }: {
  plan: TripPlan
  selected: number
  onSelect: (i: number) => void
  children: ReactNode
  editor?: ItineraryEditor
  drag: DragRef
}) {
  const base = useId()
  const refs = useRef<(HTMLButtonElement | null)[]>([])
  const n = plan.days.length
  const current = Math.min(selected, n - 1)
  const move = (e: KeyboardEvent, i: number) => {
    const next = e.key === 'ArrowRight' ? (i + 1) % n : e.key === 'ArrowLeft' ? (i - 1 + n) % n
      : e.key === 'Home' ? 0 : e.key === 'End' ? n - 1 : null
    if (next === null) return
    e.preventDefault()
    onSelect(next)
    refs.current[next]?.focus()
  }
  return (
    <>
      <div role="tablist" aria-label={t.daysTabs} className="flex flex-wrap gap-1 rounded-2xl bg-muted p-1">
        {plan.days.map((d, i) => (
          <button key={d.dayIndex} ref={(el) => { refs.current[i] = el }} type="button" role="tab"
            id={`${base}-tab-${i}`} aria-controls={`${base}-panel`} aria-selected={i === current}
            tabIndex={i === current ? 0 : -1} onClick={() => onSelect(i)} onKeyDown={(e) => move(e, i)}
            onDragOver={editor ? (e) => acceptDrop(e, drag) : undefined}
            onDrop={editor ? (e) => {
              const from = drag.get()
              if (!from) return
              e.preventDefault()
              drag.set(null)
              // Thả lên tab của chính ngày đang chứa mục: không đổi gì (không đẩy xuống cuối buổi)
              if (from.day === i) return
              const slot = plan.days[from.day].items[from.index].slot
              editor.onMoveTo(from, { day: i, slot })
            } : undefined}
            className={`rounded-full px-4 py-2 text-xs font-medium transition focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring ${
              i === current ? 'bg-primary text-primary-foreground shadow-btn' : 'text-muted-foreground hover:text-foreground'}`}>
            {t.day(d.dayIndex)}
          </button>
        ))}
      </div>
      <div role="tabpanel" id={`${base}-panel`} aria-labelledby={`${base}-tab-${current}`} className="py-6">
        {children}
      </div>
    </>
  )
}

function DayPanel({ plan, day, dayPos, editor, drag }: {
  plan: TripPlan
  day: TripPlan['days'][number]
  dayPos: number
  editor?: ItineraryEditor
  drag: DragRef
}) {
  // Khi sửa: hiện đủ 3 buổi (buổi trống là chỗ thả); khi xem: bỏ buổi trống
  const groups = editor
    ? SLOTS.map((slot) => ({ slot, items: day.items.map((item, index) => ({ item, index })).filter((x) => x.item.slot === slot) }))
    : groupBySlot(day.items)
  const dropOn = (e: DragEvent, slot: Slot, before?: number) => {
    const from = drag.get()
    if (!from || !editor) return
    e.preventDefault()
    e.stopPropagation()
    drag.set(null)
    editor.onMoveTo(from, { day: dayPos, slot, before })
  }
  const date = new Date(`${day.date}T00:00:00`).toLocaleDateString('vi-VN', { weekday: 'long', day: '2-digit', month: '2-digit' })
  // Giữ nguyên mảng giữa các lần render: bản đồ chỉ dựng lại khi đổi ngày / lộ trình
  const points = useMemo(() => routePoints(day, plan.hotel), [day, plan.hotel])
  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-3">
        <div>
          <h2 className="text-lg font-bold">{day.title}</h2>
          <p className="text-sm text-muted-foreground">
            <span className="capitalize">{date}</span> · {t.perDay(formatVnd(dayCost(day)))}
          </p>
        </div>
        {editor?.onRegenerate && (
          <button type="button" disabled={editor.busy} title={t.edit.regenerateHint}
            onClick={() => editor.onRegenerate?.(dayPos)}
            className="rounded-full border px-4 py-2 text-sm font-semibold transition hover:bg-muted disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring">
            {t.edit.regenerate}
          </button>
        )}
      </div>

      {groups.length === 0 ? (
        <p className="mt-5 text-muted-foreground">{t.emptyDay}</p>
      ) : groups.map((g) => (
        <section key={g.slot} className="mt-6" aria-label={t.slots[g.slot]}
          onDragOver={editor ? (e) => acceptDrop(e, drag) : undefined}
          onDrop={editor ? (e) => dropOn(e, g.slot) : undefined}>
          <h3 className="text-xs font-bold tracking-[0.12em] text-turquoise uppercase">{t.slots[g.slot]}</h3>
          {g.items.length === 0 ? (
            <p className="mt-3 rounded-3xl border border-dashed p-4 text-center text-sm text-muted-foreground">
              {t.edit.emptySlot} · {t.edit.dropHere}
            </p>
          ) : (
            <ol className="mt-3 space-y-3">
              {g.items.map(({ item, index }) => (
                <ItemCard key={index} item={item} prev={index > 0 ? day.items[index - 1] : null} transport={plan.request.transport}
                  edit={editor && isEditable(item) ? {
                    editor, plan, day: dayPos, index, drag,
                    onDropBefore: (e: DragEvent) => dropOn(e, g.slot, index),
                  } : undefined} />
              ))}
            </ol>
          )}
        </section>
      ))}

      {editor && <AddPlace day={dayPos} dayIndex={day.dayIndex} editor={editor} />}

      <section className="mt-8" aria-label={t.map}>
        <h3 className="font-bold">{t.map}</h3>
        {points.length === 0 ? (
          <p className="mt-2 text-sm text-muted-foreground">{t.mapEmpty}</p>
        ) : (
          <div className="mt-3 h-72 overflow-hidden rounded-card border sm:h-80">
            <Suspense fallback={<div className="size-full animate-pulse bg-muted motion-reduce:animate-none" />}>
              <RouteMap points={points} label={t.mapLabel(day.dayIndex)} hotelLabel={t.mapHotel} />
            </Suspense>
          </div>
        )}
      </section>
    </>
  )
}

function duration(m: number): string {
  if (m < 60) return `${m} phút`
  const h = Math.floor(m / 60)
  const rest = m % 60
  return rest === 0 ? `${h} giờ` : `${h} giờ ${rest} phút`
}

function ItemCard({ item, prev, transport, edit }: {
  item: ItineraryItem
  prev: ItineraryItem | null
  transport: TripPlan['request']['transport']
  edit?: {
    editor: ItineraryEditor
    plan: TripPlan
    day: number
    index: number
    drag: DragRef
    onDropBefore: (e: DragEvent) => void
  }
}) {
  const inPlace = isInPlaceMeal(item, prev)
  const name = itemName(item, prev)
  const sub = item.place
    ? [inPlace ? item.place.name : vi.categories[item.place.category], item.place.area.name].join(' · ')
    : [t.types[item.type], item.address].filter(Boolean).join(' · ')
  const meta = [
    `${item.start}–${item.end}`,
    item.durationMinutes > 0 ? duration(item.durationMinutes) : null,
    item.travelMinutes > 0 ? t.travel(item.travelMinutes, t.transports[transport] ?? '') : null,
  ].filter(Boolean).join(' · ')
  return (
    <li className={`flex gap-4 rounded-3xl border bg-background p-3 shadow-btn ${edit && !edit.editor.busy ? 'cursor-grab' : ''}`}
      draggable={edit !== undefined && !edit.editor.busy}
      aria-roledescription={edit ? t.edit.drag(name) : undefined}
      onDragStart={edit ? (e) => {
        edit.drag.set({ day: edit.day, index: edit.index })
        e.dataTransfer.effectAllowed = 'move'
        e.dataTransfer.setData('text/plain', name)
      } : undefined}
      onDragEnd={edit ? () => edit.drag.set(null) : undefined}
      onDragOver={edit ? (e) => acceptDrop(e, edit.drag) : undefined}
      onDrop={edit?.onDropBefore}>
      {item.place ? (
        <PlaceImage src={item.place.imageUrl} name={item.place.name} category={item.place.category}
          className="h-20 w-24 shrink-0 rounded-[1.25rem] object-cover sm:h-28 sm:w-36" />
      ) : (
        <div aria-hidden className="grid h-20 w-24 shrink-0 place-items-center rounded-[1.25rem] bg-muted text-xs font-semibold text-muted-foreground sm:h-28 sm:w-36">
          {t.types[item.type]}
        </div>
      )}
      <div className="min-w-0 flex-1">
        <p className="text-xs font-semibold text-primary">{meta}</p>
        <h4 className="mt-0.5 font-semibold break-words">{name}</h4>
        <p className="mt-1 truncate text-sm text-muted-foreground">{sub}</p>
        {item.note && <p className="mt-1 text-sm break-words">{item.note}</p>}
        <p className="mt-2 text-sm font-bold text-primary">{itemCostText(item)}</p>
        {edit && (
          <ItemControls plan={edit.plan} day={edit.day} index={edit.index} name={name} editor={edit.editor} />
        )}
      </div>
    </li>
  )
}

function CostBreakdown({ totals }: { totals: TripPlan['totals'] }) {
  const segs = costSegments(totals)
  const r = 80
  const c = 2 * Math.PI * r
  // Điểm bắt đầu của từng cung = tổng độ dài các cung trước
  const starts = segs.map((_, i) => segs.slice(0, i).reduce((sum, x) => sum + x.fraction * c, 0))
  return (
    <section className="rounded-card border bg-background p-6 shadow-btn">
      <h2 className="font-bold">{t.breakdown}</h2>
      {segs.length > 0 && (
        <svg viewBox="0 0 224 224" className="mx-auto mt-4 size-48" aria-hidden>
          <g transform="rotate(-90 112 112)">
            {segs.map((s, i) => {
              const len = s.fraction * c
              return (
                <circle key={s.key} cx="112" cy="112" r={r} fill="none" stroke={COST_COLORS[s.key]} strokeWidth="36"
                  strokeDasharray={`${len} ${c - len}`} strokeDashoffset={-starts[i]} />
              )
            })}
          </g>
        </svg>
      )}
      <dl className="mt-4 space-y-2 text-sm">
        {(['tickets', 'meals', 'transport', 'lodging', 'other'] as const)
          .filter((k) => k !== 'other' || totals.other > 0)
          .map((k) => (
            <div key={k} className="flex items-center justify-between gap-4">
              <dt className="flex items-center gap-2">
                <span aria-hidden className="size-3 rounded-full" style={{ background: COST_COLORS[k] }} />
                {t.costs[k]}
              </dt>
              <dd className="font-semibold">{formatVnd(totals[k])}</dd>
            </div>
          ))}
        <div className="flex justify-between gap-4 border-t pt-2">
          <dt className="font-semibold">{t.total}</dt>
          <dd className="font-bold text-primary">{formatVnd(totals.grand)}</dd>
        </div>
      </dl>
    </section>
  )
}

function DayCosts({ plan }: { plan: TripPlan }) {
  return (
    <section className="rounded-card border bg-background p-6 shadow-btn">
      <h2 className="font-bold">{t.byDay}</h2>
      <dl className="mt-4 divide-y text-sm">
        {plan.days.map((d) => (
          <div key={d.dayIndex} className="flex justify-between gap-4 py-2">
            <dt className="text-muted-foreground">{t.day(d.dayIndex)} · {d.date.slice(8, 10)}-{d.date.slice(5, 7)}</dt>
            <dd className="font-semibold">{formatVnd(dayCost(d))}</dd>
          </div>
        ))}
      </dl>
      <p className="mt-2 text-xs text-muted-foreground">{t.byDayNote}</p>
    </section>
  )
}
