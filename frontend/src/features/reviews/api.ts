import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { useAuth } from '@/features/auth/AuthContext'
import { api } from '@/shared/api/client'
import type { Page, Review, ReviewSort } from '@/shared/api/types'

export const REVIEW_PAGE_SIZE = 10

/**
 * Review của một địa điểm. `page` 0-based. Khoá theo user vì `mine` và thứ tự (review của mình đứng đầu trang 0)
 * phụ thuộc người gọi; chờ khôi phục phiên xong mới gọi để không phải tải lại ngay sau đó.
 */
export function useReviews(placeId: number, sort: ReviewSort, page: number) {
  const { user, ready } = useAuth()
  return useQuery({
    queryKey: ['reviews', placeId, user?.id ?? 0, sort, page],
    queryFn: () => api<Page<Review>>(`/places/${placeId}/reviews?sort=${sort}&page=${page}`),
    enabled: ready,
    placeholderData: keepPreviousData,
  })
}

export interface ReviewInput {
  rating: number
  content: string
}

/** Sau mỗi thay đổi: tải lại review + rating của địa điểm (trang chi tiết và thẻ ở danh sách). */
function useInvalidate(placeId: number, slug: string) {
  const qc = useQueryClient()
  return () =>
    Promise.all([
      qc.invalidateQueries({ queryKey: ['reviews', placeId] }),
      qc.invalidateQueries({ queryKey: ['place', slug] }),
      qc.invalidateQueries({ queryKey: ['places'] }),
    ])
}

export function useSaveReview(placeId: number, slug: string) {
  const invalidate = useInvalidate(placeId, slug)
  return useMutation({
    mutationFn: ({ id, ...body }: ReviewInput & { id?: number }) =>
      id == null
        ? api<Review>(`/places/${placeId}/reviews`, { method: 'POST', body: JSON.stringify(body) })
        : api<Review>(`/reviews/${id}`, { method: 'PUT', body: JSON.stringify(body) }),
    onSettled: invalidate,
  })
}

export function useDeleteReview(placeId: number, slug: string) {
  const invalidate = useInvalidate(placeId, slug)
  return useMutation({
    mutationFn: (id: number) => api<void>(`/reviews/${id}`, { method: 'DELETE' }),
    onSettled: invalidate,
  })
}

export function useReportReview(placeId: number, slug: string) {
  const invalidate = useInvalidate(placeId, slug)
  return useMutation({
    mutationFn: (id: number) => api<void>(`/reviews/${id}/report`, { method: 'POST', body: '{}' }),
    // Đủ ngưỡng thì review bị ẩn và rating đổi: tải lại
    onSuccess: invalidate,
  })
}
