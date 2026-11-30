import { useEffect, useId, useRef, useState, type FormEvent, type KeyboardEvent } from 'react'
import { useNavigate } from 'react-router-dom'
import searchIcon from '@/assets/figma/icons/search-explore.svg'
import pinIcon from '@/assets/figma/icons/map-pin-small.svg'
import { useAutocomplete } from '@/features/places/api'
import { MAX_Q_LENGTH, parseFilters, replaceControlChars } from '@/features/places/searchParams'
import { vi } from '@/shared/i18n/vi'

const t = vi.search
export const AUTOCOMPLETE_DEBOUNCE_MS = 250

/** `q` sau đúng bước chuẩn hoá mà /search áp lên URL (parseFilters). */
const normalizeQ = (raw: string) => parseFilters(new URLSearchParams([['q', raw]])).q

function useDebounced<T>(value: T, ms: number): T {
  const [v, setV] = useState(value)
  useEffect(() => {
    const id = setTimeout(() => setV(value), ms)
    return () => clearTimeout(id)
  }, [value, ms])
  return v
}

/**
 * Ô tìm kiếm + gợi ý khi gõ (PRD US2.2, combobox ARIA). Enter khi chưa chọn gợi ý → `onSubmit(q)` (trang kết quả);
 * chọn gợi ý (chuột hoặc ↑↓ + Enter) → mở trang chi tiết.
 */
