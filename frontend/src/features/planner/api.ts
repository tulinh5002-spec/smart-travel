import { useMutation, useQuery } from '@tanstack/react-query'
import { api } from '@/shared/api/client'
import type { Page, PlaceCard, PlaceDetail, TripPlan, TripRequest } from '@/shared/api/types'
import type { PlaceRef } from '@/features/planner/draft'

/** PRD US4.1: kết quả dưới 1 s; chờ tối đa 15 s rồi báo lỗi (BE treo không làm kẹt màn "đang tạo"). */
export const GENERATE_TIMEOUT_MS = 15_000

export function useGenerateTrip() {
  return useMutation({
    mutationFn: (req: TripRequest) =>
      api<TripPlan>('/itineraries/generate', { method: 'POST', body: JSON.stringify(req) },
        { timeoutMs: GENERATE_TIMEOUT_MS }),
  })
}

const VISIT_CATEGORIES = new Set(['ATTRACTION', 'ACTIVITY', 'SHOPPING', 'CAFE'])

/** Tra id cho các slug điền sẵn từ URL (`?places=`); bỏ slug không tồn tại hoặc không phải điểm tham quan. */
export async function resolvePlaceSlugs(slugs: readonly string[]): Promise<PlaceRef[]> {
  const found = await Promise.all(slugs.map((slug) =>
    api<PlaceDetail>(`/places/${encodeURIComponent(slug)}`, undefined, { timeoutMs: 8000 }).catch(() => null)))
  return found
    .filter((p): p is PlaceDetail => p !== null && VISIT_CATEGORIES.has(p.category))
    .map((p) => ({ id: p.id, slug: p.slug, name: p.name }))
}

export const isVisitCategory = (category: string) => VISIT_CATEGORIES.has(category)

/** Tìm địa điểm cho ô "bắt buộc / loại trừ" (từ 2 ký tự; `term` đã debounce ở component). */
export function usePlaceSearch(term: string) {
  const q = term.trim()
  return useQuery({
    queryKey: ['planner', 'place-search', q],
    queryFn: ({ signal }) => api<Page<PlaceCard>>(`/places?q=${encodeURIComponent(q)}&size=10`, { signal }),
    enabled: q.length >= 2,
    staleTime: 60_000,
  })
}

/** Danh sách khách sạn cho lựa chọn "Chọn cụ thể" (seed hiện có rất ít khách sạn, 50 là đủ). */
export function useHotels(enabled: boolean) {
  return useQuery({
    queryKey: ['planner', 'hotels'],
    queryFn: () => api<Page<PlaceCard>>('/places?category=HOTEL&size=50'),
    enabled,
    staleTime: 10 * 60_000,
  })
}
