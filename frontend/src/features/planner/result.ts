import type { TripPlan } from '@/shared/api/types'

/**
 * Giữ kết quả "Nhờ AI lập" trong sessionStorage (theo tab): F5 hoặc đi đăng nhập rồi quay lại vẫn thấy kết quả
 * (PRD US4.3). Cờ "lưu sau khi đăng nhập" để tự lưu một lần khi quay về.
 */
export const RESULT_KEY = 'planner.ai.result.v1'
export const PENDING_SAVE_KEY = 'planner.ai.saveAfterLogin'

function storage(): Storage | null {
  try {
    return window.sessionStorage
  } catch {
    return null
  }
}

/** Kiểm hình dạng tối thiểu: dữ liệu hỏng / phiên bản cũ thì bỏ (về form) thay vì làm vỡ trang. */
export function isPlan(v: unknown): v is TripPlan {
  if (!v || typeof v !== 'object') return false
  const p = v as Partial<TripPlan>
  return !!p.request && typeof p.request === 'object' && Array.isArray(p.days) && p.days.length > 0
    && p.days.every((d) => d && Array.isArray(d.items) && typeof d.date === 'string')
    && !!p.totals && typeof p.totals.grand === 'number' && Array.isArray(p.warnings)
}

export function loadResult(): TripPlan | null {
  try {
    const raw = storage()?.getItem(RESULT_KEY)
    if (!raw) return null
    const v: unknown = JSON.parse(raw)
    return isPlan(v) ? v : null
  } catch {
    return null
  }
}

export function saveResult(plan: TripPlan | null) {
  try {
    if (plan) storage()?.setItem(RESULT_KEY, JSON.stringify(plan))
    else storage()?.removeItem(RESULT_KEY)
  } catch {
    // Hết dung lượng / bị chặn: kết quả chỉ mất khi tải lại trang
  }
}

/**
 * Bật cờ "lưu sau khi đăng nhập" cho đúng kết quả này. Cờ ghi cả nội dung lộ trình: chỉ tự lưu khi kết quả đang hiện
 * sau khi quay lại trùng khớp (người dùng sửa yêu cầu / tạo lịch trình khác thì không tự lưu bản mới).
 */
export function markPendingSave(plan: TripPlan) {
  try {
    storage()?.setItem(PENDING_SAVE_KEY, JSON.stringify(plan))
  } catch {
    // bỏ qua
  }
}

export function clearPendingSave() {
  try {
    storage()?.removeItem(PENDING_SAVE_KEY)
  } catch {
    // bỏ qua
  }
}

/** Đọc rồi xoá cờ (chỉ tự lưu một lần); true khi cờ dành cho đúng `plan`. */
export function takePendingSave(plan: TripPlan): boolean {
  try {
    const s = storage()
    const v = s?.getItem(PENDING_SAVE_KEY)
    s?.removeItem(PENDING_SAVE_KEY)
    return v != null && v === JSON.stringify(plan)
  } catch {
    return false
  }
}
