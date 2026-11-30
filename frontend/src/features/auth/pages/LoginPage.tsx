import { useState, type FormEvent } from 'react'
import { Link, Navigate, useLocation } from 'react-router-dom'
import bana from '@/assets/bana.jpg'
import lockIcon from '@/assets/figma/icons/lock.svg'
import mailIcon from '@/assets/figma/icons/mail.svg'
import { useAuth } from '@/features/auth/AuthContext'
import { safeFrom } from '@/features/auth/safeFrom'
import { AuthShell } from '@/features/auth/pages/AuthShell'
import { Field, PasswordField } from '@/features/auth/pages/Field'
import { useAuthForm } from '@/features/auth/pages/useAuthForm'
import { submitClass } from '@/features/auth/pages/styles'
import { vi } from '@/shared/i18n/vi'

export function LoginPage() {
  const { user, ready, login, googleLogin } = useAuth()
  const from = safeFrom((useLocation().state as { from?: unknown } | null)?.from)
  const { fieldErrors, formError, pending, run, formRef } = useAuthForm(['email', 'password'])
  const [email, setEmail] = useState('')
  const [password, setPassword] = useState('')

  // Chờ khôi phục phiên xong để tránh form nháy rồi bị chuyển hướng, và tránh ghi đè phiên vừa đăng nhập.
  if (!ready) return null
  if (user) return <Navigate to={from} replace />

  async function onSubmit(e: FormEvent) {
    e.preventDefault()
    await run(() => login(email.trim(), password))
    // Chuyển hướng do <Navigate> phía trên đảm nhiệm khi user được đặt.
  }

  async function onGoogleCredential(credential: string) {
    await run(() => googleLogin(credential))
  }

  const t = vi.auth
  return (
    <AuthShell
      image={bana}
      heroLines={[t.loginHeroLine1, t.loginHeroLine2]}
      points={t.loginPoints}
      title={t.loginTitle}
      onGoogleCredential={onGoogleCredential}
      googleDisabled={pending}
      switchLine={
        <>
          {t.noAccount}{' '}
          <Link to="/register" state={{ from }} className="font-bold text-primary hover:underline">{t.registerFree}</Link>
        </>
      }
    >
      <form ref={formRef} onSubmit={onSubmit} className="space-y-4" noValidate>
        <Field label={t.email} icon={mailIcon} name="email" type="email" autoComplete="email" placeholder={t.emailPlaceholder}
          value={email} onChange={(e) => setEmail(e.target.value)} error={fieldErrors.email} />
        <PasswordField label={t.password} icon={lockIcon} name="password" autoComplete="current-password"
          value={password} onChange={(e) => setPassword(e.target.value)} error={fieldErrors.password} />
        {formError && (
          <p role="alert" className="rounded-xl bg-destructive/10 px-4 py-2.5 text-sm text-destructive">{formError}</p>
        )}
        <div className="pt-1.5">
          <button type="submit" disabled={pending} className={submitClass}>
            {pending ? t.submitting : t.submitLogin}
          </button>
        </div>
      </form>
    </AuthShell>
  )
}
