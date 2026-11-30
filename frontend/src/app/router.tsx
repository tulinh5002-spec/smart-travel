import { createBrowserRouter, Outlet, type LoaderFunctionArgs } from 'react-router-dom'
import { AppShellFallback } from '@/app/AppShellFallback'
import { Layout } from '@/app/Layout'
import { NotFoundPage } from '@/app/NotFoundPage'
import { AuthProvider } from '@/features/auth/AuthContext'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { HomePage } from '@/features/places/pages/HomePage'
import { placeQuery } from '@/features/places/api'
import { PlaceDetailPage } from '@/features/places/pages/PlaceDetailPage'
import { queryClient } from '@/shared/api/queryClient'
import { SearchPage } from '@/features/places/pages/SearchPage'
import { WeatherPage } from '@/features/weather/pages/WeatherPage'
import { AiPlannerPage } from '@/features/planner/pages/AiPlannerPage'
import { PlannerChoosePage } from '@/features/planner/pages/PlannerChoosePage'
import { RequireAuth } from '@/features/auth/guards'
import { ItineraryPage } from '@/features/itinerary/pages/ItineraryPage'
import { SharedItineraryPage } from '@/features/itinerary/pages/SharedItineraryPage'
import { TripsPage } from '@/features/itinerary/pages/TripsPage'
import { ChatPage } from '@/features/chat/pages/ChatPage'

function Root() {
  return (
    <AuthProvider>
      <Outlet />
    </AuthProvider>
  )
}

/**
 * Tải trước dữ liệu địa điểm để trang đã đủ cao khi ScrollRestoration khôi phục vị trí (F5 / Back). Nếu không, router
 * khôi phục ngay lúc trang mới có khung chờ (~1000px) nên vị trí bị kẹp lại (đã tái hiện: 1200 → 108).
 * - Retry theo placeQuery: 4xx không retry (slug sai → 1 request), 5xx/mạng retry 1 lần — loader là nơi duy nhất
 *   fetch khi vào trang (usePlace có retryOnMount:false), nên tắt retry ở đây từng làm lỗi thoáng qua hiện "Thử lại".
 *   Lỗi cuối cùng bỏ qua ở đây: trang tự xử lý qua usePlace (hiện 404 / "Thử lại").
 * - Chờ tối đa PLACE_LOADER_WAIT_MS: BE chậm/treo thì vẫn chuyển trang và hiện khung chờ (api() không có timeout,
 *   chờ vô hạn từng làm trang trắng / link như hỏng — đã tái hiện). Query vẫn chạy tiếp, usePlace nhận kết quả sau.
 *   Đánh đổi: BE chậm hơn ngưỡng này thì F5 khôi phục vị trí cuộn lúc trang mới có khung chờ (vị trí bị kẹp lại).
 */
const PLACE_LOADER_WAIT_MS = 1500

async function placeLoader({ params }: LoaderFunctionArgs) {
  let timer: ReturnType<typeof setTimeout> | undefined
  const load = queryClient
    .ensureQueryData(placeQuery(params.slug ?? ''))
    .catch(() => undefined) // trang tự hiển thị lỗi
  try {
    await Promise.race([load, new Promise((resolve) => { timer = setTimeout(resolve, PLACE_LOADER_WAIT_MS) })])
  } finally {
    clearTimeout(timer)
  }
  return null
}

export const routes = [
  {
    element: <Root />,
    // Ở route gốc để ScrollRestoration (trong Layout) chỉ mount khi đã có dữ liệu; xem AppShellFallback
    hydrateFallbackElement: <AppShellFallback />,
    children: [
      {
        element: <Layout />,
        children: [
          { path: '/', element: <HomePage /> },
          { path: '/search', element: <SearchPage /> },
          {
            path: '/places/:slug',
            element: <PlaceDetailPage />,
            loader: placeLoader,
          },
          { path: '/weather', element: <WeatherPage /> },
          { path: '/chat', element: <ChatPage /> },
          { path: '/planner', element: <PlannerChoosePage /> },
          { path: '/planner/ai', element: <AiPlannerPage /> },
          { path: '/share/:token', element: <SharedItineraryPage /> },
          {
            element: <RequireAuth />,
            children: [
              { path: '/trips', element: <TripsPage /> },
              { path: '/itineraries/:id', element: <ItineraryPage /> },
            ],
          },
          // Trang auth nằm trong Layout (có header/footer) theo Figma 10a/10b
          { path: '/login', element: <LoginPage /> },
          { path: '/register', element: <RegisterPage /> },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
]

export const router = createBrowserRouter(routes)
