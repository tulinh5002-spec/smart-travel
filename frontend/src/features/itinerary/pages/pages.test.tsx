import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { AuthProvider, useAuth } from '@/features/auth/AuthContext'
import { RequireAuth } from '@/features/auth/guards'
import { ItineraryPage } from '@/features/itinerary/pages/ItineraryPage'
import { TripsPage } from '@/features/itinerary/pages/TripsPage'
import type { Itinerary, ItinerarySummary } from '@/shared/api/types'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const USER = { id: 1, email: 'a@example.com', displayName: 'An', role: 'USER' as const }

const summary: ItinerarySummary = {
  id: 5, title: 'Đà Nẵng 3N2Đ – Biển', mode: 'AI', startDate: '2026-11-30', days: 3, grand: 7_875_000,
  coverImageUrl: '/images/places/bai-bien-my-khe.jpg', shared: false, updatedAt: '2026-11-24T08:00:00Z',
}

const itinerary: Itinerary = {
  id: 5, title: 'Đà Nẵng 3N2Đ – Biển', mode: 'AI', version: 0, shareToken: null, narrative: null,
  createdAt: '2026-11-14T03:00:00Z', updatedAt: '2026-11-14T11:24:00Z',
  request: { mode: 'AI', startDate: '2026-11-30', days: 1, adults: 2, children: 0, transport: 'MOTORBIKE' } as Itinerary['request'],
  hotel: null, budgetVnd: null, warnings: [], unscheduled: [],
  totals: { lodging: 0, meals: 0, tickets: 25_000, transport: 0, other: 0, grand: 25_000 },
  days: [{ dayIndex: 1, date: '2026-11-30', zone: 'TRUNG_TAM', title: 'Trung tâm Đà Nẵng', items: [] }],
}

type Routes = Record<string, () => Response | Promise<Response>>

