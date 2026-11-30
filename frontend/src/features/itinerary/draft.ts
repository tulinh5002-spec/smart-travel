import { isPlan } from '@/features/planner/result'
import type { TripPlan } from '@/shared/api/types'

/**
 * Nháp sửa lộ trình đã lưu, giữ trong sessionStorage (theo tab, theo user + id): hết phiên / đăng xuất thì trang bị gỡ
 * trước khi kịp hỏi lại, đăng nhập lại (hoặc F5) mở đúng lộ trình đó thì khôi phục nháp. `baseVersion` đi kèm nên nơi
 * khác đã lưu trong lúc đó thì "Lưu thay đổi" vẫn ra 409.
 */
export type Draft = { plan: TripPlan; baseVersion: number }

const key = (userId: number, id: number) => `itinerary.draft.v1:${userId}:${id}`

function storage(): Storage | null {
  try {
    return window.sessionStorage
  } catch {
    return null
  }
}

export function loadDraft(userId: number | null, id: number): Draft | null {
  if (userId === null) return null
  try {
    const raw = storage()?.getItem(key(userId, id))
    if (!raw) return null
    const v = JSON.parse(raw) as Partial<Draft>
    return Number.isInteger(v.baseVersion) && isPlan(v.plan) ? { plan: v.plan, baseVersion: v.baseVersion! } : null
  } catch {
    return null
  }
}

export function saveDraft(userId: number | null, id: number, draft: Draft | null) {
  if (userId === null) return
  try {
    if (draft) storage()?.setItem(key(userId, id), JSON.stringify(draft))
    else storage()?.removeItem(key(userId, id))
  } catch {
    // Hết dung lượng / bị chặn: nháp chỉ còn trong bộ nhớ
  }
}
