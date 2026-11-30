import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { addDays, DRAFT_KEY, emptyDraft, isoDate, saveDraft } from '@/features/planner/draft'
import { AuthProvider } from '@/features/auth/AuthContext'
import { AiPlannerPage } from '@/features/planner/pages/AiPlannerPage'
import { PENDING_SAVE_KEY, RESULT_KEY } from '@/features/planner/result'
import { PlannerChoosePage } from '@/features/planner/pages/PlannerChoosePage'
import type { TripPlan } from '@/shared/api/types'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const TODAY = isoDate(new Date())
const START = addDays(TODAY, 7)
const END = addDays(TODAY, 9)

const tags = [{ slug: 'bien', name: 'Biển' }, { slug: 'van-hoa', name: 'Văn hoá' }]
const place = (id: number, slug: string, name: string, category = 'ATTRACTION') => ({
  id, slug, name, category, area: { slug: 'hai-chau', name: 'Hải Châu' }, imageUrl: null, avgRating: 4.5, reviewCount: 1,
  priceFrom: null, tags: [], avgVisitMinutes: 60, indoor: false, favorite: null, wishlisted: null, lat: 16.06, lng: 108.22,
})

const item = (over: Partial<TripPlan['days'][number]['items'][number]>) => ({
  type: 'VISIT' as const, slot: 'MORNING' as const, place: null, start: '08:30', end: '10:00', startLocked: false,
  durationMinutes: 90, travelMinutes: 15, estCostVnd: 0, costPerPerson: false, ...over,
})
const plan: TripPlan = {
  request: { adults: 2, children: 1 } as TripPlan['request'],
  hotel: { ...place(9, 'novotel', 'Novotel', 'HOTEL'), category: 'HOTEL' } as TripPlan['hotel'],
  budgetVnd: 5_000_000, unscheduled: [],
  warnings: [{ code: 'OVER_BUDGET', params: { grandVnd: 5_200_000, budgetVnd: 5_000_000 } }],
  totals: { lodging: 2_000_000, meals: 1_500_000, tickets: 1_000_000, transport: 700_000, other: 0, grand: 5_200_000 },
  days: [
    { dayIndex: 1, date: START, zone: 'TRUNG_TAM', title: 'Trung tâm Đà Nẵng', items: [
      item({ place: { ...place(7, 'cau-rong', 'Cầu Rồng'), category: 'ATTRACTION' } as never, estCostVnd: 0 }),
      item({ type: 'MEAL', slot: 'AFTERNOON', start: '12:00', end: '13:00', estCostVnd: 300_000 }),
    ] },
    { dayIndex: 2, date: END, zone: 'BA_NA', title: 'Bà Nà Hills', items: [] },
  ],
}

type Handler = (url: string, init?: RequestInit) => Response | Promise<Response>

const USER = { id: 1, email: 'a@example.com', displayName: 'An', role: 'USER' as const }
const saved = (body: { title: string }) => ({ ...plan, id: 42, title: body.title, mode: 'AI', version: 0, shareToken: null,
  createdAt: '2026-11-24T08:00:00Z', updatedAt: '2026-11-24T08:00:00Z', narrative: null })

function setup(path: string, generate: Handler = () => json(200, plan),
  opts: { loggedIn?: boolean; save?: Handler; refresh?: Handler } = {}) {
  const calls: { url: string; init?: RequestInit }[] = []
  vitest.stubGlobal('fetch', vitest.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    calls.push({ url, init })
    if (url.endsWith('/tags')) return Promise.resolve(json(200, tags))
    if (url.endsWith('/itineraries/generate')) return Promise.resolve(generate(url, init))
    if (url.endsWith('/auth/refresh')) {
      if (opts.refresh) return Promise.resolve(opts.refresh(url, init))
      return Promise.resolve(opts.loggedIn ? json(200, { accessToken: 't', user: USER }) : json(401, { status: 401 }))
    }
    if (url.endsWith('/api/v1/itineraries') && init?.method === 'POST') {
      return Promise.resolve((opts.save ?? ((_u, i) => json(201, saved(JSON.parse(String(i?.body))))))(url, init))
    }
    if (url.includes('/places/cau-rong')) return Promise.resolve(json(200, place(7, 'cau-rong', 'Cầu Rồng')))
    if (url.includes('/places/novotel')) return Promise.resolve(json(200, place(9, 'novotel', 'Novotel', 'HOTEL')))
    return Promise.resolve(json(404, {}))
  }))
  const router = createMemoryRouter([{
    element: <AuthProvider><Outlet /></AuthProvider>,
    children: [
      { path: '/planner', element: <PlannerChoosePage /> },
      { path: '/planner/ai', element: <AiPlannerPage /> },
      { path: '/login', element: <p>Trang đăng nhập</p> },
      { path: '/itineraries/:id', element: <p>Trang lộ trình</p> },
    ],
  }], { initialEntries: [path] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return { calls, router }
}

const next = () => fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }))
const stored = () => JSON.parse(localStorage.getItem(DRAFT_KEY) ?? 'null')

