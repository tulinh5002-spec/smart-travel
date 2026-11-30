import { useLayoutEffect, useRef, type RefObject } from 'react'
import sendIcon from '@/assets/figma/icons/send.svg'
import { MAX_MESSAGE_LENGTH } from '@/features/chat/api'
import { vi } from '@/shared/i18n/vi'

const t = vi.chat

/**
 * Ô nhập Figma 04a: textarea tự giãn (tối đa 144px), Enter gửi, Shift+Enter xuống dòng. Không gửi khi đang gõ bộ gõ
 * (IME: Telex/VNI trên một số hệ điều hành dùng composition — Enter lúc đó là xác nhận chữ, không phải gửi).
 * Đang trả lời thì nút gửi thành nút Dừng.
 */
export function Composer({ value, onChange, onSend, onStop, busy, disabled, placeholder, inputRef }: {
  value: string
  onChange: (v: string) => void
  onSend: () => void
  onStop: () => void
  busy: boolean
  /** AI tắt / hết lượt: khoá ô nhập */
  disabled: boolean
  placeholder: string
  inputRef?: RefObject<HTMLTextAreaElement | null>
}) {
  const own = useRef<HTMLTextAreaElement | null>(null)
  const ref = inputRef ?? own
  useLayoutEffect(() => {
    const el = ref.current
    if (!el) return
    el.style.height = 'auto'
    el.style.height = `${Math.min(el.scrollHeight, 144)}px`
  }, [value, ref])

  const canSend = !disabled && !busy && value.trim() !== ''
  // Đếm theo đơn vị UTF-16 như `maxLength` của trình duyệt. BE đếm code point sau NFC (≤ số đơn vị UTF-16 của chuỗi
  // gốc) nên câu lọt qua ô nhập không bao giờ vượt 500 ở BE; đánh đổi: câu toàn emoji bị chặn sớm hơn BE.
  const count = value.length

  return (
    <form className="border-t p-4" onSubmit={(e) => {
      e.preventDefault()
      if (canSend) onSend()
    }}>
      <div className={`flex items-end gap-2 rounded-3xl border bg-background p-2 focus-within:border-primary ${disabled ? 'opacity-70' : ''}`}>
        <textarea
          ref={ref}
          rows={1}
          value={value}
          disabled={disabled}
          maxLength={MAX_MESSAGE_LENGTH}
          aria-label={t.inputLabel}
          aria-describedby="chat-input-hint"
          placeholder={placeholder}
          onChange={(e) => onChange(e.target.value)}
          onKeyDown={(e) => {
            if (e.key !== 'Enter' || e.shiftKey || e.nativeEvent.isComposing || e.keyCode === 229) return
            e.preventDefault()
            if (canSend) onSend()
          }}
          className="max-h-36 min-h-9 flex-1 resize-none bg-transparent p-2 text-sm leading-5 outline-none placeholder:text-muted-foreground disabled:cursor-not-allowed"
        />
        {busy ? (
          <button type="button" onClick={onStop} aria-label={t.stop} title={t.stop}
            className="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-foreground shadow-btn hover:brightness-110">
            <span aria-hidden className="h-3.5 w-3.5 rounded-sm bg-white" />
          </button>
        ) : (
          <button type="submit" disabled={!canSend} aria-label={t.send} title={t.send}
            className="grid h-10 w-10 shrink-0 place-items-center rounded-full bg-sunset shadow-btn hover:brightness-95 disabled:cursor-not-allowed disabled:opacity-40">
            <img src={sendIcon} alt="" aria-hidden className="h-4 w-4" />
          </button>
        )}
      </div>
      <p id="chat-input-hint" className="flex justify-between gap-2 px-2 pt-1.5 text-[11px] leading-4 text-muted-foreground">
        <span className="hidden sm:inline">{t.enterHint}</span>
        <span className={`ml-auto ${count >= MAX_MESSAGE_LENGTH ? 'text-destructive' : ''}`} aria-live="polite">
          {count >= MAX_MESSAGE_LENGTH * 0.8 ? t.charCount(count, MAX_MESSAGE_LENGTH) : ''}
        </span>
      </p>
    </form>
  )
}
