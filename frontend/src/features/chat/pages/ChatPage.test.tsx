import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi as vitest } from 'vitest'
import { AuthProvider } from '@/features/auth/AuthContext'
import type { ChatMessageDto, ChatQuota, ChatSessionSummary } from '@/features/chat/api'
import { ChatPage } from '@/features/chat/pages/ChatPage'
import { tokenStore } from '@/shared/api/auth-token'
import type { PlaceCard } from '@/shared/api/types'

// jsdom (pool vmThreads) không có ReadableStream toàn cục: lấy constructor từ body của Response (có sẵn)
const ReadableStream = new Response('x').body!.constructor as typeof globalThis.ReadableStream

const S1 = '11111111-1111-4111-8111-111111111111'
const S2 = '22222222-2222-4222-8222-222222222222'
const USER = { id: 1, email: 'u@example.com', displayName: 'U', role: 'USER' }

const json = (status: number, body?: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const place = (id: number, slug: string, name: string): PlaceCard => ({
  id, slug, name, category: 'FOOD', area: { slug: 'hai-chau', name: 'Hải Châu' }, imageUrl: null,
  avgRating: 4.5, reviewCount: 3, priceFrom: 40000, tags: [], avgVisitMinutes: 60, indoor: true, favorite: null, wishlisted: null, lat: 16, lng: 108,
})

const enc = new TextEncoder()

/** Stream SSE do test điều khiển từng sự kiện; huỷ (abort) → stream lỗi như trình duyệt thật. */
function controlledStream(signal?: AbortSignal | null) {
  let ctrl!: ReadableStreamDefaultController<Uint8Array>
  const body = new ReadableStream<Uint8Array>({ start(c) { ctrl = c } })
  signal?.addEventListener('abort', () => ctrl.error(new DOMException('Aborted', 'AbortError')))
  return {
    res: new Response(body as unknown as BodyInit, { status: 200, headers: { 'Content-Type': 'text/event-stream' } }),
    send: (event: string, data: unknown) => ctrl.enqueue(enc.encode(`event: ${event}\ndata: ${JSON.stringify(data)}\n\n`)),
    close: () => ctrl.close(),
  }
}

/** Response JSON có body về sau 500 ms (như mạng chậm), để trang kịp render trước khi đọc xong body */
function slowJson(status: number, data: unknown) {
  const body = new ReadableStream<Uint8Array>({
    start(c) {
      setTimeout(() => {
        c.enqueue(enc.encode(JSON.stringify(data)))
        c.close()
      }, 500)
    },
  })
  return new Response(body as unknown as BodyInit, { status, headers: { 'Content-Type': 'application/json' } })
}

interface Env {
  online?: boolean
  quota?: ChatQuota | null
  loggedIn?: boolean
  sessions?: ChatSessionSummary[]
  messages?: Record<string, ChatMessageDto[] | number>
  /** POST /chat/messages: trả Response cố định, hoặc null = stream do test điều khiển */
  post?: () => Response
  /** Đặt để /auth/refresh trả mã lỗi này (vd 503) thay vì theo `loggedIn` */
  refreshStatus?: number
  /** Khôi phục phiên đăng nhập chậm (ms) — như F5 trên BE thật */
  refreshDelayMs?: number
  /** Như BE: phiên của user → không có Bearer thì 404; quota theo Bearer (user 60) hay khách (20) */
  realAuth?: boolean
}

function setup(path: string, env: Env = {}) {
  const streams: ReturnType<typeof controlledStream>[] = []
  const posts: unknown[] = []
  const calls: string[] = []
  let quotaUsed = env.quota?.used ?? 0
  const fetchMock = vitest.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = init?.method ?? 'GET'
    calls.push(`${method} ${url.replace('/api/v1', '')}`)
    const authed = new Headers(init?.headers).has('authorization')
    if (url.endsWith('/auth/refresh')) {
      const res = env.refreshStatus ? json(env.refreshStatus, {}) : env.loggedIn ? json(200, { accessToken: 'tok', user: USER }) : json(401, {})
      return new Promise<Response>((r) => setTimeout(() => r(res), env.refreshDelayMs ?? 0))
    }
    if (url.endsWith('/ai/status')) return Promise.resolve(json(200, { online: env.online ?? true }))
    if (url.endsWith('/chat/quota')) {
      if (env.realAuth) return Promise.resolve(json(200, authed ? { used: 1, limit: 60, resetAt: null } : { used: 0, limit: 20, resetAt: null }))
      return Promise.resolve(env.quota === null ? json(404, {}) : json(200, { ...(env.quota ?? { limit: 20, resetAt: '2026-11-26T12:00:00Z' }), used: quotaUsed }))
    }
    if (url.endsWith('/chat/sessions') && method === 'GET') return Promise.resolve(json(200, env.sessions ?? []))
    const m = /\/chat\/sessions\/([^/]+)\/messages$/.exec(url)
    if (m) {
      if (env.realAuth && !authed) return Promise.resolve(json(404, { status: 404, code: 'NOT_FOUND' }))
      const v = env.messages?.[m[1]]
      return Promise.resolve(typeof v === 'number' ? json(v, { status: v }) : json(200, v ?? []))
    }
    if (/\/chat\/sessions\/[^/]+$/.test(url)) return Promise.resolve(json(204))
    if (url.endsWith('/chat/messages') && method === 'POST') {
      posts.push(JSON.parse(String(init?.body)))
      quotaUsed++
      if (env.post) return Promise.resolve(env.post())
      const s = controlledStream(init?.signal)
      streams.push(s)
      return Promise.resolve(s.res)
    }
    return Promise.resolve(json(404, {}))
  })
  vitest.stubGlobal('fetch', fetchMock)
  const router = createMemoryRouter([{
    element: <AuthProvider><Outlet /></AuthProvider>,
    children: [
      { path: '/chat', element: <ChatPage /> },
      { path: '/planner', element: <p>Trang planner</p> },
      { path: '/places/:slug', element: <p>Trang địa điểm</p> },
      { path: '/pricing', element: <p>Trang gói</p> },
      { path: '/login', element: <p>Trang đăng nhập</p> },
    ],
  }], { initialEntries: [path] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return { router, streams, posts, calls, fetchMock }
}

const input = () => screen.getByRole('textbox', { name: 'Câu hỏi cho trợ lý AI' })
/** Nút / ô nhập chỉ dùng được sau khi khôi phục phiên đăng nhập (`ready`) */
async function clickWhenReady(name: string) {
  const b = await screen.findByRole('button', { name })
  await waitFor(() => expect(b).toBeEnabled())
  fireEvent.click(b)
}
async function enabledInput() {
  await waitFor(() => expect(input()).toBeEnabled())
  return input()
}
const log = () => screen.getByRole('list', { name: 'Lịch sử trò chuyện' })

describe('ChatPage', () => {
  beforeEach(() => localStorage.clear())
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('màn trống (04a): lời chào, 5 câu gợi ý, bộ đếm, trạng thái trực tuyến, nhãn demo', async () => {
    setup('/chat')
    expect(await screen.findByText('Xin chào! Mình có thể giúp gì cho chuyến đi Đà Nẵng của bạn?')).toBeInTheDocument()
    await waitFor(() => expect(screen.getByRole('button', { name: 'Nếu trời mưa thì nên đi đâu?' })).toBeEnabled())
    expect(screen.getAllByRole('button', { name: /Đà Nẵng|đi đâu|ngon/ })).toHaveLength(5)
    expect(await screen.findByText('0/20 câu trong giờ này')).toBeInTheDocument()
    expect(screen.getByText(/Đang trực tuyến/)).toBeInTheDocument()
    expect(screen.getByText('Phiên bản demo')).toBeInTheDocument()
    expect(await screen.findByText('Chưa có cuộc trò chuyện nào')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Gửi' })).toBeDisabled()
  })

  it('hỏi → 3 chấm → stream → thẻ địa điểm, nguồn, cảnh báo giá, lập lịch trình; lưu phiên khách + ?s=', async () => {
    const { router, streams, posts, calls } = setup('/chat')
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')

    // 04c: tin người dùng + "đang trả lời", nút gửi thành nút Dừng
    expect(within(log()).getByText('Ăn gì ngon ở Đà Nẵng?')).toBeInTheDocument()
    expect(within(log()).getByText('Trợ lý đang trả lời')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Dừng trả lời' })).toBeInTheDocument()
    await waitFor(() => expect(posts).toEqual([{ message: 'Ăn gì ngon ở Đà Nẵng?' }]))

    const mq = place(3, 'mi-quang-ba-mua', 'Mì Quảng Bà Mua')
    await act(async () => {
      streams[0].send('meta', { sessionId: S1, sources: [{ key: 'P3', placeId: 3, slug: mq.slug, name: mq.name }, { key: 'G1', name: 'Cẩm nang ẩm thực' }] })
      streams[0].send('token', { t: 'Nên thử **Mì Quảng** [P3' })
    })
    await waitFor(() => expect(router.state.location.search).toBe(`?s=${S1}`))
    // trích dẫn còn dở ở cuối khi đang stream thì ẩn
    expect(within(log()).queryByText(/\[P3/)).toBeNull()
    await act(async () => {
      streams[0].send('token', { t: '] giá 40.000 đ [P99][G1].' })
      streams[0].send('done', { messageId: 9, warnings: [{ code: 'PRICE_MISMATCH', text: '40.000 đ' }], places: [mq], suggestPlanner: true })
      streams[0].close()
    })

    expect(await within(log()).findByText('Mì Quảng', { selector: 'strong' })).toBeInTheDocument()
    expect(within(log()).getByRole('link', { name: 'Nguồn: Mì Quảng Bà Mua' })).toHaveAttribute('href', '/places/mi-quang-ba-mua')
    expect(within(log()).getByLabelText('Nguồn: Cẩm nang ẩm thực')).toHaveTextContent('2')
    expect(within(log()).queryByText(/P99/)).toBeNull()
    expect(within(log()).getByText('Nguồn tham khảo: Mì Quảng Bà Mua · Cẩm nang ẩm thực')).toBeInTheDocument()
    const note = within(log()).getByRole('note')
    expect(note).toHaveTextContent('Giá 40.000 đ có thể chưa chính xác, xem chi tiết tại Mì Quảng Bà Mua')
    // thẻ địa điểm: ♥ và "Thêm vào chuyến đi" khoá tới D18
    const card = within(log()).getByRole('article')
    expect(within(card).getByRole('link', { name: 'Mì Quảng Bà Mua' })).toHaveAttribute('href', '/places/mi-quang-ba-mua')
    expect(within(card).getByRole('button', { name: /Thêm vào chuyến đi/ })).toBeDisabled()
    expect(within(log()).getByRole('link', { name: /Lập lịch trình chi tiết/ })).toHaveAttribute('href', '/planner')
    expect(within(log()).getByRole('button', { name: /Tạo lại/ })).toBeEnabled()
    expect(within(log()).getByRole('button', { name: /Sao chép/ })).toBeEnabled()

    // phiên của khách nằm trong localStorage + cột lịch sử; bộ đếm tải lại sau khi trả lời
    const saved = JSON.parse(localStorage.getItem('st.chat.guestSessions') ?? '[]') as ChatSessionSummary[]
    expect(saved.map((s) => [s.id, s.title])).toEqual([[S1, 'Ăn gì ngon ở Đà Nẵng?']])
    const history = screen.getByRole('complementary', { name: 'Lịch sử trò chuyện' })
    expect(within(history).getByRole('button', { name: 'Ăn gì ngon ở Đà Nẵng?' })).toHaveAttribute('aria-current', 'page')
    expect(await screen.findByText('1/20 câu trong giờ này')).toBeInTheDocument()
    // phiên vừa tạo không bị tải lại từ BE (không mất câu trả lời đang hiện)
    expect(calls.filter((c) => c.includes('/messages') && c.startsWith('GET'))).toEqual([])
  })

  it('Tạo lại gửi regenerate + sessionId; Sao chép bỏ trích dẫn', async () => {
    const writeText = vitest.fn(() => Promise.resolve())
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true })
    const { streams, posts } = setup('/chat')
    fireEvent.change(await enabledInput(), { target: { value: '  Giờ mở cửa Bà Nà?  ' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    await waitFor(() => expect(streams).toHaveLength(1))
    expect(input()).toHaveValue('')
    await act(async () => {
      streams[0].send('meta', { sessionId: S1, sources: [{ key: 'P1', slug: 'ba-na', name: 'Bà Nà' }] })
      streams[0].send('token', { t: 'Mở 7:00 [P1].' })
      streams[0].send('done', { messageId: 1, warnings: [], places: [], suggestPlanner: false })
      streams[0].close()
    })
    fireEvent.click(await within(log()).findByRole('button', { name: /Sao chép/ }))
    await waitFor(() => expect(writeText).toHaveBeenCalledWith('Mở 7:00.'))
    expect(await within(log()).findByRole('button', { name: /Đã chép/ })).toBeInTheDocument()
    expect(within(log()).queryByRole('link', { name: /Lập lịch trình chi tiết/ })).toBeNull()

    fireEvent.click(within(log()).getByRole('button', { name: /Tạo lại/ }))
    await waitFor(() => expect(posts).toHaveLength(2))
    expect(posts[1]).toEqual({ sessionId: S1, message: 'Giờ mở cửa Bà Nà?', regenerate: true })
    // câu trả lời cũ được thay, không thêm tin người dùng
    expect(within(log()).queryByText(/Mở 7:00/)).toBeNull()
    expect(within(log()).getAllByText('Giờ mở cửa Bà Nà?')).toHaveLength(1)
    await act(async () => {
      streams[1].send('token', { t: 'Mở 7:00 tới 22:00.' })
      streams[1].send('done', { messageId: 2, warnings: [], places: [], suggestPlanner: false })
      streams[1].close()
    })
    expect(await within(log()).findByText('Mở 7:00 tới 22:00.')).toBeInTheDocument()
  })

  it('gửi câu hỏi đã làm sạch (bidi, CRLF) như BE kiểm', async () => {
    const { posts } = setup('/chat')
    fireEvent.change(await enabledInput(), { target: { value: '\u202EGiờ\u202C mở cửa\r\nBà Nà?' } })
    fireEvent.click(screen.getByRole('button', { name: 'Gửi' }))
    await waitFor(() => expect(posts).toEqual([{ message: 'Giờ mở cửa\nBà Nà?' }]))
  })

  it('event AI_BUSY / AI_TIMEOUT có câu báo riêng', async () => {
    let n = 0
    setup('/chat', {
      post: () => {
        const s = controlledStream()
        s.send('meta', { sessionId: S1, sources: [] })
        s.send('error', { code: n++ === 0 ? 'AI_BUSY' : 'AI_TIMEOUT' })
        s.close()
        return s.res
      },
    })
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    expect(await within(log()).findByText(/Trợ lý đang bận trả lời các câu hỏi khác/)).toBeInTheDocument()
    fireEvent.click(within(log()).getByRole('button', { name: /Tạo lại/ }))
    expect(await within(log()).findByText(/Trợ lý trả lời quá lâu nên đã dừng/)).toBeInTheDocument()
  })

  it('Enter khi đang gõ bộ gõ (IME) hoặc Shift+Enter không gửi', async () => {
    const { posts } = setup('/chat')
    fireEvent.change(await enabledInput(), { target: { value: 'Ăn gì' } })
    fireEvent.keyDown(input(), { key: 'Enter', isComposing: true })
    fireEvent.keyDown(input(), { key: 'Enter', shiftKey: true })
    await new Promise((r) => setTimeout(r, 50))
    expect(posts).toEqual([])
    expect(input()).toHaveValue('Ăn gì')
  })

  it('Dừng: huỷ stream, giữ phần đã nhận, cho Tạo lại', async () => {
    const { streams } = setup('/chat')
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    await waitFor(() => expect(streams).toHaveLength(1))
    await act(async () => {
      streams[0].send('meta', { sessionId: S1, sources: [] })
      streams[0].send('token', { t: 'Mì Quảng' })
    })
    await within(log()).findByText('Mì Quảng')
    fireEvent.click(screen.getByRole('button', { name: 'Dừng trả lời' }))
    expect(await within(log()).findByText('Đã dừng trả lời.')).toBeInTheDocument()
    expect(within(log()).getByText('Mì Quảng')).toBeInTheDocument()
    expect(within(log()).getByRole('button', { name: /Tạo lại/ })).toBeEnabled()
    expect(screen.getByRole('button', { name: 'Gửi' })).toBeInTheDocument()
  })

  it('lỗi giữa chừng (event error): giữ chữ đã nhận, báo lỗi; trước meta thì Tạo lại gửi lại câu hỏi', async () => {
    let n = 0
    const { posts } = setup('/chat', {
      post: () => {
        n++
        const s = controlledStream()
        s.send('error', { code: 'INTERNAL_ERROR' })
        s.close()
        return n === 1 ? s.res : json(500, { code: 'INTERNAL_ERROR' })
      },
    })
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    expect(await within(log()).findByText('Chưa nhận được câu trả lời. Vui lòng thử lại.')).toBeInTheDocument()
    fireEvent.click(within(log()).getByRole('button', { name: /Tạo lại/ }))
    await waitFor(() => expect(posts).toHaveLength(2))
    expect(posts[1]).toEqual({ message: 'Ăn gì ngon ở Đà Nẵng?' })
    expect(await within(log()).findByText('Chưa nhận được câu trả lời. Vui lòng thử lại.')).toBeInTheDocument()
    expect(within(log()).getAllByText('Ăn gì ngon ở Đà Nẵng?')).toHaveLength(1)
  })

  it('AI tắt (US5.5): "đang bảo trì", khoá ô nhập và câu gợi ý', async () => {
    setup('/chat', { online: false })
    expect(await screen.findByText(/Trợ lý AI đang bảo trì\. Các tính năng khác/)).toBeInTheDocument()
    expect(screen.getByText(/Đang bảo trì/)).toBeInTheDocument()
    expect(input()).toBeDisabled()
    expect(input()).toHaveAttribute('placeholder', 'Trợ lý AI đang bảo trì')
    expect(screen.getByRole('button', { name: 'Ăn gì ngon ở Đà Nẵng?' })).toBeDisabled()
  })

  it('event AI_UNAVAILABLE giữa chừng → kiểm tra lại trạng thái AI', async () => {
    const { calls } = setup('/chat', {
      post: () => {
        const s = controlledStream()
        s.send('error', { code: 'AI_UNAVAILABLE' })
        s.close()
        return s.res
      },
    })
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    expect(await within(log()).findByText('Trợ lý AI đang bảo trì, vui lòng thử lại sau.')).toBeInTheDocument()
    await waitFor(() => expect(calls.filter((c) => c.endsWith('/ai/status')).length).toBeGreaterThanOrEqual(2))
  })

  it('hết lượt (US5.6): bộ đếm đủ → khoá ô nhập, báo giờ hỏi tiếp, link Xem các gói; 429 cũng khoá', async () => {
    setup('/chat', { quota: { used: 20, limit: 20, resetAt: '2026-11-26T12:00:00Z' } })
    expect(await screen.findByText('20/20 câu trong giờ này')).toBeInTheDocument()
    const banner = screen.getByText(/Bạn đã dùng hết lượt hỏi trong giờ này\. Có thể hỏi tiếp lúc/)
    expect(banner).toBeInTheDocument()
    expect(within(banner).getByRole('link', { name: 'Xem các gói' })).toHaveAttribute('href', '/pricing')
    expect(input()).toBeDisabled()
  })

  it('POST trả 429 RATE_LIMITED → báo trong câu trả lời + khoá ô nhập', async () => {
    // BE trả 429 khi bộ đếm đã đầy: sau câu này bộ đếm tải lại là 20/20
    setup('/chat', { quota: { used: 19, limit: 20, resetAt: '2026-11-26T12:00:00Z' }, post: () => json(429, { code: 'RATE_LIMITED', status: 429 }) })
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    expect(await within(log()).findByText('Bạn đã dùng hết lượt hỏi trong giờ này.')).toBeInTheDocument()
    expect(within(log()).getByRole('link', { name: 'Xem các gói' })).toHaveAttribute('href', '/pricing')
    expect(input()).toBeDisabled()
    expect(within(log()).queryByRole('button', { name: /Tạo lại/ })).toBeNull()
  })

  it('hết phiên đăng nhập khi gửi (POST 401 UNAUTHORIZED, refresh 401) → báo + link đăng nhập, câu hỏi về lại ô nhập', async () => {
    const env: Env = { loggedIn: true }
    env.post = () => {
      env.loggedIn = false // cookie refresh đã bị thu hồi
      return slowJson(401, { status: 401, code: 'UNAUTHORIZED' }) // body về chậm: trang kịp render giữa chừng
    }
    const { posts, router } = setup(`/chat?s=${S1}`, env)
    await enabledInput()
    fireEvent.change(input(), { target: { value: 'Giá vé Bà Nà?' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    // Body 401 về sau 500 ms: chờ rộng tay để máy bận không làm đỏ oan
    const alert = await screen.findByRole('alert', {}, { timeout: 3000 })
    expect(alert).toHaveTextContent('Phiên đăng nhập đã hết hạn nên câu hỏi chưa được gửi')
    expect(within(alert).getByRole('link', { name: 'Đăng nhập lại' })).toHaveAttribute('href', '/login')
    await waitFor(() => expect(input()).toHaveValue('Giá vé Bà Nà?'))
    expect(posts).toHaveLength(1)
    // "Đăng nhập lại" mang theo phiên + câu hỏi để quay về điền lại
    fireEvent.click(within(screen.getByRole('alert')).getByRole('link', { name: 'Đăng nhập lại' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(router.state.location.state).toEqual({ from: `/chat?${new URLSearchParams({ s: S1, q: 'Giá vé Bà Nà?' })}` })
  })

  it('bấm Dừng trong lúc chờ làm mới đăng nhập mà phiên đã hết → vẫn báo hết phiên và trả câu hỏi về ô nhập', async () => {
    const env: Env = { loggedIn: true }
    env.post = () => {
      env.loggedIn = false
      env.refreshDelayMs = 300 // làm mới chậm: kịp bấm Dừng (lượt gửi bị huỷ) trước khi biết phiên đã hết
      return json(401, { status: 401, code: 'UNAUTHORIZED' })
    }
    setup('/chat', env)
    await enabledInput()
    fireEvent.change(input(), { target: { value: 'Giá vé Bà Nà?' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    fireEvent.click(await screen.findByRole('button', { name: 'Dừng trả lời' }))
    expect(await screen.findByText(/Phiên đăng nhập đã hết hạn nên câu hỏi chưa được gửi/, {}, { timeout: 3000 })).toBeInTheDocument()
    await waitFor(() => expect(input()).toHaveValue('Giá vé Bà Nà?'))
  })

  it('hết phiên ở cuộc trò chuyện mới → gửi lại (khách) thành công thì tắt báo', async () => {
    const env: Env = { loggedIn: true }
    env.post = () => {
      env.loggedIn = false
      env.post = undefined // lần sau: stream bình thường (khách)
      return json(401, { status: 401, code: 'UNAUTHORIZED' })
    }
    const { streams } = setup('/chat', env)
    await enabledInput()
    fireEvent.change(input(), { target: { value: 'Giá vé Bà Nà?' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    expect(await screen.findByText(/Phiên đăng nhập đã hết hạn nên câu hỏi chưa được gửi/)).toBeInTheDocument()
    await waitFor(() => expect(input()).toHaveValue('Giá vé Bà Nà?'))
    await enabledInput()
    fireEvent.keyDown(input(), { key: 'Enter' })
    await waitFor(() => expect(streams).toHaveLength(1))
    expect(screen.queryByText(/Phiên đăng nhập đã hết hạn nên câu hỏi chưa được gửi/)).toBeNull()
  })

  it('POST 401 nhưng làm mới lỗi tạm thời (503, token còn) → không báo hết phiên, không điền lại ô nhập', async () => {
    const env: Env = { loggedIn: true }
    env.post = () => {
      env.refreshStatus = 503
      return json(401, { status: 401, code: 'UNAUTHORIZED' })
    }
    setup('/chat', env)
    await enabledInput()
    fireEvent.change(input(), { target: { value: 'Giá vé Bà Nà?' } })
    fireEvent.keyDown(input(), { key: 'Enter' })
    expect(await within(log()).findByText('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.')).toBeInTheDocument()
    expect(screen.queryByText(/câu hỏi chưa được gửi/)).toBeNull()
    expect(input()).toHaveValue('')
  })

  it('429 cũ nhưng bộ đếm (tải lại sau resetAt) còn lượt → mở khoá ô nhập', async () => {
    setup('/chat', { quota: { used: 0, limit: 20, resetAt: '2026-11-26T12:00:00Z' }, post: () => json(429, { code: 'RATE_LIMITED', status: 429 }) })
    await clickWhenReady('Ăn gì ngon ở Đà Nẵng?')
    expect(await within(log()).findByText('Bạn đã dùng hết lượt hỏi trong giờ này.')).toBeInTheDocument()
    expect(await screen.findByText('1/20 câu trong giờ này')).toBeInTheDocument()
    await waitFor(() => expect(input()).toBeEnabled())
  })

  it('F5 ở phiên của user khi khôi phục đăng nhập chậm: chờ có token rồi mới tải lịch sử và bộ đếm', async () => {
    const msgs: ChatMessageDto[] = [
      { id: 1, role: 'USER', content: 'Giá vé Bà Nà?', sources: [], places: [], suggestPlanner: false, createdAt: '2026-11-26T11:20:00Z' },
      { id: 2, role: 'ASSISTANT', content: 'Vé 900.000 đ.', sources: [], places: [], suggestPlanner: false, createdAt: '2026-11-26T11:20:30Z' },
    ]
    const { calls } = setup(`/chat?s=${S1}`, { loggedIn: true, realAuth: true, refreshDelayMs: 300, messages: { [S1]: msgs } })
    expect(await screen.findByText('Vé 900.000 đ.')).toBeInTheDocument()
    expect(screen.queryByText(/Không tìm thấy cuộc trò chuyện/)).toBeNull()
    expect(await screen.findByText('1/60 câu trong giờ này')).toBeInTheDocument()
    expect(screen.queryByText(/\/20 câu trong giờ này/)).toBeNull()
    // không gọi lịch sử / bộ đếm trước khi có phiên đăng nhập
    const firstRefresh = calls.findIndex((c) => c.endsWith('/auth/refresh'))
    const firstMessages = calls.findIndex((c) => c.includes('/messages'))
    expect(firstMessages).toBeGreaterThan(firstRefresh)
    expect(calls.filter((c) => c.includes('/messages'))).toHaveLength(1)
  })

  it('BE chưa có /chat/quota → ẩn bộ đếm, chat vẫn dùng được', async () => {
    setup('/chat', { quota: null })
    await screen.findByText('Chưa có cuộc trò chuyện nào')
    expect(screen.queryByText(/câu trong giờ này/)).toBeNull()
    fireEvent.change(input(), { target: { value: 'Hi' } })
    expect(screen.getByRole('button', { name: 'Gửi' })).toBeEnabled()
  })

  it('mở ?s= tải lịch sử (04b): tiêu đề = câu hỏi đầu, thẻ địa điểm, chỉ câu cuối có Tạo lại', async () => {
    const msgs: ChatMessageDto[] = [
      { id: 1, role: 'USER', content: 'Ăn gì ngon?', sources: [], places: [], suggestPlanner: false, createdAt: '2026-11-26T11:20:00Z' },
      { id: 2, role: 'ASSISTANT', content: '- **Mì Quảng** [P3]', sources: [{ key: 'P3', slug: 'mq', name: 'Mì Quảng Bà Mua' }], places: [place(3, 'mq', 'Mì Quảng Bà Mua')], suggestPlanner: false, warnings: [{ code: 'PRICE_MISMATCH', text: '35.000 đ' }], createdAt: '2026-11-26T11:20:30Z' },
      { id: 3, role: 'USER', content: 'Còn hải sản?', sources: [], places: [], suggestPlanner: false, createdAt: '2026-11-26T11:21:00Z' },
      { id: 4, role: 'ASSISTANT', content: 'Bé Mặn.', sources: [], places: [], suggestPlanner: true, createdAt: '2026-11-26T11:21:30Z' },
    ]
    setup(`/chat?s=${S1}`, { messages: { [S1]: msgs } })
    expect(await screen.findByRole('heading', { name: 'Ăn gì ngon?' })).toBeInTheDocument()
    expect(log().children).toHaveLength(4)
    expect(within(within(log()).getByRole('article')).getByRole('link', { name: 'Mì Quảng Bà Mua' })).toHaveAttribute('href', '/places/mq')
    // cảnh báo giá đã lưu cùng câu trả lời (D15 BE) vẫn hiện khi mở lại
    expect(within(log()).getByRole('note')).toHaveTextContent('Giá 35.000 đ có thể chưa chính xác, xem chi tiết tại Mì Quảng Bà Mua')
    expect(within(log()).getAllByRole('button', { name: /Tạo lại/ })).toHaveLength(1)
    expect(within(log()).getAllByRole('button', { name: /Sao chép/ })).toHaveLength(2)
    expect(within(log()).getByRole('link', { name: /Lập lịch trình chi tiết/ })).toBeInTheDocument()
  })

  it('?s= không còn (404) → báo không tìm thấy, bỏ khỏi lịch sử khách; ?s= sai dạng → màn trống', async () => {
    localStorage.setItem('st.chat.guestSessions', JSON.stringify([
      { id: S1, title: 'Cũ', updatedAt: '2026-11-25T10:00:00Z' },
      { id: S2, title: 'Khác', updatedAt: '2026-11-24T10:00:00Z' },
    ]))
    const { posts } = setup(`/chat?s=${S1}`, { messages: { [S1]: 404 } })
    expect(await screen.findByText('Không tìm thấy cuộc trò chuyện này (có thể đã bị xoá).')).toBeInTheDocument()
    // Không gửi được vào phiên không còn (câu trả lời sẽ không hiện, câu hỏi bị mất)
    expect(input()).toBeDisabled()
    expect(screen.queryByRole('button', { name: /Ăn gì ngon/ })).toBeNull()
    expect(posts).toEqual([])
    const history = screen.getByRole('complementary', { name: 'Lịch sử trò chuyện' })
    await waitFor(() => expect(within(history).queryByRole('button', { name: 'Cũ' })).toBeNull())
    expect(within(history).getByRole('button', { name: 'Khác' })).toBeInTheDocument()
  })

  it('tải lịch sử lỗi 5xx → khoá ô nhập; "Thử lại" thành công → mở lại', async () => {
    const msgs: ChatMessageDto[] = [
      { id: 1, role: 'USER', content: 'Giá vé Bà Nà?', sources: [], places: [], suggestPlanner: false, createdAt: '2026-11-26T11:20:00Z' },
    ]
    const env = { messages: { [S1]: 503 as ChatMessageDto[] | number } }
    setup(`/chat?s=${S1}`, env)
    expect(await screen.findByText('Chưa tải được cuộc trò chuyện.')).toBeInTheDocument()
    expect(input()).toBeDisabled()
    env.messages[S1] = msgs
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))
    expect(await screen.findByRole('list', { name: 'Lịch sử trò chuyện' })).toHaveTextContent('Giá vé Bà Nà?')
    await waitFor(() => expect(input()).toBeEnabled())
  })

  it('?s= sai dạng → màn trống, không gọi BE', async () => {
    const { calls } = setup('/chat?s=../../admin')
    expect(await screen.findByText(/Xin chào!/)).toBeInTheDocument()
    expect(calls.some((c) => c.includes('/messages'))).toBe(false)
  })

  it('?q= điền sẵn câu hỏi, không tự gửi, xoá q khỏi URL', async () => {
    const { router, posts } = setup(`/chat?q=${encodeURIComponent('Hỏi về Bà Nà Hills')}`)
    await waitFor(() => expect(input()).toHaveValue('Hỏi về Bà Nà Hills'))
    await waitFor(() => expect(router.state.location.search).toBe(''))
    expect(posts).toEqual([])
  })

  it('user: lịch sử từ BE; chọn phiên; đổi tên (PATCH); xoá phiên đang mở (DELETE) → về cuộc trò chuyện mới', async () => {
    const { router, calls, fetchMock } = setup(`/chat?s=${S1}`, {
      loggedIn: true,
      sessions: [
        { id: S1, title: 'Ăn gì ngon?', updatedAt: '2026-11-26T11:00:00Z' },
        { id: S2, title: null, updatedAt: '2026-11-25T11:00:00Z' },
      ],
      messages: { [S1]: [], [S2]: [] },
    })
    const history = await screen.findByRole('complementary', { name: 'Lịch sử trò chuyện' })
    expect(await within(history).findByRole('button', { name: 'Ăn gì ngon?' })).toHaveAttribute('aria-current', 'page')
    fireEvent.click(within(history).getByRole('button', { name: 'Cuộc trò chuyện' }))
    await waitFor(() => expect(router.state.location.search).toBe(`?s=${S2}`))
    await waitFor(() => expect(calls).toContain(`GET /chat/sessions/${S2}/messages`))

    fireEvent.click(within(history).getByRole('button', { name: 'Đổi tên: Ăn gì ngon?' }))
    const dialog = await screen.findByRole('dialog', { name: 'Đổi tên cuộc trò chuyện' })
    fireEvent.change(within(dialog).getByRole('textbox', { name: 'Tên mới' }), { target: { value: '  Ẩm thực  ' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu' }))
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull())
    const patchCall = fetchMock.mock.calls.find(([, i]) => (i as RequestInit | undefined)?.method === 'PATCH')
    expect(String(patchCall?.[0])).toBe(`/api/v1/chat/sessions/${S1}`)
    expect(JSON.parse(String((patchCall![1] as RequestInit).body))).toEqual({ title: 'Ẩm thực' })

    fireEvent.click(within(history).getByRole('button', { name: 'Xoá: Cuộc trò chuyện' }))
    const del = await screen.findByRole('dialog', { name: 'Xoá cuộc trò chuyện?' })
    fireEvent.click(within(del).getByRole('button', { name: 'Xoá' }))
    await waitFor(() => expect(calls).toContain(`DELETE /chat/sessions/${S2}`))
    await waitFor(() => expect(router.state.location.search).toBe(''))
    expect(await screen.findByText(/Xin chào!/)).toBeInTheDocument()
  })
})
