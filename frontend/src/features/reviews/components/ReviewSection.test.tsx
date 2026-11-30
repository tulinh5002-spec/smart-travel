import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { AuthProvider } from '@/features/auth/AuthContext'
import { ReviewSection } from '@/features/reviews/components/ReviewSection'
import { tokenStore } from '@/shared/api/auth-token'
import type { PlaceDetail, Review } from '@/shared/api/types'

const json = (status: number, body: unknown) =>
  new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const place = { id: 7, slug: 'cau-rong', avgRating: 4.5, reviewCount: 2 } as PlaceDetail
const USER = { id: 1, email: 'a@example.com', displayName: 'An', role: 'USER' }

const review = (over: Partial<Review>): Review => ({
  id: 1, rating: 5, content: 'Rất đẹp vào buổi tối', author: { id: 2, displayName: 'Bình' },
  createdAt: '2026-11-17T08:00:00Z', updatedAt: '2026-11-17T08:00:00Z', mine: false, ...over,
})

type Handler = (url: string, init?: RequestInit) => Response | undefined

/** fetch giả: refresh (đăng nhập hay không) + handler theo URL; trả lại danh sách lời gọi để kiểm tra. */
function setup({ loggedIn, reviews, handler }: { loggedIn: boolean; reviews: Review[]; handler?: Handler }) {
  const calls: { url: string; method: string; body?: string }[] = []
  vitest.stubGlobal('fetch', vitest.fn((url: string, init?: RequestInit) => {
    calls.push({ url, method: init?.method ?? 'GET', body: init?.body as string | undefined })
    if (url.endsWith('/auth/refresh')) {
      return Promise.resolve(loggedIn ? json(200, { accessToken: 'tok', user: USER }) : json(401, {}))
    }
    const custom = handler?.(url, init)
    if (custom) return Promise.resolve(custom)
    if (url.includes('/reviews?')) {
      return Promise.resolve(json(200, { items: reviews, page: 0, size: 10, total: reviews.length }))
    }
    return Promise.resolve(json(404, {}))
  }))
  const router = createMemoryRouter([
    {
      element: <AuthProvider><Outlet /></AuthProvider>,
      children: [
        { path: '/places/cau-rong', element: <ReviewSection place={place} /> },
        { path: '/login', element: <p>login page</p> },
      ],
    },
  ], { initialEntries: ['/places/cau-rong'] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return calls
}

describe('ReviewSection', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    vitest.restoreAllMocks()
    tokenStore.set(null)
  })

  it('khách: thấy review dạng text thuần, nút đăng nhập để viết và báo cáo dẫn tới /login', async () => {
    const html = '<img src=x onerror=alert(1)> hay lắm'
    setup({ loggedIn: false, reviews: [review({ content: html })] })
    expect(await screen.findByText(html)).toBeInTheDocument()
    expect(document.querySelector('img[src="x"]')).toBeNull()
    expect(screen.getByRole('img', { name: '5 trên 5 sao' })).toBeInTheDocument()
    expect(screen.getByRole('link', { name: 'Đăng nhập để viết review' })).toHaveAttribute('href', '/login')
    fireEvent.click(screen.getByRole('link', { name: 'Báo cáo' }))
    expect(await screen.findByText('login page')).toBeInTheDocument()
  })

  it('chưa có review thì hiện lời mời', async () => {
    setup({ loggedIn: false, reviews: [] })
    expect(await screen.findByText(/Chưa có review nào/)).toBeInTheDocument()
  })

  it('viết review: kiểm tra số sao/độ dài rồi POST nội dung đã bỏ khoảng trắng', async () => {
    const calls = setup({
      loggedIn: true, reviews: [],
      handler: (url, init) => (init?.method === 'POST' && url.endsWith('/places/7/reviews') ? json(201, review({ mine: true })) : undefined),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Viết review' }))
    fireEvent.click(screen.getByRole('button', { name: 'Gửi review' }))
    expect(screen.getByRole('alert')).toHaveTextContent('Hãy chọn số sao')
    fireEvent.click(screen.getByRole('radio', { name: '4 sao' }))
    fireEvent.change(screen.getByLabelText('Nội dung'), { target: { value: '  ngắn  ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi review' }))
    expect(screen.getByRole('alert')).toHaveTextContent('ít nhất 10 ký tự')
    fireEvent.change(screen.getByLabelText('Nội dung'), { target: { value: '  Cầu đẹp, phun lửa vui\n ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi review' }))
    await waitFor(() => expect(screen.queryByRole('button', { name: 'Gửi review' })).toBeNull())
    const post = calls.find((c) => c.method === 'POST' && c.url.endsWith('/places/7/reviews'))
    expect(JSON.parse(post!.body!)).toEqual({ rating: 4, content: 'Cầu đẹp, phun lửa vui' })
    // Tải lại danh sách sau khi gửi
    expect(calls.filter((c) => c.url.includes('/reviews?')).length).toBeGreaterThan(1)
  })

  it('báo lỗi ALREADY_REVIEWED từ BE', async () => {
    setup({
      loggedIn: true, reviews: [],
      handler: (_url, init) => (init?.method === 'POST' ? json(409, { status: 409, code: 'ALREADY_REVIEWED' }) : undefined),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Viết review' }))
    fireEvent.click(screen.getByRole('radio', { name: '5 sao' }))
    fireEvent.change(screen.getByLabelText('Nội dung'), { target: { value: 'Nội dung đủ dài rồi' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi review' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Bạn đã có review cho địa điểm này.')
  })

  it('đã có review: nút thành "Sửa review", form điền sẵn và gửi PUT', async () => {
    const calls = setup({
      loggedIn: true,
      reviews: [review({ id: 9, rating: 3, content: 'Nội dung cũ của tôi', mine: true, author: { id: 1, displayName: 'An' } }), review({})],
      handler: (_url, init) => (init?.method === 'PUT' ? json(200, review({ id: 9, mine: true })) : undefined),
    })
    expect(await screen.findByText('Review của bạn')).toBeInTheDocument()
    // Không tự báo cáo review của mình
    const mineItem = screen.getByText('Nội dung cũ của tôi').closest('li')!
    expect(within(mineItem).queryByRole('button', { name: 'Báo cáo' })).toBeNull()
    fireEvent.click(screen.getAllByRole('button', { name: 'Sửa review' })[0])
    expect(screen.getByLabelText('Nội dung')).toHaveValue('Nội dung cũ của tôi')
    expect(screen.getByRole('radio', { name: '3 sao' })).toBeChecked()
    fireEvent.click(screen.getByRole('radio', { name: '5 sao' }))
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await waitFor(() => expect(calls.some((c) => c.method === 'PUT' && c.url.endsWith('/reviews/9'))).toBe(true))
    expect(JSON.parse(calls.find((c) => c.method === 'PUT')!.body!)).toEqual({ rating: 5, content: 'Nội dung cũ của tôi' })
  })

  it('báo cáo: hỏi xác nhận, gửi một lần, 409 cũng coi như đã báo cáo', async () => {
    vitest.spyOn(window, 'confirm').mockReturnValue(true)
    const calls = setup({
      loggedIn: true, reviews: [review({ id: 1 }), review({ id: 2, content: 'Review thứ hai' })],
      handler: (url, init) => {
        if (init?.method !== 'POST') return undefined
        return url.endsWith('/reviews/1/report') ? json(204, null) : json(409, { status: 409, code: 'ALREADY_REPORTED' })
      },
    })
    await screen.findByText('Review thứ hai')
    const [b1, b2] = screen.getAllByRole('button', { name: 'Báo cáo' })
    fireEvent.click(b1)
    fireEvent.click(b2)
    await waitFor(() => expect(screen.getAllByText('Đã báo cáo')).toHaveLength(2))
    expect(calls.filter((c) => c.url.endsWith('/report'))).toHaveLength(2)
  })

  it('huỷ xác nhận thì không báo cáo', async () => {
    vitest.spyOn(window, 'confirm').mockReturnValue(false)
    const calls = setup({ loggedIn: true, reviews: [review({})] })
    fireEvent.click(await screen.findByRole('button', { name: 'Báo cáo' }))
    expect(calls.some((c) => c.url.endsWith('/report'))).toBe(false)
  })

  it('trang cuối rỗng sau khi review bị ẩn do báo cáo thì lùi về trang còn dữ liệu', async () => {
    vitest.spyOn(window, 'confirm').mockReturnValue(true)
    // jsdom không có scrollIntoView (đổi trang cuộn lên đầu khối)
    Element.prototype.scrollIntoView = vitest.fn()
    const page0 = Array.from({ length: 10 }, (_, i) => review({ id: 100 + i, content: `Review số ${i}` }))
    let hidden = false
    const calls = setup({
      loggedIn: true, reviews: [],
      handler: (url, init) => {
        if (init?.method === 'POST' && url.endsWith('/reviews/200/report')) {
          hidden = true
          return json(204, null)
        }
        if (url.includes('&page=1')) {
          return json(200, { items: hidden ? [] : [review({ id: 200, content: 'Review cuối' })], page: 1, size: 10, total: hidden ? 10 : 11 })
        }
        if (url.includes('&page=0')) return json(200, { items: page0, page: 0, size: 10, total: hidden ? 10 : 11 })
        return undefined
      },
    })
    await screen.findByText('Review số 0')
    fireEvent.click(screen.getByRole('button', { name: 'Trang 2' }))
    await screen.findByText('Review cuối')
    fireEvent.click(screen.getByRole('button', { name: 'Báo cáo' }))
    // Không kẹt ở trang 2 rỗng: quay về trang 1 và hiện lại danh sách
    expect(await screen.findByText('Review số 0')).toBeInTheDocument()
    expect(screen.queryByText('Review cuối')).toBeNull()
    expect(calls.filter((c) => c.url.includes('&page=1')).length).toBeGreaterThanOrEqual(2)
  })

  it('đổi sắp xếp gọi lại từ trang đầu', async () => {
    const calls = setup({ loggedIn: false, reviews: [review({})] })
    await screen.findByText('Rất đẹp vào buổi tối')
    fireEvent.change(screen.getByLabelText('Sắp xếp'), { target: { value: 'low' } })
    await waitFor(() => expect(calls.some((c) => c.url.endsWith('/places/7/reviews?sort=low&page=0'))).toBe(true))
  })
})
