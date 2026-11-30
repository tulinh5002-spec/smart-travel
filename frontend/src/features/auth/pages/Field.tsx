import { useState, type InputHTMLAttributes, type ReactNode } from 'react'
import eye from '@/assets/figma/icons/eye.svg'
import { vi } from '@/shared/i18n/vi'

interface Props extends InputHTMLAttributes<HTMLInputElement> {
  label: string
  icon: string
  error?: string
  hint?: string
  /** Nội dung phụ dưới ô (vd thanh độ mạnh mật khẩu), nằm trước lỗi/gợi ý. */
  below?: ReactNode
  trailing?: ReactNode
}

export function Field({ label, icon, error, hint, below, trailing, id, ...rest }: Props) {
  const inputId = id ?? rest.name
  const describedBy = [error && `${inputId}-error`, hint && `${inputId}-hint`].filter(Boolean).join(' ') || undefined
  return (
    <div className="space-y-1.5">
      <label htmlFor={inputId} className="block text-[13px] leading-[19.5px] font-semibold text-foreground">
        {label}
      </label>
      <div
        className={`flex h-12 items-center gap-2.5 rounded-field border bg-background px-3.5 transition focus-within:border-primary focus-within:shadow-[0_0_0_4px_rgb(0_125_164/0.15)] ${error ? 'border-destructive' : ''}`}
      >
        <img src={icon} alt="" aria-hidden className="h-4 w-4 shrink-0" />
        <input
          id={inputId}
          aria-invalid={error ? true : undefined}
          aria-describedby={describedBy}
          className="h-full min-w-0 flex-1 bg-transparent text-sm leading-[21px] text-foreground outline-none placeholder:text-muted-foreground"
          {...rest}
        />
        {trailing}
      </div>
      {below}
      {error && (
        <p id={`${inputId}-error`} role="alert" className="text-xs text-destructive">
          {error}
        </p>
      )}
      {hint && (
        <p id={`${inputId}-hint`} className="text-xs text-muted-foreground">
          {hint}
        </p>
      )}
    </div>
  )
}

/** Ô mật khẩu có nút hiện/ẩn. */
export function PasswordField(props: Omit<Props, 'type' | 'trailing'>) {
  const [visible, setVisible] = useState(false)
  return (
    <Field
      {...props}
      type={visible ? 'text' : 'password'}
      trailing={
        <button
          type="button"
          aria-label={visible ? vi.auth.hidePassword : vi.auth.showPassword}
          aria-pressed={visible}
          onClick={() => setVisible(!visible)}
          className={`grid h-6 w-6 shrink-0 place-items-center rounded-md transition ${visible ? 'opacity-100' : 'opacity-70 hover:opacity-100'}`}
        >
          <img src={eye} alt="" aria-hidden className="h-4 w-4" />
        </button>
      }
    />
  )
}