async function fillToStep4() {
  fireEvent.change(screen.getByLabelText('Ngày đi'), { target: { value: START } })
  fireEvent.change(screen.getByLabelText('Ngày về'), { target: { value: END } })
  next()
  fireEvent.change(await screen.findByLabelText('Tổng ngân sách (VND)'), { target: { value: '5.000.000' } })
  next()
  fireEvent.click(await screen.findByRole('button', { name: 'Biển' }))
  next()
  await screen.findByRole('heading', { name: 'Di chuyển & ghi chú' })
}

afterEach(() => {
  localStorage.clear()
  sessionStorage.clear()
  vitest.unstubAllGlobals()
})

describe('/planner (chọn cách lập)', () => {
  it('hai thẻ dẫn tới tự lập và AI; tham số điền sẵn chuyển sang form AI; chưa có nháp thì không có thanh nháp', () => {
    setup('/planner?days=3&places=cau-rong')
    expect(screen.getByRole('link', { name: /Tự lập/ })).toHaveAttribute('href', '/planner/manual')
    expect(screen.getByRole('link', { name: /Nhờ AI lập/ })).toHaveAttribute('href', '/planner/ai?days=3&places=cau-rong')
    expect(screen.queryByRole('link', { name: 'Tiếp tục chỉnh sửa' })).toBeNull()
  })

  it('có nháp → thanh "Tiếp tục chỉnh sửa" với số ngày, số người', () => {
    saveDraft({ ...emptyDraft(), startDate: START, endDate: END, children: 1, step: 2 })
    setup('/planner')
    const bar = screen.getByRole('region', { name: 'Tiếp tục chỉnh sửa' })
    expect(within(bar).getByText('Có lịch trình đang làm dở: Đà Nẵng 3N2Đ')).toBeInTheDocument()
    expect(within(bar).getByText(/3 ngày · 2 người lớn · 1 trẻ em/)).toBeInTheDocument()
    expect(within(bar).getByRole('link', { name: 'Tiếp tục chỉnh sửa' })).toHaveAttribute('href', '/planner/ai')
  })
})

