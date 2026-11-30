import { useEffect, useId, useLayoutEffect, useRef, type ReactNode } from 'react'

const FOCUSABLE = 'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])'

/**
 * Hộp thoại theo mẫu ARIA dialog (modal): focus vào phần tử đầu tiên (hoặc `initialFocus`), Tab vòng trong hộp thoại,
 * Esc / bấm nền để đóng, đóng xong trả focus về phần tử đã mở.
 */
export function Modal({ title, onClose, children, initialFocus }: {
  title: string
  onClose: () => void
  children: ReactNode
  /** CSS selector của phần tử nhận focus khi mở */
  initialFocus?: string
}) {
  const titleId = useId()
  const ref = useRef<HTMLDivElement>(null)
  const close = useRef(onClose)
  useLayoutEffect(() => {
    close.current = onClose
  })

  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null
    const box = ref.current
    const first = (initialFocus && box?.querySelector<HTMLElement>(initialFocus)) || box?.querySelector<HTMLElement>(FOCUSABLE)
    ;(first ?? box)?.focus()
    return () => opener?.focus?.()
  }, [initialFocus])

  const onKeyDown = (e: React.KeyboardEvent) => {
    if (e.key === 'Escape') {
      e.stopPropagation()
      close.current()
      return
    }
    if (e.key !== 'Tab' || !ref.current) return
    const items = [...ref.current.querySelectorAll<HTMLElement>(FOCUSABLE)]
    if (items.length === 0) return
    const first = items[0]
    const last = items[items.length - 1]
    if (e.shiftKey && document.activeElement === first) {
      e.preventDefault()
      last.focus()
    } else if (!e.shiftKey && document.activeElement === last) {
      e.preventDefault()
      first.focus()
    }
  }

  return (
    <div className="fixed inset-0 z-[60] grid place-items-center bg-navy/50 p-4 print:hidden"
      onMouseDown={(e) => { if (e.target === e.currentTarget) close.current() }}>
      <div ref={ref} role="dialog" aria-modal="true" aria-labelledby={titleId} tabIndex={-1} onKeyDown={onKeyDown}
        className="w-full max-w-md rounded-card bg-background p-6 text-foreground shadow-float outline-none">
        <h2 id={titleId} className="text-lg font-bold">{title}</h2>
        <div className="mt-4">{children}</div>
      </div>
    </div>
  )
}
