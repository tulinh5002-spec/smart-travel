import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { useAuth } from '@/features/auth/AuthContext'
import { SHARE_TOKEN, useCopySharedItinerary, useSharedItinerary } from '@/features/itinerary/api'
import { ItineraryView } from '@/features/itinerary/components/ItineraryView'
import { formatUpdated } from '@/features/itinerary/itinerary'
import { ApiError } from '@/shared/api/client'
import { vi } from '@/shared/i18n/vi'

const t = vi.itinerary
const s = vi.itinerary.shared
const btn = 'inline-flex items-center justify-center rounded-full px-6 py-3 font-semibold transition disabled:cursor-not-allowed disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring'

/** /share/:token (PRD US4.5): lộ trình chỉ đọc qua link chia sẻ, không cần đăng nhập; "Tạo bản sao cho tôi" cần đăng nhập. */
export function SharedItineraryPage() {
  const { token = '' } = useParams()
  const valid = SHARE_TOKEN.test(token)
  const query = useSharedItinerary(token)
  const copy = useCopySharedItinerary(token)
  const { user } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  const notFound = !valid || (query.error instanceof ApiError && query.error.problem.status === 404)

  if (notFound) {
    return (
      <div className="container-page py-16 text-center">
        <h1 className="text-2xl font-bold">{s.notFound}</h1>
        <p className="mt-2 text-muted-foreground">{s.notFoundBody}</p>
        <Link to="/" className={`${btn} mt-6 bg-primary text-primary-foreground shadow-btn hover:brightness-110`}>{s.home}</Link>
      </div>
    )
  }
  // Đã có dữ liệu mà lần tải lại nền lỗi (5xx) thì vẫn hiện nội dung cũ
  if (query.isError && !query.data) {
    return (
      <div role="alert" className="container-page py-16 text-center">
        <p>{t.loadFailed}</p>
        <button type="button" onClick={() => void query.refetch()} className={`${btn} mt-4 border hover:bg-muted`}>{t.retry}</button>
      </div>
    )
  }
  if (!query.data) {
    return (
      <div aria-busy="true" className="container-page pt-10 pb-20">
        <span className="sr-only">{t.loading}</span>
        <div className="h-56 animate-pulse rounded-card bg-muted motion-reduce:animate-none" />
      </div>
    )
  }

  const it = query.data
  const navyBtn = `${btn} border border-cloud/30 px-5 py-2.5 text-sm text-cloud hover:bg-cloud/10`
  const onCopy = () => {
    if (!user) {
      navigate('/login', { state: { from: location.pathname } })
      return
    }
    copy.mutate(undefined, { onSuccess: (mine) => navigate(`/itineraries/${mine.id}`) })
  }
  const copyError = copy.error instanceof ApiError && copy.error.problem.status === 409 && copy.error.problem.detail
    ? copy.error.problem.detail
    : copy.isError ? t.actions.failed : null

  return (
    <ItineraryView
      plan={it}
      title={it.title}
      badge={(
        <span className="rounded-full bg-cloud/15 px-2.5 py-1 text-xs font-medium print:hidden">
          {s.badge} · {s.updated(formatUpdated(it.updatedAt))}
        </span>
      )}
      alert={copyError && <p role="alert" className="mt-5 rounded-2xl bg-sunset/20 px-4 py-3 text-sm">{copyError}</p>}
      actions={(
        <>
          <button type="button" onClick={onCopy} disabled={copy.isPending}
            className={`${btn} bg-sunset px-5 py-2.5 text-sm text-white shadow-btn hover:brightness-110`}>
            {copy.isPending ? s.copying : user ? s.copy : s.loginToCopy}
          </button>
          <button type="button" onClick={() => window.print()} className={navyBtn}>{t.actions.print}</button>
        </>
      )}
    />
  )
}
