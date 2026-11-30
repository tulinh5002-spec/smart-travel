import { useEffect, useState } from 'react'
import { shouldAnnounceLoading } from '@/features/places/loadingAnnounce'

/** Độ trễ trước khi đổi chữ của live region, để trình đọc màn hình đã ghi nhận vùng. */
const ANNOUNCE_DELAY_MS = 100

/**
 * Khung chờ của trang chi tiết: dùng khi đang tải và làm fallback của route loader lúc tải trang lần đầu.
 * Live region "Đang tải…" nằm ngoài vùng aria-busy và mount rỗng rồi mới đổi chữ: trình đọc màn hình chỉ đọc thay đổi
 * của live region đã có sẵn, và được phép bỏ qua thay đổi bên trong vùng busy. Không đọc lặp: xem loadingAnnounce.
 */
export function PlaceDetailSkeleton() {
  const [message, setMessage] = useState('')
  useEffect(() => {
    const id = setTimeout(() => {
      if (shouldAnnounceLoading(window.location.pathname)) setMessage('Đang tải…')
    }, ANNOUNCE_DELAY_MS)
    return () => clearTimeout(id)
  }, [])
  return (
    <div className="container-page pt-8">
      <p className="sr-only" role="status">{message}</p>
      <div aria-busy="true">
        <div className="h-10 w-2/3 animate-pulse rounded-full bg-muted" />
        <div className="mt-6 h-[400px] animate-pulse rounded-card bg-muted" />
      </div>
    </div>
  )
}
