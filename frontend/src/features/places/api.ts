import { keepPreviousData, useQuery } from '@tanstack/react-query'
import { api, ApiError } from '@/shared/api/client'
import type { Area, AutocompleteItem, Page, PlaceCard, PlaceDetail, PublicStats, Tag } from '@/shared/api/types'

const STATIC = { staleTime: 10 * 60_000 }

export function useAreas() {
  return useQuery({ queryKey: ['areas'], queryFn: () => api<Area[]>('/areas'), ...STATIC })
}

export function useTags() {
  return useQuery({ queryKey: ['tags'], queryFn: () => api<Tag[]>('/tags'), ...STATIC })
}

export function usePublicStats() {
  return useQuery({ queryKey: ['stats', 'public'], queryFn: () => api<PublicStats>('/stats/public'), ...STATIC })
}

/** `query`: chuỗi tham số đã dựng sẵn (searchParams.toApiQuery). Giữ trang cũ khi đổi bộ lọc để không nháy trắng. */
export function usePlaces(query: string) {
  return useQuery({
    queryKey: ['places', query],
    queryFn: () => api<Page<PlaceCard>>(`/places?${query}`),
    placeholderData: keepPreviousData,
  })
}

/**
 * Dùng chung cho usePlace và route loader của /places/:slug.
 * - Không retry lỗi 4xx (slug sai trả 404 thì retry vô ích); lỗi mạng/5xx retry 1 lần.
 * - retryOnMount: false — loader vừa báo lỗi thì trang hiện lỗi ngay (nút "Thử lại"), không gọi lại lần nữa
 *   (trước đó: 4 request, ~3,2 s mới thấy trang 404).
 * - Mỗi request tối đa PLACE_REQUEST_TIMEOUT_MS (api() không có timeout): BE treo thì hết giờ → retry 1 lần → "Thử lại",
 *   thay vì kẹt khung chờ mãi. Cố ý KHÔNG dùng `signal` của TanStack: dùng nó thì query bị huỷ khi mất hết observer
 *   (StrictMode mount→unmount→mount, hoặc lúc loader trao lại cho usePlace) và gọi lại từ đầu (đã đo: 3 request thay vì 2).
 */
export const PLACE_REQUEST_TIMEOUT_MS = 8000

export const placeQuery = (slug: string) => ({
  queryKey: ['place', slug],
  queryFn: () =>
    api<PlaceDetail>(`/places/${encodeURIComponent(slug)}`, undefined, { timeoutMs: PLACE_REQUEST_TIMEOUT_MS }),
  retry: (failures: number, error: Error) =>
    !(error instanceof ApiError && error.problem.status < 500) && failures < 1,
  retryOnMount: false,
})

export function usePlace(slug: string) {
  return useQuery(placeQuery(slug))
}

/** Gợi ý khi gõ (PRD US2.2): chỉ gọi từ 2 ký tự; `q` đã được debounce ở component. */
export function useAutocomplete(q: string) {
  const term = q.trim()
  return useQuery({
    queryKey: ['autocomplete', term],
    queryFn: ({ signal }) => api<AutocompleteItem[]>(`/places/autocomplete?q=${encodeURIComponent(term)}`, { signal }),
    enabled: term.length >= 2,
    staleTime: 60_000,
  })
}
