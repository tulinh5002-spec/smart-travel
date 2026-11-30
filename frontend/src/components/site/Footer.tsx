import { Link } from 'react-router-dom'
import { Logo } from '@/components/site/Logo'
import { vi } from '@/shared/i18n/vi'

/**
 * Chân trang theo Figma (nền navy, 5 cột). Bỏ liên hệ giả, hộp nhận ưu đãi và mạng xã hội vì chưa có
 * thông tin/backend thật; cột cuối thay bằng lời nhắc giá chỉ mang tính tham khảo.
 */
export function Footer() {
  const t = vi.footer
  const item = 'text-sm leading-5 text-cloud/75 transition hover:text-cloud'
  return (
    <footer className="mt-24 bg-navy text-cloud print:hidden">
      <div className="container-page grid gap-10 py-16 sm:grid-cols-2 lg:grid-cols-5">
        <div className="sm:col-span-2">
          <div className="inline-block rounded-3xl bg-background p-3">
            <Logo />
          </div>
          <p className="mt-5 max-w-sm text-sm leading-[22.75px] text-cloud/75">{t.about}</p>
        </div>
        <nav aria-label={t.explore}>
          <h4 className="text-base leading-6 font-semibold">{t.explore}</h4>
          <ul className="mt-4 space-y-2.5">
            <li><Link to="/search" className={item}>{t.allPlaces}</Link></li>
            {t.quick.map((q) => (
              <li key={q.q}><Link to={`/search?q=${encodeURIComponent(q.q)}`} className={item}>{q.label}</Link></li>
            ))}
          </ul>
        </nav>
        <nav aria-label={t.ai}>
          <h4 className="text-base leading-6 font-semibold">{t.ai}</h4>
          <ul className="mt-4 space-y-2.5">
            <li><Link to="/chat" className={item}>{vi.nav.chat}</Link></li>
            <li><Link to="/planner" className={item}>{vi.nav.planner}</Link></li>
            <li><Link to="/weather" className={item}>{vi.nav.weather}</Link></li>
            <li><Link to="/pricing" className={item}>{vi.nav.pricing}</Link></li>
          </ul>
        </nav>
        <div>
          <h4 className="text-base leading-6 font-semibold">{t.noteTitle}</h4>
          <p className="mt-4 text-sm leading-5 text-cloud/75">{t.note}</p>
        </div>
      </div>
      <div className="border-t border-cloud/10">
        <div className="container-page flex flex-col justify-between gap-2 py-5 text-xs leading-4 text-cloud/60 sm:flex-row">
          <p>{t.rights}</p>
          <p>{t.project}</p>
        </div>
      </div>
    </footer>
  )
}
