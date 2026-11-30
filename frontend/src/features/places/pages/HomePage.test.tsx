import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider, useLocation } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { AuthProvider } from '@/features/auth/AuthContext'
import { HomePage } from '@/features/places/pages/HomePage'
import { tokenStore } from '@/shared/api/auth-token'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

function SearchProbe() {
  const { search } = useLocation()
  return <p>search:{search}</p>
}

function renderHome(refresh: Response = json(401, {})) {
  vitest.stubGlobal('fetch', vitest.fn(() => Promise.resolve(refresh)))
  const router = createMemoryRouter([
    {
      element: <AuthProvider><Outlet /></AuthProvider>,
      children: [
        { path: '/', element: <HomePage /> },
        { path: '/search', element: <SearchProbe /> },
      ],
    },
  ])
  // Các khối dữ liệu dùng React Query (app thật bọc QueryClientProvider ở main.tsx)
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
}

describe('HomePage', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('ô tìm kiếm ở hero đưa bộ lọc lên URL của /search', async () => {
    renderHome()
    fireEvent.change(await screen.findByLabelText('Điểm đến'), { target: { value: '  Bà Nà ' } })
    fireEvent.change(screen.getByLabelText('Loại hình'), { target: { value: 'ATTRACTION' } })
    fireEvent.change(screen.getByLabelText('Thời gian'), { target: { value: '3' } })
    fireEvent.change(screen.getByLabelText('Ngân sách / điểm'), { target: { value: '300000' } })
    fireEvent.click(screen.getByRole('button', { name: 'Tìm kiếm' }))
    expect(await screen.findByText('search:?q=B%C3%A0+N%C3%A0&category=ATTRACTION&days=3&priceMax=300000')).toBeInTheDocument()
  })

  it('không chọn gì thì URL không kèm bộ lọc nào (kể cả days)', async () => {
    renderHome()
    fireEvent.click(await screen.findByRole('button', { name: 'Tìm kiếm' }))
    expect(await screen.findByText('search:')).toBeInTheDocument()
  })

  it('có các khối theo Figma và ghi rõ số liệu lộ trình chỉ là ví dụ', async () => {
    renderHome()
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('Khởi đầu hành trình')
    for (const name of ['Hỏi bất cứ điều gì về Đà Nẵng', 'Lịch trình cá nhân hóa trong chưa đầy 1 giây', 'Chọn gói phù hợp với bạn', 'Giải đáp thắc mắc']) {
      expect(screen.getByRole('heading', { name })).toBeInTheDocument()
    }
    expect(screen.getByText(/Ví dụ minh hoạ/)).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Trò chuyện với AI' })).toHaveAttribute('href', '/chat')
  })

  it('khách thấy nút "Tạo tài khoản" ở khối CTA', async () => {
    renderHome()
    expect(await screen.findByRole('link', { name: 'Tạo tài khoản' })).toHaveAttribute('href', '/register')
    expect(screen.getByRole('link', { name: 'Dùng miễn phí' })).toHaveAttribute('href', '/register')
  })

  it('nút "Tạo tài khoản" ở khối CTA ẩn khi đã đăng nhập', async () => {
    renderHome(json(200, { accessToken: 't', user: { id: 1, email: 'a@b.vn', displayName: 'An', role: 'USER' } }))
    await screen.findByRole('link', { name: 'Khám phá ngay' })
    await vitest.waitFor(() => expect(tokenStore.get()).toBe('t'))
    expect(screen.queryByRole('link', { name: 'Tạo tài khoản' })).toBeNull()
    // Đã dùng gói Free rồi: không đưa sang /register (trang đó sẽ đẩy về trang chủ)
    expect(screen.getByRole('link', { name: 'Dùng miễn phí' })).toHaveAttribute('href', '/planner')
  })
})
