import { vi } from '@/shared/i18n/vi'

const t = vi.reviews
const STAR =
  'M12 2.5l2.95 6.02 6.55.95-4.75 4.63 1.12 6.54L12 17.56l-5.87 3.08 1.12-6.54L2.5 9.47l6.55-.95L12 2.5z'

function Star({ filled, className }: { filled: boolean; className: string }) {
  return (
    <svg viewBox="0 0 24 24" aria-hidden className={`${className} ${filled ? 'text-sunset' : 'text-border'}`}>
      <path d={STAR} fill="currentColor" stroke="currentColor" strokeWidth="1" strokeLinejoin="round" />
    </svg>
  )
}

/** Hiển thị số sao (chỉ đọc). `decorative`: con số đã ghi bên cạnh, trình đọc màn hình bỏ qua. */
export function Stars({ value, size = 'h-4 w-4', decorative }: { value: number; size?: string; decorative?: boolean }) {
  const a11y = decorative ? { 'aria-hidden': true } : { role: 'img', 'aria-label': t.stars(value) }
  return (
    <span {...a11y} className="inline-flex gap-0.5">
      {[1, 2, 3, 4, 5].map((n) => <Star key={n} filled={n <= value} className={size} />)}
    </span>
  )
}

/** Chọn 1–5 sao: nhóm radio thật (phím mũi tên chuyển sao, Space chọn), ẩn ô tròn và hiện hình sao. */
export function StarInput({ value, onChange, name }: { value: number; onChange: (n: number) => void; name: string }) {
  return (
    <span className="inline-flex gap-1">
      {[1, 2, 3, 4, 5].map((n) => (
        <label key={n} className="cursor-pointer rounded-md has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-primary">
          <input type="radio" name={name} value={n} checked={value === n} onChange={() => onChange(n)}
            aria-label={t.starOption(n)} className="sr-only" />
          <Star filled={n <= value} className="h-8 w-8 transition hover:scale-110" />
        </label>
      ))}
    </span>
  )
}
