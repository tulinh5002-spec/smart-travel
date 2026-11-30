import { useState } from 'react'
import { Link, useLocation, useNavigate } from 'react-router-dom'
import dragon from '@/assets/dragon.jpg'
import homeWhite from '@/assets/figma/icons/home-white.svg'
import logIn from '@/assets/figma/icons/log-in.svg'
import shieldBig from '@/assets/figma/icons/shield-big.svg'
import { btnOutline, btnPrimary } from '@/app/errorStyles'
import { useAuth } from '@/features/auth/AuthContext'
import { vi } from '@/shared/i18n/vi'

/** Trang 403 theo Figma frame "13 · Trang 403". */
export function ForbiddenPage() {
  const t = vi.forbidden
  const { logout } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const [failed, setFailed] = useState(false)

  // Phải đăng xuất trước, nếu không /login sẽ chuyển người đang đăng nhập đi nơi khác.
  async function switchAccount() {
    setFailed(false)
    try {
      await logout()
      // replace: RequireRole cũng tự chuyển về /login sau khi đăng xuất; push thêm sẽ tạo hai mục /login trong lịch sử.
      navigate('/login', { replace: true, state: { from: location.pathname + location.search } })
    } catch {
      setFailed(true)
    }
  }

  return (
    <section className="container-page grid items-center gap-14 pt-18 pb-[110px] lg:grid-cols-[560fr_616fr]">
      <div>
        <p className="eyebrow">{t.eyebrow}</p>
        <h1 className="mt-2 text-3xl leading-tight font-extrabold tracking-[-0.8px] sm:text-[40px] sm:leading-[46px]">{t.title}</h1>
        <p className="mt-3.5 text-[17px] leading-[27.2px] text-muted-foreground">{t.body}</p>
        <div className="mt-6.5 flex flex-wrap gap-2.5">
          <Link to="/" className={btnPrimary}>
            <img src={homeWhite} alt="" aria-hidden className="h-4 w-4" />
            {t.home}
          </Link>
          <button type="button" onClick={() => void switchAccount()} className={btnOutline}>
            <img src={logIn} alt="" aria-hidden className="h-4 w-4" />
            {t.switchAccount}
          </button>
        </div>
        {failed && <p role="alert" className="mt-3 text-sm text-destructive">{vi.auth.logoutFailed}</p>}
      </div>
      <div className="relative h-72 overflow-hidden rounded-[32px] shadow-card sm:h-[400px]">
        <img src={dragon} alt="" className="absolute inset-0 h-full w-full object-cover" />
        <div className="absolute inset-0 bg-gradient-fade" />
        <div aria-hidden className="absolute bottom-8 left-8 flex items-center gap-[18px]">
          <span className="grid h-[84px] w-[84px] place-items-center rounded-3xl bg-white/16">
            <img src={shieldBig} alt="" className="h-11 w-11" />
          </span>
          <span className="text-7xl leading-none font-extrabold tracking-[-0.04em] text-white sm:text-[120px]">403</span>
        </div>
      </div>
    </section>
  )
}