function setup(path: string, routes: Routes, loggedIn = true) {
  const calls: string[] = []
  vitest.stubGlobal('fetch', vitest.fn((input: RequestInfo | URL) => {
    const url = String(input)
    calls.push(url)
    if (url.endsWith('/auth/refresh')) {
      return Promise.resolve(loggedIn ? json(200, { accessToken: 't', user: USER }) : json(401, { status: 401 }))
    }
    const key = Object.keys(routes).find((k) => url.endsWith(k))
    return Promise.resolve(key ? routes[key]() : json(404, { status: 404 }))
  }))
  const router = createMemoryRouter([{
    element: <AuthProvider><Outlet /></AuthProvider>,
    children: [
      { element: <RequireAuth />, children: [
        { path: '/trips', element: <TripsPage /> },
        { path: '/itineraries/:id', element: <ItineraryPage /> },
      ] },
      { path: '/login', element: <p>Trang đăng nhập</p> },
      { path: '/planner', element: <p>Trang lập lịch</p> },
    ],
  }], { initialEntries: [path] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return { router, calls }
}

afterEach(() => {
  vitest.unstubAllGlobals()
})

describe('/trips', () => {
  it('chưa đăng nhập → /login kèm from', async () => {
    const { router } = setup('/trips', {}, false)
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(router.state.location.state).toEqual({ from: '/trips' })
  })

  it('thẻ lộ trình: ảnh, số ngày, tên (link), khoảng ngày, tổng tiền; số lượng trên tab', async () => {
    setup('/trips', { '/api/v1/itineraries': () => json(200, [summary]) })
    const link = await screen.findByRole('link', { name: 'Đà Nẵng 3N2Đ – Biển' })
    expect(link).toHaveAttribute('href', '/itineraries/5')
    const card = link.closest('li')!
    expect(within(card).getByText('3 ngày')).toBeInTheDocument()
    expect(within(card).getByText('30/11/2026 → 02/12/2026')).toBeInTheDocument()
    expect(within(card).getByText('7.875.000đ')).toBeInTheDocument()
    expect(card.querySelector('img')).toHaveAttribute('src', '/images/places/bai-bien-my-khe.jpg')
    expect(screen.getByRole('tab', { name: 'Chuyến đã lưu (1)' })).toHaveAttribute('aria-selected', 'true')
  })

  it('chưa lưu gì → trạng thái rỗng + "Lập lịch trình"; tab Điểm muốn đi / Yêu thích có trạng thái rỗng', async () => {
    const { router } = setup('/trips', { '/api/v1/itineraries': () => json(200, []) })
    expect(await screen.findByText('Bạn chưa lưu chuyến đi nào')).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Lập lịch trình' })).toHaveAttribute('href', '/planner')

    const tab = screen.getByRole('tab', { name: 'Chuyến đã lưu (0)' })
    fireEvent.keyDown(tab, { key: 'ArrowRight' })
    expect(screen.getByRole('tab', { name: 'Điểm muốn đi' })).toHaveFocus()
    expect(router.state.location.search).toBe('?tab=wishlist')
    expect(screen.getByText('Chưa có điểm muốn đi')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('tab', { name: 'Yêu thích' }))
    expect(screen.getByText('Chưa có địa điểm yêu thích')).toBeInTheDocument()
  })

  it('lỗi tải → "Thử lại" gọi lại', async () => {
    let n = 0
    // 5xx: hook tự gọi lại 1 lần rồi mới báo lỗi
    setup('/trips', { '/api/v1/itineraries': () => (++n <= 2 ? json(500, { status: 500 }) : json(200, [summary])) })
    fireEvent.click(await screen.findByRole('button', { name: 'Thử lại' }, { timeout: 4000 }))
    expect(await screen.findByRole('link', { name: 'Đà Nẵng 3N2Đ – Biển' })).toBeInTheDocument()
  })
})

describe('đổi người dùng trên cùng tab', () => {
  it('A đăng xuất, B đăng nhập → /trips tải lại danh sách của B, không hiện lộ trình của A từ cache', async () => {
    let me: 'A' | 'B' = 'A'
    let listCalls = 0
    vitest.stubGlobal('fetch', vitest.fn((input: RequestInfo | URL) => {
      const url = String(input)
      if (url.endsWith('/auth/refresh')) return Promise.resolve(json(200, { accessToken: 'ta', user: USER }))
      if (url.endsWith('/auth/logout')) return Promise.resolve(new Response(null, { status: 204 }))
      if (url.endsWith('/auth/login')) {
        me = 'B'
        return Promise.resolve(json(200, { accessToken: 'tb', user: { ...USER, id: 2, displayName: 'Bình' } }))
      }
      if (url.endsWith('/api/v1/itineraries')) {
        listCalls++
        return Promise.resolve(json(200, me === 'A' ? [{ ...summary, title: 'Chuyến riêng của A' }] : []))
      }
      return Promise.resolve(json(404, { status: 404 }))
    }))
    function Switch() {
      const { logout, login } = useAuth()
      return (
        <button type="button" onClick={() => void logout().then(() => login('b@example.com', 'x'))}>Đổi tài khoản</button>
      )
    }
    const router = createMemoryRouter([{
      element: <AuthProvider><Outlet /></AuthProvider>,
      children: [
        { element: <RequireAuth />, children: [{ path: '/trips', element: <TripsPage /> }] },
        { path: '/switch', element: <Switch /> },
        { path: '/login', element: <p>Trang đăng nhập</p> },
      ],
    }], { initialEntries: ['/trips'] })
    // staleTime như app thật: nếu không xoá cache thì lần mở lại /trips dùng luôn dữ liệu của A
    const client = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: 30_000 } } })
    render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
    expect(await screen.findByRole('link', { name: 'Chuyến riêng của A' })).toBeInTheDocument()

    await act(async () => { await router.navigate('/switch') })
    fireEvent.click(screen.getByRole('button', { name: 'Đổi tài khoản' }))
    await waitFor(() => expect(me).toBe('B'))
    await act(async () => { await router.navigate('/trips') })
    expect(await screen.findByText('Bạn chưa lưu chuyến đi nào')).toBeInTheDocument()
    expect(screen.queryByText('Chuyến riêng của A')).toBeNull()
    expect(listCalls).toBe(2)
  })
})

describe('/itineraries/:id', () => {
  it('hiện lộ trình đã lưu: tên, nhãn đã lưu, link về Chuyến đi của tôi, cách tạo', async () => {
    setup('/itineraries/5', { '/api/v1/itineraries/5': () => json(200, itinerary) })
    expect(await screen.findByRole('heading', { level: 1, name: 'Đà Nẵng 3N2Đ – Biển' })).toBeInTheDocument()
    expect(screen.getByText(/^Đã lưu · cập nhật \d{2}\/11, \d{2}:24$/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Chuyến đi của tôi' })).toHaveAttribute('href', '/trips')
    expect(screen.getByText(/^Tạo bằng AI · \d{2}\/11\/2026$/)).toBeInTheDocument()
    expect(screen.getByText('Chưa đặt ngân sách')).toBeInTheDocument()
    expect(screen.queryByRole('progressbar')).toBeNull()
  })

  it('404 (không tồn tại / của người khác) → "Không tìm thấy lộ trình", chỉ gọi 1 lần', async () => {
    const { calls } = setup('/itineraries/9', {})
    expect(await screen.findByRole('heading', { name: 'Không tìm thấy lộ trình' })).toBeInTheDocument()
    expect(calls.filter((u) => u.endsWith('/itineraries/9'))).toHaveLength(1)
  })

  it.each(['abc', '0', '000', '-1'])('id không hợp lệ (%s) → "Không tìm thấy", không gọi API', async (raw) => {
    const { calls } = setup(`/itineraries/${raw}`, {})
    expect(await screen.findByRole('heading', { name: 'Không tìm thấy lộ trình' })).toBeInTheDocument()
    expect(calls.some((u) => u.includes('/itineraries/'))).toBe(false)
  })
})
