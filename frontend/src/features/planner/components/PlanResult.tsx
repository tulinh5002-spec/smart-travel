import { useCallback, useEffect, useRef, useState } from 'react'
import { useNavigate } from 'react-router-dom'
import pencilIcon from '@/assets/figma/icons/pencil.svg'
import saveIcon from '@/assets/figma/icons/save.svg'
import { useAuth } from '@/features/auth/AuthContext'
import { useSaveItinerary } from '@/features/itinerary/api'
import { ItineraryView } from '@/features/itinerary/components/ItineraryView'
import { defaultTitle, toRecomputeBody } from '@/features/itinerary/itinerary'
import { navyBtn } from '@/features/itinerary/styles'
import type { PlaceRef } from '@/features/planner/draft'
import { markPendingSave, saveResult, takePendingSave } from '@/features/planner/result'
import { tokenStore } from '@/shared/api/auth-token'
import { ApiError } from '@/shared/api/client'
import type { TripPlan } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.itinerary

/**
 * Kết quả "Nhờ AI lập" (Figma 05f): lộ trình + "Lưu chuyến đi" / "Sửa yêu cầu". Chưa đăng nhập thì đi đăng nhập
 * (kết quả giữ trong sessionStorage) và tự lưu khi quay lại; lưu xong mở /itineraries/:id.
 */
export function PlanResult({ plan, mustInclude, onEdit }: {
  plan: TripPlan
  mustInclude: readonly PlaceRef[]
  onEdit: () => void
}) {
  const { user, ready } = useAuth()
  const navigate = useNavigate()
  const save = useSaveItinerary()
  const [error, setError] = useState<string | null>(null)
  const headingRef = useRef<HTMLHeadingElement>(null)

  // Màn kết quả thay cho form: về đầu trang, focus tiêu đề (trình đọc màn hình đọc kết quả)
  useEffect(() => {
    window.scrollTo(0, 0)
    headingRef.current?.focus()
  }, [plan])

  const toLogin = useCallback(() => {
    markPendingSave(plan)
    navigate('/login', { state: { from: '/planner/ai' } })
  }, [navigate, plan])

  const { mutate } = save
  const doSave = useCallback(() => {
    mutate({ title: defaultTitle(plan), plan: toRecomputeBody(plan) }, {
      onSuccess: (saved) => {
        saveResult(null)
        navigate(`/itineraries/${saved.id}`)
      },
      onError: (err) => {
        // Chỉ đi đăng nhập khi phiên đã mất thật (client xoá token). 401 mà token còn (refresh lỗi 5xx / mạng)
        // thì báo lỗi tại chỗ: /login thấy vẫn có user sẽ trả về đây và tự lưu lại → lặp vô hạn
        if (err instanceof ApiError && err.problem.status === 401 && !tokenStore.get()) {
          toLogin()
          return
        }
        // 409 LIST_FULL có câu tiếng Việt từ BE; lỗi khác dùng câu chung
        setError(err instanceof ApiError && err.problem.status === 409 && err.problem.detail
          ? err.problem.detail : t.saveFailed)
      },
    })
  }, [mutate, plan, navigate, toLogin])

  // Quay về sau khi đăng nhập để lưu: tự lưu đúng một lần
  useEffect(() => {
    if (ready && user && takePendingSave(plan)) doSave()
  }, [ready, user, doSave, plan])

  return (
    <ItineraryView
      plan={plan}
      title={defaultTitle(plan)}
      headingRef={headingRef}
      extraNames={mustInclude}
      alert={error && (
        <p role="alert" className="mt-5 rounded-field bg-destructive/15 px-4 py-3 text-sm font-semibold text-cloud">{error}</p>
      )}
      actions={(
        <>
          <button type="button" disabled={save.isPending || !ready} onClick={() => {
              setError(null)
              if (user) doSave()
              else toLogin()
            }}
            className={`${navyBtn} bg-sunset text-sunset-foreground shadow-btn hover:brightness-110`}>
            <img src={saveIcon} alt="" className="size-4" />
            {save.isPending ? t.saving : user || !ready ? t.save : t.loginToSave}
          </button>
          <button type="button" onClick={onEdit} className={`${navyBtn} bg-cloud/15 text-cloud hover:bg-cloud/25`}>
            <img src={pencilIcon} alt="" className="size-4" />
            {t.editRequest}
          </button>
        </>
      )}
    />
  )
}
