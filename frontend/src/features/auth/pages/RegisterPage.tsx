import { useRef, useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import hoian from '@/assets/hoian.jpg'
import checkboxCheck from '@/assets/figma/icons/checkbox-check.svg'
import lockIcon from '@/assets/figma/icons/lock.svg'
import mailIcon from '@/assets/figma/icons/mail.svg'
import userIcon from '@/assets/figma/icons/user-field.svg'
import { useAuth } from '@/features/auth/AuthContext'
import { safeFrom } from '@/features/auth/safeFrom'
import { AuthShell } from '@/features/auth/pages/AuthShell'
import { Field, PasswordField } from '@/features/auth/pages/Field'
import { passwordStrength, submitClass } from '@/features/auth/pages/styles'
import { useAuthForm } from '@/features/auth/pages/useAuthForm'
import { vi } from '@/shared/i18n/vi'

const STRENGTH_COLOR = ['', 'bg-destructive', 'bg-sunset', 'bg-turquoise', 'bg-turquoise']
const STRENGTH_TEXT = ['', 'text-destructive', 'text-sunset', 'text-turquoise', 'text-turquoise']

export function RegisterPage() {
  const { user, ready, register, googleLogin } = useAuth()
  const from = safeFrom((useLocation().state as { from?: unknown } | null)?.from)
  const { fieldErrors, formError, pending, run, formRef } = useAuthForm(['displayName', 'email', 'password'])
  const [displayName, setDisplayName] = useState('')
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')
  const [agreed, setAgreed] = useState(false)
  const [termsError, setTermsError] = useState(false)
  const termsRef = useRef<HTMLInputElement>(null)

  if (!ready) return null
  if (user) return <Navigate to={from} replace />

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    if (!agreed) {
      setTermsError(true)
      termsRef.current?.focus()
      return
    }
    await run(() => register(email.trim(), password, displayName.trim()))
    // Chuyển hướng do <Navigate> phía trên đảm nhiệm khi user được đặt.
  }

  async function onGoogleCredential(credential: string) {
    await run(() => googleLogin(credential))
  }

  const t = vi.auth
  const strength = passwordStrength(password)
  return (
    <AuthShell
      image={hoian}
      heroLines={[t.registerHeroLine1, t.registerHeroLine2]}
      points={t.registerPoints}
      title={t.registerTitle}
      onGoogleCredential={onGoogleCredential}
      googleDisabled={pending}
      switchLine={
        <>
          {t.haveAccount}{' '}
          <Link to="/login" state={{ from }} className="font-bold text-primary hover:underline">{t.loginTitle}</Link>
        </>
      }
    >
      <form ref={formRef} onSubmit={onSubmit} className="space-y-4" noValidate>
        <Field label={t.displayName} icon={userIcon} name="displayName" autoComplete="name" maxLength={50}
          placeholder={t.displayNamePlaceholder}
          value={displayName} onChange={(e) => setDisplayName(e.target.value)} error={fieldErrors.displayName} />
        <Field label={t.email} icon={mailIcon} name="email" type="email" autoComplete="email" placeholder={t.emailPlaceholder}
          value={email} onChange={(e) => setEmail(e.target.value)} error={fieldErrors.email} />
        <PasswordField label={t.password} icon={lockIcon} name="password" autoComplete="new-password"
          hint={password ? undefined : t.passwordHint}
          value={password} onChange={(e) => setPassword(e.target.value)} error={fieldErrors.password}
          below={
            // Vùng aria-live luôn có sẵn (rỗng thì sr-only, không chiếm chỗ) để trình đọc màn hình không bỏ lỡ lần thông báo đầu.
            <div aria-live="polite" className={password ? undefined : 'sr-only'}>
              {password && (
                <>
                  <div className="flex gap-1 pt-1.5" aria-hidden>
                    {[1, 2, 3, 4].map((i) => (
                      <span key={i} className={`h-1 flex-1 rounded ${i <= strength ? STRENGTH_COLOR[strength] : 'bg-muted'}`} />
                    ))}
                  </div>
                  <p className={`pt-0.5 text-xs leading-[18px] font-semibold ${STRENGTH_TEXT[strength]}`}>{t.strength[strength]}</p>
                </>
              )}
            </div>
          } />
        <div>
          <label className="flex cursor-pointer items-start gap-2 text-[13px] leading-[19.5px] text-muted-foreground">
            <input
              ref={termsRef}
              type="checkbox"
              checked={agreed}
              onChange={(e) => {
                setAgreed(e.target.checked)
                setTermsError(false)
              }}
              aria-invalid={termsError ? true : undefined}
              aria-describedby={termsError ? 'terms-error' : undefined}
              className="peer sr-only"
            />
            <span
              aria-hidden
              className={`mt-px grid h-[18px] w-[18px] shrink-0 place-items-center rounded-[5px] border ${termsError ? 'border-destructive ring-2 ring-destructive/20' : ''} peer-checked:border-primary peer-checked:bg-primary peer-focus-visible:ring-2 peer-focus-visible:ring-ring/40`}
            >
              {agreed && <img src={checkboxCheck} alt="" className="h-3 w-3" />}
            </span>
            <span>
              {t.termsPrefix}<b className="text-foreground">{t.terms}</b>{t.termsAnd}<b className="text-foreground">{t.privacy}</b>
            </span>
          </label>
          {termsError && (
            <p id="terms-error" role="alert" className="mt-1.5 text-xs text-destructive">{t.termsRequired}</p>
          )}
        </div>
        {formError && (
          <p role="alert" className="rounded-xl bg-destructive/10 px-4 py-2.5 text-sm text-destructive">{formError}</p>
        )}
        <div className="pt-1.5">
          <button type="submit" disabled={pending} className={submitClass}>
            {pending ? t.submitting : t.submitRegister}
          </button>
        </div>
      </form>
    </AuthShell>
  )
}
