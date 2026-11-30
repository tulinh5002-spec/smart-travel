import type { ReactNode } from 'react'
import checkWhite from '@/assets/figma/icons/check-white.svg'
import sparkles from '@/assets/figma/icons/sparkles-badge.svg'
import { GoogleSignInButton } from '@/features/auth/pages/GoogleSignInButton'
import { vi } from '@/shared/i18n/vi'

/** Thẻ chia đôi theo Figma 10a/10b: ảnh + lời chào bên trái, form bên phải. */
export function AuthShell({
  image,
  heroLines,
  points,
  title,
  switchLine,
  onGoogleCredential,
  googleDisabled,
  children,
}: {
  image: string
  heroLines: readonly [string, string]
  points: readonly string[]
  title: string
  switchLine: ReactNode
  onGoogleCredential: (credential: string) => void
  googleDisabled: boolean
  children: ReactNode
}) {
  const t = vi.auth
  return (
    <section className="container-page pt-10 pb-20">
      <div className="grid overflow-hidden rounded-[32px] border shadow-card lg:min-h-[640px] lg:grid-cols-2">
        <div className="relative hidden lg:block">
          <img src={image} alt="" className="absolute inset-0 h-full w-full object-cover" />
          <div className="absolute inset-0 bg-gradient-auth" />
          <div className="absolute right-10 bottom-10 left-10 text-white">
            <span className="inline-flex items-center gap-1 rounded-full bg-white/18 px-3 py-1.5 text-[11px] leading-[16.5px] font-semibold">
              <img src={sparkles} alt="" aria-hidden className="h-[13px] w-[13px]" />
              {t.badge}
            </span>
            <p className="mt-3.5 text-[32px] leading-[38.4px] font-extrabold">
              {heroLines[0]}
              <br />
              {heroLines[1]}
            </p>
            <ul className="mt-4.5 space-y-2 opacity-90">
              {points.map((p) => (
                <li key={p} className="flex items-center gap-2 text-sm leading-[21px]">
                  <img src={checkWhite} alt="" aria-hidden className="h-4 w-4" />
                  {p}
                </li>
              ))}
            </ul>
          </div>
        </div>
        <div className="flex flex-col justify-center bg-background px-6 py-10 sm:px-16 sm:py-14">
          <h1 className="text-3xl leading-[45px] font-extrabold">{title}</h1>
          <p className="mt-1.5 text-base leading-6 text-muted-foreground">{switchLine}</p>
          <GoogleSignInButton onCredential={onGoogleCredential} disabled={googleDisabled} />
          <div className="flex items-center gap-3 py-5.5">
            <span className="h-px flex-1 bg-border" />
            <span className="text-xs leading-[18px] text-muted-foreground">{t.orEmail}</span>
            <span className="h-px flex-1 bg-border" />
          </div>
          {children}
        </div>
      </div>
    </section>
  )
}
