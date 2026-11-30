import { useEffect, useId, useRef, useState, type ReactNode } from 'react'

/**
 * Hộp thả xuống theo mẫu disclosure (nút + vùng nội dung, điều hướng bằng Tab).
 * Đóng khi bấm ra ngoài, focus rời khỏi hộp, nhấn Esc (trả focus về nút) hoặc chọn một mục.
 */
export function Dropdown({
  label,
  button,
  buttonClassName,
  children,
}: {
  label?: string
  button: ReactNode
  buttonClassName: string
  children: ReactNode
}) {
  const [open, setOpen] = useState(false)
  const ref = useRef<HTMLDivElement>(null)
  const buttonRef = useRef<HTMLButtonElement>(null)
  const panelId = useId()

  useEffect(() => {
    if (!open) return
    const onPointer = (e: PointerEvent) => {
      if (!ref.current?.contains(e.target as Node)) setOpen(false)
    }
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpen(false)
        buttonRef.current?.focus()
      }
    }
    document.addEventListener('pointerdown', onPointer)
    document.addEventListener('keydown', onKey)
    return () => {
      document.removeEventListener('pointerdown', onPointer)
      document.removeEventListener('keydown', onKey)
    }
  }, [open])

  return (
    <div
      ref={ref}
      className="relative"
      onBlur={(e) => {
        // Tab ra khỏi hộp (focus sang phần tử ngoài) thì đóng
        if (e.relatedTarget && !ref.current?.contains(e.relatedTarget as Node)) setOpen(false)
      }}
    >
      <button
        ref={buttonRef}
        type="button"
        aria-label={label}
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        className={buttonClassName}
        onClick={() => setOpen(!open)}
      >
        {button}
      </button>
      {open && (
        // Bấm vào một mục (link/nút) thì đóng hộp
        <div
          id={panelId}
          className="absolute right-0 z-50 mt-2 min-w-48 rounded-2xl border bg-background p-1.5 shadow-card"
          onClick={() => setOpen(false)}
        >
          {children}
        </div>
      )}
    </div>
  )
}

export const dropdownItem =
  'flex w-full items-center rounded-xl px-3 py-2 text-left text-sm font-medium text-foreground/80 transition hover:bg-muted hover:text-primary'