export function SearchBox({ initial, onSubmit }: { initial: string; onSubmit: (q: string) => void }) {
  const navigate = useNavigate()
  const listId = useId()
  const [q, setQ] = useState(initial)
  const [open, setOpen] = useState(false)
  const [active, setActive] = useState(-1)
  const debounced = useDebounced(q, AUTOCOMPLETE_DEBOUNCE_MS)
  const { data } = useAutocomplete(debounced)
  // Gợi ý của từ khoá cũ (debounce chưa xong, hoặc ô đã bị xoá dưới 2 ký tự) thì không hiện.
  const items = q.trim().length >= 2 && debounced === q ? (data ?? []) : []
  const show = open && items.length > 0

  // `q` trên URL đổi (Xoá bộ lọc, Back/Forward) → đồng bộ ô nhập, nhưng chỉ khi ô vẫn đang khớp giá trị URL trước đó
  // (người dùng chưa gõ gì mới). Làm trong effect (lần render đã commit): điều hướng của React Router chạy trong
  // startTransition, đồng bộ ngay lúc render từng ghi đè chữ vừa gõ (tái hiện 21/25 lần: "cau ro" → "hoi").
  //
  // Chạy sau MỌI lần commit (không mảng phụ thuộc): Enter rồi Back thật nhanh thì router có thể bỏ hẳn mục history vừa
  // push, giá trị đã commit vẫn "hoi" → "hoi" (location.key cũng không đổi) nên effect theo deps không chạy (tái hiện
  // 11/15 lần khi CPU chậm ×6, đã log xác nhận).
  // `pending` = giá trị vừa submit mà router chưa commit. Trong lúc đó các lần commit còn mang `initial` cũ: nếu URL thật
  // của trình duyệt vẫn là giá trị vừa gửi thì chờ (coi như cũ là chưa cập nhật, không phải đổi từ ngoài — nếu không sẽ
  // đặt lại ô khi người dùng đang gõ: đã gặp "hoicau ro"); nếu URL đã khác (Back bỏ mục vừa push) thì coi như URL đã đi
  // tới `pending` rồi quay lại, và đồng bộ bình thường.
  const syncedInitial = useRef(initial)
  const pending = useRef<string | null>(null)
  // Không có deps là chủ ý (xem trên). Không lặp vô hạn: setQ chỉ chạy khi `initial` khác mốc, và mốc được cập nhật
  // ngay trước đó nên lần commit kế tiếp dừng ở `initial === prev`.
  // eslint-disable-next-line react-hooks/exhaustive-deps
  useEffect(() => {
    if (pending.current != null) {
      // Chuẩn hoá giống `initial` (parseFilters: lọc ký tự điều khiển, cắt 100) để so sánh được với nhau
      const urlQ = parseFilters(new URLSearchParams(window.location.search)).q
      if (urlQ === pending.current && initial !== pending.current) return
      syncedInitial.current = pending.current
      pending.current = null
    }
    const prev = syncedInitial.current
    if (initial === prev) return
    syncedInitial.current = initial
    setQ((cur) => (cur.trim() === prev ? initial : cur))
  })

  function submit(e: FormEvent) {
    e.preventDefault()
    if (show && active >= 0) {
      navigate(`/places/${items[active].slug}`)
      return
    }
    setOpen(false)
    // URL sắp thành giá trị này; effect đồng bộ chờ tới khi router commit (hoặc phát hiện mục này bị Back bỏ qua).
    // Gửi lại đúng giá trị URL đang có thì không có điều hướng nào để chờ.
    // Ký tự điều khiển (vd tab) → dấu cách: nếu không parseFilters sẽ bỏ cả q (đã tái hiện: "ba\tna" ra cả 15 điểm)
    // và ô hiện chữ khác với kết quả. So sánh trên giá trị đã chuẩn hoá để không kẹt chờ.
    const text = replaceControlChars(q).trim()
    if (text !== q) setQ(text)
    const submitted = normalizeQ(text)
    if (submitted !== initial) pending.current = submitted
    onSubmit(text)
  }

  function onKeyDown(e: KeyboardEvent<HTMLInputElement>) {
    if (e.key === 'ArrowDown' && items.length) {
      e.preventDefault()
      setOpen(true)
      setActive((a) => (a + 1) % items.length)
    } else if (e.key === 'ArrowUp' && items.length) {
      e.preventDefault()
      setActive((a) => (a <= 0 ? items.length - 1 : a - 1))
    } else if (e.key === 'Escape') {
      setOpen(false)
      setActive(-1)
    }
  }

  return (
    <form role="search" onSubmit={submit} className="relative">
      <div className="flex items-center gap-3 rounded-3xl bg-background p-3 shadow-float">
        <img src={searchIcon} alt="" aria-hidden className="ml-2 h-5 w-5 shrink-0" />
        <input
          role="combobox"
          aria-label={t.searchLabel}
          aria-expanded={show}
          // Chỉ trỏ tới listbox khi nó đang render (tránh tham chiếu id không tồn tại)
          aria-controls={show ? listId : undefined}
          aria-autocomplete="list"
          aria-activedescendant={show && active >= 0 ? `${listId}-${active}` : undefined}
          value={q}
          maxLength={MAX_Q_LENGTH}
          onChange={(e) => {
            setQ(e.target.value)
            setOpen(true)
            setActive(-1)
          }}
          onFocus={() => setOpen(true)}
          onBlur={() => setOpen(false)}
          onKeyDown={onKeyDown}
          placeholder={t.placeholder}
          className="h-10 min-w-0 flex-1 bg-transparent text-base text-foreground outline-none placeholder:text-foreground/50"
        />
      </div>
      {show && (
        <ul id={listId} role="listbox" aria-label={t.suggestions}
          className="absolute inset-x-0 top-full z-30 mt-2 overflow-hidden rounded-3xl border bg-background py-2 shadow-pop">
          {items.map((it, i) => (
            <li key={it.id} id={`${listId}-${i}`} role="option" aria-selected={i === active}
              // mousedown thay vì click: chạy trước blur của ô nhập
              onMouseDown={(e) => {
                e.preventDefault()
                navigate(`/places/${it.slug}`)
              }}
              onMouseEnter={() => setActive(i)}
              className={`flex cursor-pointer items-center justify-between gap-3 px-5 py-2.5 text-sm ${i === active ? 'bg-muted' : ''}`}>
              <span className="font-medium">{it.name}</span>
              <span className="flex shrink-0 items-center gap-1 text-xs text-muted-foreground">
                <img src={pinIcon} alt="" aria-hidden className="h-3.5 w-3.5" />
                {it.area.name}
              </span>
            </li>
          ))}
        </ul>
      )}
    </form>
  )
}