describe('/planner/ai (form 4 bước)', () => {
  it('chặn sang bước sau khi thiếu ngày, báo lỗi tại ô và focus ô đầu tiên', async () => {
    setup('/planner/ai')
    next()
    expect(await screen.findByText('Chọn ngày đi')).toBeInTheDocument()
    expect(screen.getByLabelText('Ngày đi')).toHaveAttribute('aria-invalid', 'true')
    await waitFor(() => expect(screen.getByLabelText('Ngày đi')).toHaveFocus())
    expect(screen.getByRole('heading', { name: 'Khi nào bạn đi, đi cùng ai?' })).toBeInTheDocument()
  })

  it('đi hết 4 bước, gửi đúng TripRequest, hiện màn "đang tạo" rồi kết quả', async () => {
    let release: (r: Response) => void = () => {}
    const { calls } = setup('/planner/ai', () => new Promise<Response>((r) => { release = r }))
    expect(screen.getByText('Chọn ngày đi và ngày về (tối đa 5 ngày).')).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Tăng trẻ em' }))
    fireEvent.change(screen.getByLabelText(/Xuất phát từ/), { target: { value: 'Hà Nội' } })
    await fillToStep4()
    fireEvent.click(screen.getByRole('radio', { name: 'Ô tô Grab' }))
    fireEvent.change(screen.getByLabelText(/Ghi chú thêm/), { target: { value: 'có trẻ nhỏ' } })
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))

    expect(await screen.findByRole('status')).toHaveTextContent('AI đang lên lịch trình…')
    const req = calls.find((c) => c.url.endsWith('/itineraries/generate'))!
    expect(req.init?.method).toBe('POST')
    expect(JSON.parse(String(req.init?.body))).toEqual({
      mode: 'AI', startDate: START, days: 3, adults: 2, children: 1, origin: 'Hà Nội', budgetVnd: 5_000_000,
      spendLevel: 'STANDARD', interests: ['bien'], pace: 'NORMAL', transport: 'CAR', lodging: { mode: 'AUTO' },
      mustInclude: [], exclude: [], notes: 'có trẻ nhỏ',
    })

    await act(async () => release(json(200, plan)))
    const heading = await screen.findByRole('heading', { name: 'Đà Nẵng 2N1Đ – Trung tâm Đà Nẵng & Bà Nà Hills' })
    await waitFor(() => expect(heading).toHaveFocus())
    expect(screen.getByText(/2 ngày · 2 người lớn · 1 trẻ em/)).toBeInTheDocument()
    // Vượt ngân sách: số tiền vượt + thanh đầy + câu cảnh báo (PRD US4.1)
    expect(screen.getByText('Ngân sách: 5.000.000đ')).toBeInTheDocument()
    expect(screen.getByText('Vượt 200.000đ')).toBeInTheDocument()
    expect(screen.getByRole('progressbar', { name: 'Mức dùng ngân sách' })).toHaveAttribute('aria-valuenow', '100')
    expect(screen.getByText('Tổng chi phí 5.200.000đ vượt ngân sách 5.000.000đ.')).toBeInTheDocument()
    // Cơ cấu chi phí theo Figma; "Khác" = 0 thì ẩn
    const breakdown = screen.getByRole('heading', { name: 'Cơ cấu chi phí' }).parentElement!
    for (const [label, vnd] of [['Tham quan', '1.000.000đ'], ['Ăn uống', '1.500.000đ'], ['Di chuyển', '700.000đ'], ['Lưu trú', '2.000.000đ']]) {
      expect(within(breakdown).getByText(label).closest('div')).toHaveTextContent(vnd)
    }
    expect(within(breakdown).queryByText('Khác')).toBeNull()
    // Chi phí theo ngày = tổng chi phí các mục trong ngày
    const byDay = screen.getByRole('heading', { name: 'Chi phí theo ngày' }).parentElement!
    expect(within(byDay).getByText(/^Ngày 1/).nextElementSibling).toHaveTextContent('300.000đ')
    expect(within(byDay).getByText(/^Ngày 2/).nextElementSibling).toHaveTextContent('0đ')
    // Ngày 1: timeline theo buổi
    const morning = screen.getByRole('region', { name: 'Buổi sáng' })
    expect(within(morning).getByText('Cầu Rồng')).toBeInTheDocument()
    expect(within(morning).getByText(/08:30–10:00 · 1 giờ 30 phút · 15 phút/)).toBeInTheDocument()
    expect(within(screen.getByRole('region', { name: 'Buổi chiều' })).getByText('Bữa ăn (tự chọn quán gần đó)')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: 'Buổi tối' })).toBeNull()
    // Tab ngày: mũi tên phải chuyển sang ngày 2
    const tab1 = screen.getByRole('tab', { name: 'Ngày 1' })
    expect(tab1).toHaveAttribute('aria-selected', 'true')
    fireEvent.keyDown(tab1, { key: 'ArrowRight' })
    const tab2 = screen.getByRole('tab', { name: 'Ngày 2' })
    expect(tab2).toHaveAttribute('aria-selected', 'true')
    expect(tab2).toHaveFocus()
    expect(screen.getByRole('tabpanel')).toHaveAttribute('aria-labelledby', tab2.id)
    expect(screen.getByRole('heading', { name: 'Bà Nà Hills' })).toBeInTheDocument()
    expect(screen.getByText('Chưa có hoạt động nào cho ngày này.')).toBeInTheDocument()

    // Sửa yêu cầu → về form, nháp còn nguyên ở bước 4, kết quả không còn giữ
    fireEvent.click(screen.getByRole('button', { name: 'Sửa yêu cầu' }))
    expect(screen.getByRole('heading', { name: 'Di chuyển & ghi chú' })).toBeInTheDocument()
    await waitFor(() => expect(sessionStorage.getItem(RESULT_KEY)).toBeNull())
  })

  it('đã đăng nhập: "Lưu chuyến đi" gửi lộ trình dạng recompute + tên mặc định rồi mở trang lộ trình', async () => {
    const { calls, router } = setup('/planner/ai', undefined, { loggedIn: true })
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Lưu chuyến đi' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/itineraries/42'))
    const req = calls.find((c) => c.url.endsWith('/api/v1/itineraries'))!
    const body = JSON.parse(String(req.init?.body))
    expect(body.title).toBe('Đà Nẵng 2N1Đ – Trung tâm Đà Nẵng & Bà Nà Hills')
    expect(body.plan.days[0]).toEqual({ dayIndex: 1, zone: 'TRUNG_TAM', items: [
      { type: 'VISIT', slot: 'MORNING', placeId: 7, start: '08:30', startLocked: false, durationMinutes: 90 },
      { type: 'MEAL', slot: 'AFTERNOON', start: '12:00', startLocked: false, durationMinutes: 90 },
    ] })
    expect(body.plan).not.toHaveProperty('totals')
    expect(new Headers(req.init?.headers).get('Authorization')).toBe('Bearer t')
    expect(sessionStorage.getItem(RESULT_KEY)).toBeNull()
  })

  it('chưa đăng nhập: giữ kết quả, đi đăng nhập; quay lại thì thấy lại kết quả và tự lưu một lần', async () => {
    const first = setup('/planner/ai')
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập để lưu chuyến đi' }))
    await waitFor(() => expect(first.router.state.location.pathname).toBe('/login'))
    expect(first.router.state.location.state).toEqual({ from: '/planner/ai' })
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).not.toBeNull()
    expect(first.calls.some((c) => c.url.endsWith('/api/v1/itineraries'))).toBe(false)
    first.router.dispose()
    document.body.innerHTML = ''

    // Đăng nhập xong quay về /planner/ai (trang mới, phiên đã có)
    const second = setup('/planner/ai', undefined, { loggedIn: true })
    await waitFor(() => expect(second.router.state.location.pathname).toBe('/itineraries/42'))
    expect(second.calls.filter((c) => c.url.endsWith('/api/v1/itineraries'))).toHaveLength(1)
    expect(second.calls.some((c) => c.url.endsWith('/itineraries/generate'))).toBe(false)
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).toBeNull()
  })

  it('bấm "Đăng nhập để lưu" rồi đổi ý (Sửa yêu cầu), đăng nhập, tạo lịch trình khác → KHÔNG tự lưu', async () => {
    const first = setup('/planner/ai')
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập để lưu chuyến đi' }))
    await waitFor(() => expect(first.router.state.location.pathname).toBe('/login'))
    // Quay lại (chưa đăng nhập), sửa yêu cầu → cờ bị xoá
    await act(async () => { await first.router.navigate('/planner/ai') })
    fireEvent.click(await screen.findByRole('button', { name: 'Sửa yêu cầu' }))
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).toBeNull()
    first.router.dispose()
    document.body.innerHTML = ''

    // Đăng nhập qua header, tạo lịch trình (kết quả khác) → ở lại màn kết quả, không POST
    const other = { ...plan, totals: { ...plan.totals, grand: 4_000_000 } }
    const second = setup('/planner/ai', () => json(200, other), { loggedIn: true })
    fireEvent.click(await screen.findByRole('button', { name: 'Tạo lịch trình' }))
    expect(await screen.findByRole('button', { name: 'Lưu chuyến đi' })).toBeInTheDocument()
    await new Promise((r) => setTimeout(r, 50))
    expect(second.calls.some((c) => c.url.endsWith('/api/v1/itineraries'))).toBe(false)
    expect(second.router.state.location.pathname).toBe('/planner/ai')
  })

  it('cờ của một kết quả khác (bị bỏ lại) không làm tự lưu kết quả đang hiện', async () => {
    sessionStorage.setItem(PENDING_SAVE_KEY, JSON.stringify({ ...plan, budgetVnd: 1 }))
    sessionStorage.setItem(RESULT_KEY, JSON.stringify(plan))
    const { calls, router } = setup('/planner/ai', undefined, { loggedIn: true })
    expect(await screen.findByRole('button', { name: 'Lưu chuyến đi' })).toBeInTheDocument()
    await new Promise((r) => setTimeout(r, 50))
    expect(calls.some((c) => c.url.endsWith('/api/v1/itineraries'))).toBe(false)
    expect(router.state.location.pathname).toBe('/planner/ai')
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).toBeNull()
  })

  it('F5 ở màn kết quả vẫn thấy kết quả; vào bằng link điền sẵn thì về form', async () => {
    sessionStorage.setItem(RESULT_KEY, JSON.stringify(plan))
    const a = setup('/planner/ai')
    expect(await screen.findByRole('button', { name: /Lưu chuyến đi/ })).toBeInTheDocument()
    expect(a.calls.some((c) => c.url.endsWith('/itineraries/generate'))).toBe(false)
    a.router.dispose()
    document.body.innerHTML = ''

    sessionStorage.setItem(RESULT_KEY, JSON.stringify(plan))
    setup('/planner/ai?days=2')
    expect(await screen.findByRole('heading', { name: 'Khi nào bạn đi, đi cùng ai?' })).toBeInTheDocument()

    // Dữ liệu hỏng → bỏ qua
    document.body.innerHTML = ''
    sessionStorage.setItem(RESULT_KEY, '{"days":"x"}')
    setup('/planner/ai')
    expect(await screen.findByRole('heading', { name: 'Khi nào bạn đi, đi cùng ai?' })).toBeInTheDocument()
  })

  it('lưu lỗi 409 LIST_FULL → hiện câu của BE; lỗi khác → câu chung, vẫn ở màn kết quả', async () => {
    let n = 0
    setup('/planner/ai', undefined, {
      loggedIn: true,
      save: () => (++n === 1
        ? json(409, { status: 409, code: 'LIST_FULL', detail: 'Bạn đã lưu tối đa 50 lộ trình. Xoá bớt để lưu thêm.' })
        : json(500, { status: 500 })),
    })
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Lưu chuyến đi' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Bạn đã lưu tối đa 50 lộ trình. Xoá bớt để lưu thêm.')
    fireEvent.click(screen.getByRole('button', { name: 'Lưu chuyến đi' }))
    await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('Chưa lưu được chuyến đi. Vui lòng thử lại.'))
    expect(screen.getByRole('button', { name: 'Sửa yêu cầu' })).toBeInTheDocument()
  })

  it('lưu bị 401 mà refresh lỗi 503 (phiên còn) → báo lỗi tại chỗ, không đi đăng nhập / không lặp lưu', async () => {
    let r = 0
    const { calls, router } = setup('/planner/ai', undefined, {
      loggedIn: true,
      refresh: () => (++r === 1 ? json(200, { accessToken: 't', user: USER }) : json(503, { status: 503 })),
      save: () => json(401, { status: 401 }),
    })
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Lưu chuyến đi' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Chưa lưu được chuyến đi. Vui lòng thử lại.')
    await new Promise((res) => setTimeout(res, 50))
    expect(router.state.location.pathname).toBe('/planner/ai')
    expect(calls.filter((c) => c.url.endsWith('/api/v1/itineraries'))).toHaveLength(1)
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).toBeNull()
  })

  it('lưu bị 401 và refresh 401 (phiên hết thật) → đi đăng nhập, giữ cờ tự lưu', async () => {
    let r = 0
    const { router } = setup('/planner/ai', undefined, {
      refresh: () => (++r === 1 ? json(200, { accessToken: 't', user: USER }) : json(401, { status: 401 })),
      save: () => json(401, { status: 401 }),
    })
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Lưu chuyến đi' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(sessionStorage.getItem(PENDING_SAVE_KEY)).not.toBeNull()
  })

  it('422 BUDGET_TOO_LOW → quay về bước ngân sách, báo mức tối thiểu và cho dùng ngay', async () => {
    setup('/planner/ai', () => json(422, { status: 422, code: 'BUDGET_TOO_LOW', minBudgetVnd: 7_500_000 }))
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))

    const alert = await screen.findByRole('alert')
    expect(alert).toHaveTextContent('Ngân sách tối thiểu khoảng 7.500.000đ cho chuyến đi này.')
    expect(screen.getByRole('heading', { name: 'Ngân sách của bạn' })).toBeInTheDocument()
    // Sửa ô ngân sách: gợi ý vẫn còn khi chưa đủ (mức tối thiểu không phụ thuộc ngân sách)
    const input = screen.getByLabelText('Tổng ngân sách (VND)')
    fireEvent.change(input, { target: { value: '50000001' } })
    fireEvent.change(input, { target: { value: '6000000' } })
    expect(screen.getByRole('alert')).toHaveTextContent('7.500.000đ')
    expect(input).toHaveAttribute('aria-invalid', 'true')
    fireEvent.click(within(screen.getByRole('alert')).getByRole('button', { name: 'Dùng 7.500.000đ' }))
    expect(input).toHaveValue('7500000')
    expect(screen.queryByRole('alert')).toBeNull()
    expect(input).toHaveFocus() // nút "Dùng" biến mất cùng khung gợi ý → focus về ô ngân sách
  })

  it('422 rồi đổi mức chi tiêu hoặc số ngày → bỏ mức tối thiểu cũ', async () => {
    setup('/planner/ai', () => json(422, { status: 422, code: 'BUDGET_TOO_LOW', minBudgetVnd: 7_500_000 }))
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('radio', { name: /Tiết kiệm/ }))
    expect(screen.queryByRole('alert')).toBeNull()

    fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }))
    next()
    fireEvent.click(await screen.findByRole('button', { name: 'Tạo lịch trình' }))
    await screen.findByRole('alert')
    fireEvent.click(screen.getByRole('button', { name: 'Quay lại' }))
    fireEvent.change(await screen.findByLabelText('Ngày về'), { target: { value: addDays(START, 1) } })
    next()
    await screen.findByRole('heading', { name: 'Ngân sách của bạn' })
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('400 có errors[] → về đúng bước của trường lỗi và hiện thông báo của BE', async () => {
    setup('/planner/ai', () => json(400, {
      status: 400, code: 'VALIDATION_ERROR', errors: [{ field: 'interests', message: 'Chọn từ 1 đến 5 sở thích' }],
    }))
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))

    expect(await screen.findByText('Chọn từ 1 đến 5 sở thích')).toBeInTheDocument()
    expect(screen.getByRole('heading', { name: 'Bạn thích gì?' })).toBeInTheDocument()
  })

  it.each([
    [() => json(429, { status: 429, code: 'RATE_LIMITED' }), 'Bạn tạo lịch trình quá nhiều lần. Vui lòng thử lại sau.'],
    [() => json(500, { status: 500, code: 'INTERNAL_ERROR' }), 'Chưa tạo được lịch trình. Vui lòng thử lại.'],
    [() => { throw new TypeError('Failed to fetch') }, 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.'],
  ])('lỗi khác → ở lại bước 4 và báo lỗi (%#)', async (handler, message) => {
    setup('/planner/ai', handler)
    await fillToStep4()
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lịch trình' }))
    expect(await screen.findByRole('alert')).toHaveTextContent(message)
    expect(screen.getByRole('heading', { name: 'Di chuyển & ghi chú' })).toBeInTheDocument()
  })

  it('tự lưu nháp và mở lại đúng bước, đúng dữ liệu', async () => {
    setup('/planner/ai')
    fireEvent.change(screen.getByLabelText('Ngày đi'), { target: { value: START } })
    expect(screen.getByLabelText('Ngày về')).toHaveValue(addDays(START, 2))
    next()
    await screen.findByLabelText('Tổng ngân sách (VND)')
    fireEvent.click(screen.getByRole('button', { name: '8.000.000đ' }))
    expect(stored()).toMatchObject({ step: 2, startDate: START, budgetVnd: 8_000_000 })

    // Mở lại trang (vd tải lại): đọc nháp
    document.body.innerHTML = ''
    setup('/planner/ai')
    expect(await screen.findByLabelText('Tổng ngân sách (VND)')).toHaveValue('8000000')
    expect(screen.getByRole('button', { name: '8.000.000đ' })).toHaveAttribute('aria-pressed', 'true')
  })

  it('?days&places điền sẵn ngày + địa điểm bắt buộc (bỏ khách sạn), rồi xoá tham số khỏi URL', async () => {
    const { router } = setup('/planner/ai?days=2&places=cau-rong,novotel')
    expect(screen.getByLabelText('Ngày đi')).toHaveValue(addDays(TODAY, 1))
    expect(screen.getByLabelText('Ngày về')).toHaveValue(addDays(TODAY, 2))
    await waitFor(() => expect(router.state.location.search).toBe(''))
    await waitFor(() => expect(stored()?.mustInclude).toEqual([{ id: 7, slug: 'cau-rong', name: 'Cầu Rồng' }]))
  })

  it('chọn tối đa 5 sở thích: các chip còn lại bị khoá', async () => {
    saveDraft({ ...emptyDraft(), step: 3, interests: ['a', 'b', 'c', 'd', 'e'] })
    setup('/planner/ai')
    expect(await screen.findByRole('button', { name: 'Biển' })).toBeDisabled()
  })
})
