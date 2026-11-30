import chevronLeft from '@/assets/figma/icons/chevron-left-page.svg'
import chevronRight from '@/assets/figma/icons/chevron-right-page.svg'
import { vi } from '@/shared/i18n/vi'

const t = vi.search
const circle = 'grid h-10 w-10 place-items-center rounded-full border text-sm leading-5 font-semibold transition'

/** Danh sách số trang có "…" khi nhiều trang: 1 … 4 5 6 … 10 */
export function pageList(current: number, last: number): (number | '…')[] {
  if (last <= 7) return Array.from({ length: last }, (_, i) => i + 1)
  const out: (number | '…')[] = [1]
  const from = Math.max(2, current - 1)
  const to = Math.min(last - 1, current + 1)
  if (from > 2) out.push('…')
  for (let i = from; i <= to; i++) out.push(i)
  if (to < last - 1) out.push('…')
  out.push(last)
  return out
}

export function Pagination({ page, totalPages, onChange }: { page: number; totalPages: number; onChange: (p: number) => void }) {
  if (totalPages <= 1) return null
  return (
    <nav aria-label="Phân trang" className="flex items-center justify-center gap-2 pt-10">
      <button type="button" disabled={page <= 1} onClick={() => onChange(page - 1)} aria-label={t.prevPage}
        className={`${circle} hover:border-primary disabled:opacity-40 disabled:hover:border-border`}>
        <img src={chevronLeft} alt="" aria-hidden className="h-4 w-4" />
      </button>
      {pageList(page, totalPages).map((p, i) =>
        p === '…' ? (
          <span key={`gap-${i}`} className="px-1 text-muted-foreground">…</span>
        ) : (
          <button key={p} type="button" onClick={() => onChange(p)} aria-label={t.page(p)}
            aria-current={p === page ? 'page' : undefined}
            className={`${circle} ${p === page ? 'border-primary bg-primary text-white' : 'hover:border-primary'}`}>
            {p}
          </button>
        ),
      )}
      <button type="button" disabled={page >= totalPages} onClick={() => onChange(page + 1)} aria-label={t.nextPage}
        className={`${circle} hover:border-primary disabled:opacity-40 disabled:hover:border-border`}>
        <img src={chevronRight} alt="" aria-hidden className="h-4 w-4" />
      </button>
    </nav>
  )
}
