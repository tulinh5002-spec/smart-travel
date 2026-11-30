import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, ApiError } from '@/shared/api/client'
import type { Itinerary, ItinerarySummary, RecomputeBody, TripPlan } from '@/shared/api/types'

const TIMEOUT_MS = 15_000

export const itineraryKeys = {
  list: ['itineraries'] as const,
  detail: (id: number) => ['itineraries', id] as const,
}

/** Không gọi lại lỗi 4xx (404 lộ trình không tồn tại / không phải của mình). */
const retry = (count: number, err: unknown) =>
  !(err instanceof ApiError && err.problem.status >= 400 && err.problem.status < 500) && count < 1

/** POST /itineraries: BE tính lại rồi lưu; kết quả đưa luôn vào cache chi tiết để mở trang không phải tải lại. */
export function useSaveItinerary() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (body: { title: string; plan: RecomputeBody }) =>
      api<Itinerary>('/itineraries', { method: 'POST', body: JSON.stringify(body) }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: (saved) => {
      client.setQueryData(itineraryKeys.detail(saved.id), saved)
      void client.invalidateQueries({ queryKey: itineraryKeys.list, exact: true })
    },
  })
}

export function useItineraries() {
  return useQuery({
    queryKey: itineraryKeys.list,
    queryFn: () => api<ItinerarySummary[]>('/itineraries', undefined, { timeoutMs: TIMEOUT_MS }),
    retry,
  })
}

export function useItinerary(id: number) {
  return useQuery({
    queryKey: itineraryKeys.detail(id),
    queryFn: () => api<Itinerary>(`/itineraries/${id}`, undefined, { timeoutMs: TIMEOUT_MS }),
    enabled: Number.isSafeInteger(id) && id > 0,
    retry,
  })
}

/** Lộ trình xem qua link chia sẻ (GET /public/itineraries/{token}): bỏ các trường riêng tư. */
export type SharedItinerary = Omit<Itinerary, 'id' | 'version' | 'shareToken' | 'createdAt'>

/** Tính lại lộ trình sau mỗi thao tác sửa (BE tính giờ, tiền, cảnh báo). */
export function useRecompute() {
  return useMutation({
    mutationFn: (body: RecomputeBody) =>
      api<TripPlan>('/itineraries/recompute', { method: 'POST', body: JSON.stringify(body) }, { timeoutMs: TIMEOUT_MS }),
  })
}

/** Ghi kết quả vào cache chi tiết + làm mới danh sách /trips. */
function useStore() {
  const client = useQueryClient()
  return (saved: Itinerary) => {
    client.setQueryData(itineraryKeys.detail(saved.id), saved)
    void client.invalidateQueries({ queryKey: itineraryKeys.list, exact: true })
  }
}

/** PUT /itineraries/{id}: lưu thay đổi kèm version (409 VERSION_CONFLICT khi đã bị sửa ở nơi khác). */
export function useUpdateItinerary(id: number) {
  const store = useStore()
  return useMutation({
    mutationFn: (body: { title: string; plan: RecomputeBody; version: number }) =>
      api<Itinerary>(`/itineraries/${id}`, { method: 'PUT', body: JSON.stringify(body) }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: store,
  })
}

/** PATCH /itineraries/{id}: đổi tên. */
export function useRenameItinerary(id: number) {
  const store = useStore()
  return useMutation({
    mutationFn: (body: { title: string; version: number }) =>
      api<Itinerary>(`/itineraries/${id}`, { method: 'PATCH', body: JSON.stringify(body) }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: store,
  })
}

export function useDuplicateItinerary() {
  const store = useStore()
  return useMutation({
    mutationFn: (id: number) =>
      api<Itinerary>(`/itineraries/${id}/duplicate`, { method: 'POST' }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: store,
  })
}

export function useDeleteItinerary() {
  const client = useQueryClient()
  return useMutation({
    mutationFn: (id: number) => api<void>(`/itineraries/${id}`, { method: 'DELETE' }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: (_, id) => {
      client.removeQueries({ queryKey: itineraryKeys.detail(id), exact: true })
      void client.invalidateQueries({ queryKey: itineraryKeys.list, exact: true })
    },
  })
}

/** Bật (`on`) / tắt chia sẻ; cập nhật `shareToken` trong cache chi tiết. */
export function useShareItinerary(id: number) {
  const client = useQueryClient()
  return useMutation({
    mutationFn: async (on: boolean) => {
      if (!on) {
        await api<void>(`/itineraries/${id}/share`, { method: 'DELETE' }, { timeoutMs: TIMEOUT_MS })
        return null
      }
      const r = await api<{ shareToken: string }>(`/itineraries/${id}/share`, { method: 'POST' }, { timeoutMs: TIMEOUT_MS })
      return r.shareToken
    },
    onSuccess: (token) => {
      client.setQueryData<Itinerary>(itineraryKeys.detail(id), (old) => (old ? { ...old, shareToken: token } : old))
      void client.invalidateQueries({ queryKey: itineraryKeys.list, exact: true })
    },
  })
}

export function useSharedItinerary(token: string) {
  return useQuery({
    queryKey: ['shared-itinerary', token],
    queryFn: () => api<SharedItinerary>(`/public/itineraries/${encodeURIComponent(token)}`, undefined, { timeoutMs: TIMEOUT_MS }),
    enabled: SHARE_TOKEN.test(token),
    retry,
  })
}

/** Token chia sẻ hợp lệ (khớp BE); sai dạng thì trang hiện "không tìm thấy" mà không gọi API. */
export const SHARE_TOKEN = /^[A-Za-z0-9_-]{1,40}$/

export function useCopySharedItinerary(token: string) {
  const store = useStore()
  return useMutation({
    mutationFn: () =>
      api<Itinerary>(`/public/itineraries/${encodeURIComponent(token)}/copy`, { method: 'POST' }, { timeoutMs: TIMEOUT_MS }),
    onSuccess: store,
  })
}
