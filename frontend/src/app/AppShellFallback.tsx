import { Logo } from '@/components/site/Logo'
import { PlaceDetailSkeleton } from '@/features/places/components/PlaceDetailSkeleton'

/**
 * Fallback của route gốc khi lần tải đầu phải chờ route loader (hiện chỉ /places/:slug, tối đa 1,5 s).
 * Đặt ở route gốc (không ở route con) để Layout/ScrollRestoration chỉ mount khi đã có dữ liệu — mount sớm thì vị trí
 * cuộn bị khôi phục lúc trang mới có khung chờ (F5: 1200 → 108, đã tái hiện). Vì vậy dựng lại header tĩnh ở đây để
 * trang không trắng trơn.
 * Lưu ý: phần nội dung đang là khung chờ của trang chi tiết vì chỉ /places/:slug có loader; route khác thêm loader thì
 * phải đổi sang khung chờ chung. Header tĩnh chỉ có logo (menu cần AuthProvider) nên header đổi khi Layout thay vào.
 */
export function AppShellFallback() {
  return (
    <div className="flex min-h-screen flex-col">
      <header className="sticky top-0 z-50 border-b bg-background/90 backdrop-blur-[8px]">
        <div className="container-page flex h-16 items-center">
          <Logo compact />
        </div>
      </header>
      <main className="flex-1">
        <PlaceDetailSkeleton />
      </main>
    </div>
  )
}
