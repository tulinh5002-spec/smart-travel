import { useState } from 'react'
import { Link, NavLink, Outlet, ScrollRestoration, useLocation, useNavigation, type Location } from 'react-router-dom'
import chevronDown from '@/assets/figma/icons/chevron-down-nav.svg'
import userIcon from '@/assets/figma/icons/user.svg'
import { Dropdown, dropdownItem } from '@/components/site/Dropdown'
import { Footer } from '@/components/site/Footer'
import { Logo } from '@/components/site/Logo'
import { useAuth } from '@/features/auth/AuthContext'
import { initials } from '@/features/auth/initials'
import { vi } from '@/shared/i18n/vi'

const link = ({ isActive }: { isActive: boolean }) =>
  `rounded-2xl px-3 py-2 text-sm leading-5 font-medium transition hover:text-primary ${isActive ? 'text-primary' : 'text-foreground/80'}`

const mainLinks = [
  { to: '/', label: vi.nav.home, end: true },
  { to: '/search', label: vi.nav.explore },
  { to: '/chat', label: vi.nav.chat },
  { to: '/planner', label: vi.nav.planner },
  { to: '/trips', label: vi.nav.trips },
]
const moreLinks = [
  { to: '/weather', label: vi.nav.weather },
  { to: '/pricing', label: vi.nav.pricing },
]

/**
 * Key vị trí cuộn cho ScrollRestoration (đặt ở mức module để không đăng ký lại mỗi lần render):
 * - Mục history do router tạo: theo `location.key` → điều hướng mới lên đầu, Back/Forward về đúng chỗ cũ.
 *   Không khoá theo pathname vì router khôi phục vị trí đã lưu cho cả điều hướng mới (đã tái hiện).
 * - Mục đầu tiên của mỗi lần tải cứng (gõ URL, bookmark, F5) luôn có key "default" dùng chung → theo URL, để F5 về
 *   đúng chỗ nhưng tải cứng sang URL khác không nhận vị trí của trang trước (đã tái hiện: 108/5602 thay vì 0).
 * Đổi bộ lọc trên /search dùng preventScrollReset để giữ vị trí.
 */
function scrollKey(location: Location): string {
  return location.key === 'default' ? location.pathname + location.search : location.key
}

export function Layout() {
  const { user, ready, logout } = useAuth()
  const [menuOpen, setMenuOpen] = useState(false)
  const [logoutError, setLogoutError] = useState(false)
  // Mỗi lần điều hướng (kể cả Back/Forward về đúng path cũ) router tạo một đối tượng `location` mới.
  // Không dùng `location.key`: Back khôi phục đúng key cũ (đã kiểm chứng) nên menu/lỗi sẽ hiện lại.
  // Đặt lại state ngay trong lúc render (mẫu "adjusting state when a prop changes"), không cần effect.
  const location = useLocation()
  // Điều hướng đang chờ route loader (vd /places/:slug, tối đa 1,5 s): hiện thanh tiến trình để link không như bị hỏng
  const navigating = useNavigation().state !== 'idle'
  const [lastLocation, setLastLocation] = useState(location)
  if (lastLocation !== location) {
    setLastLocation(location)
    setMenuOpen(false)
    setLogoutError(false)
  }

  // Link Đăng nhập/Đăng ký ở header giữ đích quay lại: đang ở trang auth thì chuyển tiếp state.from sẵn có,
  // ở trang khác thì quay lại chính trang đó. Trang đích vẫn lọc qua safeFrom.
  const onAuthPage = location.pathname === '/login' || location.pathname === '/register'
  const carriedFrom = (location.state as { from?: unknown } | null)?.from
  const authFrom = onAuthPage ? (typeof carriedFrom === 'string' ? carriedFrom : undefined) : location.pathname + location.search
  const authState = authFrom ? { from: authFrom } : undefined

  async function onLogout() {
    setLogoutError(false)
    try {
      await logout()
    } catch {
      setLogoutError(true)
    }
  }

  return (
    <div className="flex min-h-screen flex-col">
      {navigating && (
        // Hiện sau 150 ms (nav-progress-show) để điều hướng nhanh không chớp; tắt chuyển động khi giảm chuyển động
        <div role="progressbar" aria-label="Đang tải trang"
          className="fixed inset-x-0 top-0 z-[60] h-0.5 animate-[nav-progress-show_0s_150ms_forwards] overflow-hidden bg-primary/20 opacity-0">
          <div className="h-full w-1/3 animate-[nav-progress_1s_ease-in-out_infinite] bg-primary motion-reduce:w-full motion-reduce:animate-none" />
        </div>
      )}
      <header className="sticky top-0 z-50 border-b print:hidden bg-background/90 backdrop-blur-[8px]">
        <div className="container-page flex h-16 items-center justify-between gap-4">
          <Logo compact />
          <nav className="hidden items-center gap-1 lg:flex">
            {mainLinks.map((l) => (
              <NavLink key={l.to} to={l.to} end={l.end} className={link}>{l.label}</NavLink>
            ))}
            <Dropdown
              button={<>{vi.nav.more}<img src={chevronDown} alt="" aria-hidden className="h-3.5 w-3.5" /></>}
              buttonClassName="flex items-center gap-1 rounded-2xl px-3 py-2 text-sm leading-5 font-medium text-foreground/80 transition hover:text-primary"
            >
              {moreLinks.map((l) => (
                <Link key={l.to} to={l.to} className={dropdownItem}>{l.label}</Link>
              ))}
            </Dropdown>
          </nav>
          {/* min-h giữ chỗ để layout không giật khi chờ khôi phục phiên */}
          <div className="flex min-h-10 items-center gap-2">
            {ready && user && (
              <Dropdown
                label={vi.nav.userMenu}
                buttonClassName="flex items-center gap-2 rounded-full py-1 pr-3 pl-1 transition hover:bg-muted"
                button={
                  <>
                    <span aria-hidden title={user.email}
                      className="grid h-9 w-9 place-items-center rounded-full bg-gradient-ocean text-xs font-bold text-primary-foreground">
                      {initials(user.displayName)}
                    </span>
                    <span className="hidden text-sm font-medium sm:inline">{user.displayName}</span>
                    <img src={chevronDown} alt="" aria-hidden className="h-3.5 w-3.5" />
                  </>
                }
              >
                <Link to="/account" className={dropdownItem}>{vi.nav.account}</Link>
                <Link to="/trips" className={dropdownItem}>{vi.nav.trips}</Link>
                {user.role === 'ADMIN' && <Link to="/admin" className={dropdownItem}>{vi.nav.admin}</Link>}
                <button type="button" className={dropdownItem} onClick={() => void onLogout()}>{vi.nav.logout}</button>
              </Dropdown>
            )}
            {ready && !user && (
              <>
                {/* Dưới sm không đủ chỗ: "Đăng nhập" chuyển vào menu ☰, header chỉ giữ nút Đăng ký */}
                <Link to="/login" state={authState} className="hidden shrink-0 items-center gap-1.5 px-2 text-sm leading-5 font-medium whitespace-nowrap transition hover:text-primary sm:flex">
                  <img src={userIcon} alt="" aria-hidden className="h-4 w-4" />
                  {vi.nav.login}
                </Link>
                <Link
                  to="/register"
                  state={authState}
                  className="shrink-0 rounded-full bg-sunset px-3.5 py-2.5 text-sm leading-5 font-semibold whitespace-nowrap text-sunset-foreground shadow-btn transition hover:brightness-105 sm:px-5"
                >
                  {vi.nav.register}
                </Link>
              </>
            )}
            <button
              type="button"
              className="grid h-10 w-10 place-items-center rounded-lg lg:hidden"
              aria-label={vi.nav.menu}
              aria-expanded={menuOpen}
              onClick={() => setMenuOpen(!menuOpen)}
            >
              <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" aria-hidden>
                {menuOpen ? <path d="M6 6l12 12M18 6L6 18" /> : <path d="M4 7h16M4 12h16M4 17h16" />}
              </svg>
            </button>
          </div>
        </div>
        {menuOpen && (
          <nav className="container-page flex flex-col border-t py-2 lg:hidden">
            {[...mainLinks, ...moreLinks].map((l) => (
              <NavLink key={l.to} to={l.to} end={'end' in l ? l.end : undefined} className={link}>{l.label}</NavLink>
            ))}
            {ready && !user && (
              <Link to="/login" state={authState} className="flex items-center gap-1.5 border-t px-3 py-2 text-sm leading-5 font-medium transition hover:text-primary sm:hidden">
                <img src={userIcon} alt="" aria-hidden className="h-4 w-4" />
                {vi.nav.login}
              </Link>
            )}
          </nav>
        )}
        {logoutError && (
          <p role="alert" className="container-page py-2 text-sm text-destructive">{vi.auth.logoutFailed}</p>
        )}
      </header>
      <main className="flex-1">
        <ScrollRestoration getKey={scrollKey} />
        <Outlet />
      </main>
      <Footer />
    </div>
  )
}
