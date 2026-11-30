import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { AuthProvider } from '@/features/auth/AuthContext'
import { RequireAuth } from '@/features/auth/guards'
import { ItineraryPage } from '@/features/itinerary/pages/ItineraryPage'
import { SharedItineraryPage } from '@/features/itinerary/pages/SharedItineraryPage'
import type { Itinerary, ItineraryItem, PlaceCard, RecomputeBody, TripPlan } from '@/shared/api/types'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const USER = { id: 1, email: 'a@example.com', displayName: 'An', role: 'USER' as const }

const place = (id: number, name: string) =>
  ({ id, slug: `p${id}`, name, category: 'ATTRACTION', imageUrl: null, lat: 16, lng: 108,
    area: { id: 1, slug: 'hai-chau', name: 'Hải Châu', zone: 'TRUNG_TAM' } }) as unknown as PlaceCard

const visit = (id: number, name: string, slot: ItineraryItem['slot'], start: string): ItineraryItem => ({
  type: 'VISIT', slot, place: place(id, name), start, end: start, startLocked: false, durationMinutes: 60,
  travelMinutes: 0, estCostVnd: 10_000,
})

const base: Itinerary = {
  id: 5, title: 'Đà Nẵng 2N1Đ', mode: 'AI', version: 3, shareToken: null, narrative: null,
  createdAt: '2026-11-14T03:00:00Z', updatedAt: '2026-11-14T11:24:00Z',
  request: { mode: 'AI', startDate: '2026-12-01', days: 2, adults: 2, children: 0, transport: 'MOTORBIKE',
    lodging: { mode: 'NONE' } } as Itinerary['request'],
  hotel: null, budgetVnd: null, warnings: [], unscheduled: [],
  totals: { lodging: 0, meals: 0, tickets: 30_000, transport: 0, other: 0, grand: 30_000 },
  days: [
    { dayIndex: 1, date: '2026-12-01', zone: 'TRUNG_TAM', title: 'Trung tâm', items: [
      visit(1, 'Cầu Rồng', 'MORNING', '08:00'), visit(2, 'Chợ Hàn', 'MORNING', '10:00'),
    ] },
    { dayIndex: 2, date: '2026-12-02', zone: 'TRUNG_TAM', title: 'Trung tâm 2', items: [
      visit(3, 'Bảo tàng Chăm', 'AFTERNOON', '14:00'),
    ] },
  ],
}

/** Kết quả recompute giả: giữ thứ tự body, điền lại địa điểm theo id. */
function fakeRecompute(body: RecomputeBody): TripPlan {
  const all = base.days.flatMap((d) => d.items.map((x) => x.place!))
  return {
    ...base,
    totals: { ...base.totals, grand: 99_000 },
    days: body.days.map((d, i) => ({
      ...base.days[i],
      items: d.items.map((x) => ({ ...visit(x.placeId!, all.find((p) => p.id === x.placeId)?.name ?? 'Mới', x.slot, x.start ?? '09:00') })),
    })),
  }
}

type Req = { method: string; url: string; body: unknown }
type Handler = (req: Req) => Response | Promise<Response>

/** `routes`: khoá "METHOD /đường-dẫn" (khớp đuôi URL). */
function setup(path: string, routes: Record<string, Handler>, loggedIn: boolean | (() => boolean) = true) {
  const requests: Req[] = []
  vitest.stubGlobal('fetch', vitest.fn((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input)
    const method = (init?.method ?? 'GET').toUpperCase()
    const req = { method, url, body: init?.body ? JSON.parse(String(init.body)) : undefined }
    if (url.endsWith('/auth/refresh')) {
      const ok = typeof loggedIn === 'function' ? loggedIn() : loggedIn
      return Promise.resolve(ok ? json(200, { accessToken: 't', user: USER }) : json(401, { status: 401 }))
    }
    requests.push(req)
    const key = Object.keys(routes).find((k) => {
      const [m, p] = k.split(' ')
      return m === method && url.endsWith(p)
    })
    return Promise.resolve(key ? routes[key](req) : json(404, { status: 404 }))
  }))
  const router = createMemoryRouter([{
    element: <AuthProvider><Outlet /></AuthProvider>,
    children: [
      { element: <RequireAuth />, children: [
        { path: '/trips', element: <p>Trang chuyến đi</p> },
        { path: '/itineraries/:id', element: <ItineraryPage /> },
      ] },
      { path: '/share/:token', element: <SharedItineraryPage /> },
      { path: '/login', element: <p>Trang đăng nhập</p> },
    ],
  }], { initialEntries: [path] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return { router, requests, client }
}

const detail = (it: Itinerary = base) => ({ 'GET /api/v1/itineraries/5': () => json(200, it) })
const recompute = { 'POST /itineraries/recompute': (r: Req) => json(200, fakeRecompute(r.body as RecomputeBody)) }
const placeIdsOf = (body: unknown) => (body as RecomputeBody).days.map((d) => d.items.map((x) => `${x.slot[0]}:${x.placeId}`))

afterEach(() => {
  window.sessionStorage.clear()
  vitest.unstubAllGlobals()
  vitest.restoreAllMocks()
})

describe('sửa lộ trình đã lưu', () => {
  it('✕ → recompute không còn mục đó; "Lưu thay đổi" gửi PUT kèm version; lưu xong hết nhãn chưa lưu', async () => {
    const { requests } = setup('/itineraries/5', {
      ...detail(), ...recompute,
      'PUT /api/v1/itineraries/5': (r) => json(200, { ...base, ...fakeRecompute((r.body as { plan: RecomputeBody }).plan), version: 4 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    const rc = requests.find((r) => r.url.endsWith('/recompute'))!
    expect(placeIdsOf(rc.body)).toEqual([['M:2'], ['A:3']])
    expect(screen.queryByRole('heading', { name: 'Cầu Rồng' })).toBeNull()
    expect(screen.getAllByText('99.000đ').length).toBeGreaterThan(0)

    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    expect(await screen.findByText('Đã lưu thay đổi.')).toBeInTheDocument()
    const put = requests.find((r) => r.method === 'PUT')!
    expect(put.body).toMatchObject({ title: 'Đà Nẵng 2N1Đ', version: 3 })
    expect(placeIdsOf((put.body as { plan: unknown }).plan)).toEqual([['M:2'], ['A:3']])
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
    expect(screen.queryByRole('button', { name: 'Lưu thay đổi' })).toBeNull()
  })

  it('↑ ↓ và ⇄ chuyển sang ngày + buổi khác', async () => {
    const { requests } = setup('/itineraries/5', { ...detail(), ...recompute })
    expect(await screen.findByRole('button', { name: 'Đưa "Cầu Rồng" lên trước' })).toBeDisabled()
    fireEvent.click(screen.getByRole('button', { name: 'Đưa "Cầu Rồng" xuống sau' }))
    await waitFor(() => expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(1))
    expect(placeIdsOf(requests.at(-1)!.body)).toEqual([['M:2', 'M:1'], ['A:3']])

    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(await screen.findByRole('button', { name: 'Chuyển "Chợ Hàn" sang ngày hoặc buổi khác' }))
    fireEvent.change(screen.getByLabelText('Sang ngày'), { target: { value: '1' } })
    fireEvent.change(screen.getByLabelText('Buổi'), { target: { value: 'EVENING' } })
    fireEvent.click(screen.getByRole('button', { name: 'Chuyển' }))
    await waitFor(() => expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(2))
    expect(placeIdsOf(requests.at(-1)!.body)).toEqual([['M:1'], ['A:3', 'E:2']])
  })

  it('kéo thả: thả lên mục khác → đứng trước mục đó; thả vào tab ngày → sang ngày đó', async () => {
    const { requests } = setup('/itineraries/5', { ...detail(), ...recompute })
    const cards = (await screen.findAllByRole('heading', { level: 4 })).map((h) => h.closest('li')!)
    fireEvent.dragStart(cards[1], { dataTransfer: { setData: () => {}, effectAllowed: '' } })
    fireEvent.dragOver(cards[0], { dataTransfer: { dropEffect: '' } })
    fireEvent.drop(cards[0])
    await waitFor(() => expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(1))
    expect(placeIdsOf(requests.at(-1)!.body)).toEqual([['M:2', 'M:1'], ['A:3']])

    await screen.findByText('Có thay đổi chưa lưu')
    const first = screen.getByRole('heading', { level: 4, name: 'Chợ Hàn' }).closest('li')!
    fireEvent.dragStart(first, { dataTransfer: { setData: () => {}, effectAllowed: '' } })
    fireEvent.drop(screen.getByRole('tab', { name: 'Ngày 2' }))
    await waitFor(() => expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(2))
    expect(placeIdsOf(requests.at(-1)!.body)).toEqual([['M:1'], ['M:2', 'A:3']])
  })

  it('nháp giữ version lúc bắt đầu sửa: bản đã lưu được tải lại (quay về tab) vẫn gửi version cũ → 409', async () => {
    let gets = 0
    const { requests, client } = setup('/itineraries/5', {
      'GET /api/v1/itineraries/5': () => json(200, ++gets === 1 ? base : { ...base, version: 4 }),
      ...recompute,
      'PUT /api/v1/itineraries/5': (r) => ((r.body as { version: number }).version === 4
        ? json(200, { ...base, version: 5 })
        : json(409, { status: 409, code: 'VERSION_CONFLICT' })),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    // Như refetchOnWindowFocus: nơi khác đã lưu version 4
    await act(async () => { await client.refetchQueries({ queryKey: ['itineraries', 5] }) })
    expect(gets).toBe(2)
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('đã được sửa ở tab hoặc thiết bị khác')
    expect(requests.find((r) => r.method === 'PUT')!.body).toMatchObject({ version: 3 })
  })

  it('đổi tên khi đang có nháp: lưu nháp sau đó gửi version mới của lần đổi tên', async () => {
    const { requests } = setup('/itineraries/5', {
      ...detail(), ...recompute,
      'PATCH /api/v1/itineraries/5': (r) => json(200, { ...base, title: (r.body as { title: string }).title, version: 4 }),
      'PUT /api/v1/itineraries/5': () => json(200, { ...base, version: 5 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('button', { name: 'Đổi tên' }))
    const dialog = screen.getByRole('dialog', { name: 'Đổi tên lộ trình' })
    fireEvent.change(within(dialog).getByLabelText('Tên lộ trình'), { target: { value: 'Tên mới' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu tên' }))
    await screen.findByRole('heading', { level: 1, name: 'Tên mới' })
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    expect(await screen.findByText('Đã lưu thay đổi.')).toBeInTheDocument()
    expect(requests.find((r) => r.method === 'PUT')!.body).toMatchObject({ title: 'Tên mới', version: 4 })
  })

  it('đang đổi tên thì Esc / nền / Huỷ không đóng hộp thoại; xong thì lưu nháp gửi version mới', async () => {
    let finish!: () => void
    const { requests } = setup('/itineraries/5', {
      ...detail(), ...recompute,
      'PATCH /api/v1/itineraries/5': () => new Promise<Response>((r) => { finish = () => r(json(200, { ...base, title: 'Tên mới', version: 4 })) }),
      'PUT /api/v1/itineraries/5': () => json(200, { ...base, version: 5 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('button', { name: 'Đổi tên' }))
    const dialog = screen.getByRole('dialog', { name: 'Đổi tên lộ trình' })
    fireEvent.change(within(dialog).getByLabelText('Tên lộ trình'), { target: { value: 'Tên mới' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu tên' }))
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Huỷ' })).toBeDisabled())
    fireEvent.keyDown(dialog, { key: 'Escape' })
    fireEvent.mouseDown(dialog.parentElement!)
    fireEvent.click(within(dialog).getByRole('button', { name: 'Huỷ' }))
    expect(screen.getByRole('dialog', { name: 'Đổi tên lộ trình' })).toBeInTheDocument()
    finish()
    await screen.findByRole('heading', { level: 1, name: 'Tên mới' })
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    expect(await screen.findByText('Đã lưu thay đổi.')).toBeInTheDocument()
    expect(requests.find((r) => r.method === 'PUT')!.body).toMatchObject({ version: 4 })
  })

  it('đang tính lại thì "Đổi tên" bị khoá', async () => {
    let finish!: (r: Response) => void
    setup('/itineraries/5', {
      ...detail(),
      'POST /itineraries/recompute': () => new Promise<Response>((r) => { finish = r }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await waitFor(() => expect(screen.getByRole('button', { name: 'Đổi tên' })).toBeDisabled())
    finish(json(200, fakeRecompute({ request: base.request, days: [{ dayIndex: 1, zone: 'TRUNG_TAM', items: [{ type: 'VISIT', slot: 'MORNING', placeId: 2, startLocked: false }] }, { dayIndex: 2, zone: 'TRUNG_TAM', items: [{ type: 'VISIT', slot: 'AFTERNOON', placeId: 3, startLocked: false }] }] } as RecomputeBody)))
    await screen.findByText('Có thay đổi chưa lưu')
    expect(screen.getByRole('button', { name: 'Đổi tên' })).toBeEnabled()
  })

  it('"Tải lại" khi recompute đang chạy: kết quả về muộn bị bỏ, không đè lên bản vừa tải', async () => {
    let gets = 0
    let hold: ((r: Response) => void) | null = null
    setup('/itineraries/5', {
      'GET /api/v1/itineraries/5': () => json(200, ++gets === 1 ? base : { ...base, title: 'Bản ở tab khác', version: 4 }),
      'POST /itineraries/recompute': (r) => (hold === null && gets > 0 && (r.body as RecomputeBody).days[0].items.length === 0
        ? new Promise<Response>((res) => { hold = res })
        : json(200, fakeRecompute(r.body as RecomputeBody))),
      'PUT /api/v1/itineraries/5': () => json(409, { status: 409, code: 'VERSION_CONFLICT' }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await screen.findByRole('button', { name: 'Tải lại' })
    // ✕ mục còn lại của ngày 1 → recompute bị giữ lại
    fireEvent.click(screen.getByRole('button', { name: 'Xoá "Chợ Hàn" khỏi lộ trình' }))
    await waitFor(() => expect(hold).not.toBeNull())
    fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Bản ở tab khác' })).toBeInTheDocument()
    await act(async () => { hold!(json(200, fakeRecompute({ request: base.request, days: [
      { dayIndex: 1, zone: 'TRUNG_TAM', items: [] },
      { dayIndex: 2, zone: 'TRUNG_TAM', items: [{ type: 'VISIT', slot: 'AFTERNOON', placeId: 3, startLocked: false }] },
    ] } as RecomputeBody))) })
    await new Promise((r) => setTimeout(r, 50))
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
    expect(screen.getByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeInTheDocument()
  })

  it('"Tải lại" khi đang lưu: lưu trả 409 sau đó không hiện lại cảnh báo xung đột trên bản vừa tải', async () => {
    let gets = 0
    let puts = 0
    let hold: ((r: Response) => void) | null = null
    setup('/itineraries/5', {
      'GET /api/v1/itineraries/5': () => json(200, ++gets === 1 ? base : { ...base, title: 'Bản ở tab khác', version: 4 }),
      ...recompute,
      'PUT /api/v1/itineraries/5': () => (++puts === 1
        ? json(409, { status: 409, code: 'VERSION_CONFLICT' })
        : new Promise<Response>((res) => { hold = res })),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await screen.findByRole('button', { name: 'Tải lại' })
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await waitFor(() => expect(hold).not.toBeNull())
    fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Bản ở tab khác' })).toBeInTheDocument()
    await act(async () => { hold!(json(409, { status: 409, code: 'VERSION_CONFLICT' })) })
    await new Promise((r) => setTimeout(r, 50))
    expect(screen.queryByRole('alert')).toBeNull()
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
  })

  it('hết phiên khi đang có nháp: nháp giữ lại, đăng nhập lại mở đúng lộ trình thì khôi phục', async () => {
    let sessionOk = true
    const { router } = setup('/itineraries/5', {
      ...detail(), ...recompute,
      'PUT /api/v1/itineraries/5': () => { sessionOk = false; return json(401, { status: 401 }) },
    }, () => sessionOk)
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('button', { name: 'Lưu thay đổi' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))

    cleanup()
    setup('/itineraries/5', { ...detail(), ...recompute, 'PUT /api/v1/itineraries/5': () => json(200, { ...base, version: 4 }) })
    expect(await screen.findByText('Đã khôi phục các thay đổi chưa lưu của bạn.')).toBeInTheDocument()
    expect(screen.getByText('Có thay đổi chưa lưu')).toBeInTheDocument()
    expect(screen.queryByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeNull()
  })

  it('rời trang và đồng ý bỏ thay đổi → không khôi phục nháp lần sau', async () => {
    vitest.spyOn(window, 'confirm').mockReturnValue(true)
    const { router } = setup('/itineraries/5', { ...detail(), ...recompute })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    await act(async () => { await router.navigate('/trips') })
    await waitFor(() => expect(router.state.location.pathname).toBe('/trips'))
    cleanup()
    setup('/itineraries/5', { ...detail(), ...recompute })
    expect(await screen.findByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeInTheDocument()
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
  })

  it('form ⇄ đang mở thì ✕ một mục phía trên → form đóng, không chuyển nhầm mục', async () => {
    // Buổi sáng 3 mục: ✕ mục đầu thì thẻ có key 1 (đang mở form) thành "Bảo tàng Chăm"
    const three: Itinerary = { ...base, days: [
      { ...base.days[0], items: [...base.days[0].items, visit(3, 'Bảo tàng Chăm', 'MORNING', '12:00')] },
      { ...base.days[1], items: [] },
    ] }
    const { requests } = setup('/itineraries/5', { ...detail(three), ...recompute })
    fireEvent.click(await screen.findByRole('button', { name: 'Chuyển "Chợ Hàn" sang ngày hoặc buổi khác' }))
    fireEvent.change(screen.getByLabelText('Buổi'), { target: { value: 'EVENING' } })
    fireEvent.click(screen.getByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    expect(screen.queryByRole('button', { name: 'Chuyển' })).toBeNull()
    expect(screen.getByRole('button', { name: 'Chuyển "Chợ Hàn" sang ngày hoặc buổi khác' })).toHaveAttribute('aria-expanded', 'false')
    expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(1)
  })

  it('kéo rồi thả lên chính nó hoặc lên tab của chính ngày đó → không đổi gì', async () => {
    const { requests } = setup('/itineraries/5', { ...detail(), ...recompute })
    const cards = (await screen.findAllByRole('heading', { level: 4 })).map((h) => h.closest('li')!)
    fireEvent.dragStart(cards[0], { dataTransfer: { setData: () => {}, effectAllowed: '' } })
    fireEvent.dragOver(cards[0], { dataTransfer: { dropEffect: '' } })
    fireEvent.drop(cards[0])
    fireEvent.dragStart(cards[0], { dataTransfer: { setData: () => {}, effectAllowed: '' } })
    fireEvent.drop(screen.getByRole('tab', { name: 'Ngày 1' }))
    await new Promise((r) => setTimeout(r, 50))
    expect(requests.filter((r) => r.url.endsWith('/recompute'))).toHaveLength(0)
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
  })

  it('recompute lỗi → báo lỗi, giữ nguyên lộ trình', async () => {
    setup('/itineraries/5', { ...detail(), 'POST /itineraries/recompute': () => json(500, { status: 500 }) })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Chưa tính lại được lộ trình')
    expect(screen.getByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeInTheDocument()
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
  })

  it('409 VERSION_CONFLICT khi lưu → báo đã sửa ở nơi khác + "Tải lại" lấy bản mới, bỏ nháp', async () => {
    let gets = 0
    const { requests } = setup('/itineraries/5', {
      'GET /api/v1/itineraries/5': () => json(200, ++gets === 1 ? base : { ...base, title: 'Bản ở tab khác', version: 4 }),
      ...recompute,
      'PUT /api/v1/itineraries/5': () => json(409, { status: 409, code: 'VERSION_CONFLICT', detail: 'x' }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Lưu thay đổi' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('đã được sửa ở tab hoặc thiết bị khác')
    fireEvent.click(screen.getByRole('button', { name: 'Tải lại' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Bản ở tab khác' })).toBeInTheDocument()
    expect(screen.getByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeInTheDocument()
    expect(requests.filter((r) => r.method === 'GET' && r.url.endsWith('/itineraries/5'))).toHaveLength(2)
  })

  it('"Huỷ thay đổi" quay về bản đã lưu', async () => {
    setup('/itineraries/5', { ...detail(), ...recompute })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    fireEvent.click(await screen.findByRole('button', { name: 'Huỷ thay đổi' }))
    expect(screen.getByRole('heading', { level: 4, name: 'Cầu Rồng' })).toBeInTheDocument()
    expect(screen.queryByText('Có thay đổi chưa lưu')).toBeNull()
  })

  it('rời trang khi còn thay đổi chưa lưu → hỏi lại; Huỷ thì ở lại', async () => {
    const confirm = vitest.spyOn(window, 'confirm').mockReturnValue(false)
    const { router } = setup('/itineraries/5', { ...detail(), ...recompute })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá "Cầu Rồng" khỏi lộ trình' }))
    await screen.findByText('Có thay đổi chưa lưu')
    fireEvent.click(screen.getByRole('link', { name: 'Chuyến đi của tôi' }))
    await waitFor(() => expect(confirm).toHaveBeenCalled())
    expect(router.state.location.pathname).toBe('/itineraries/5')
    confirm.mockReturnValue(true)
    fireEvent.click(screen.getByRole('link', { name: 'Chuyến đi của tôi' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/trips'))
  })

  it('"Tạo lại ngày" (lộ trình AI): generate cùng yêu cầu rồi thay riêng ngày đó', async () => {
    const fresh = { ...base, days: [base.days[0], { ...base.days[1], items: [visit(1, 'Cầu Rồng', 'MORNING', '08:00'), visit(9, 'Mới', 'EVENING', '19:00')] }] }
    const { requests } = setup('/itineraries/5', {
      ...detail(), ...recompute,
      'POST /itineraries/generate': () => json(200, fresh),
    })
    fireEvent.click(await screen.findByRole('tab', { name: 'Ngày 2' }))
    fireEvent.click(screen.getByRole('button', { name: 'Tạo lại ngày' }))
    await waitFor(() => expect(requests.some((r) => r.url.endsWith('/recompute'))).toBe(true))
    expect(requests.find((r) => r.url.endsWith('/generate'))!.body).toEqual(base.request)
    // Cầu Rồng đang ở ngày 1 → bỏ khỏi ngày 2 để không trùng
    expect(placeIdsOf(requests.find((r) => r.url.endsWith('/recompute'))!.body)).toEqual([['M:1', 'M:2'], ['E:9']])
  })

  it('lộ trình tự lập không có "Tạo lại ngày"', async () => {
    setup('/itineraries/5', detail({ ...base, mode: 'MANUAL' }))
    await screen.findByRole('heading', { level: 1 })
    expect(screen.queryByRole('button', { name: 'Tạo lại ngày' })).toBeNull()
  })
})

describe('đổi tên / nhân bản / xoá / chia sẻ', () => {
  it('đổi tên: tên rỗng báo lỗi; hợp lệ → PATCH kèm version, tên mới hiện ngay', async () => {
    const { requests } = setup('/itineraries/5', {
      ...detail(),
      'PATCH /api/v1/itineraries/5': (r) => json(200, { ...base, title: (r.body as { title: string }).title, version: 4 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Đổi tên' }))
    const dialog = screen.getByRole('dialog', { name: 'Đổi tên lộ trình' })
    const input = within(dialog).getByLabelText('Tên lộ trình')
    expect(input).toHaveFocus()
    fireEvent.change(input, { target: { value: '   ' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu tên' }))
    expect(within(dialog).getByText('Nhập tên lộ trình')).toBeInTheDocument()
    fireEvent.change(input, { target: { value: '  Hè 2026  ' } })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu tên' }))
    expect(await screen.findByRole('heading', { level: 1, name: 'Hè 2026' })).toBeInTheDocument()
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(requests.find((r) => r.method === 'PATCH')!.body).toEqual({ title: 'Hè 2026', version: 3 })
  })

  it('Esc đóng hộp thoại, focus về nút đã mở', async () => {
    setup('/itineraries/5', detail())
    const open = await screen.findByRole('button', { name: 'Đổi tên' })
    open.focus()
    fireEvent.click(open)
    fireEvent.keyDown(screen.getByRole('dialog'), { key: 'Escape' })
    expect(screen.queryByRole('dialog')).toBeNull()
    expect(open).toHaveFocus()
  })

  it('nhân bản → mở bản sao', async () => {
    const { router } = setup('/itineraries/5', {
      ...detail(),
      'POST /api/v1/itineraries/5/duplicate': () => json(201, { ...base, id: 6, title: 'Đà Nẵng 2N1Đ (bản sao)', version: 0 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Nhân bản' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/itineraries/6'))
    expect(await screen.findByRole('heading', { level: 1, name: 'Đà Nẵng 2N1Đ (bản sao)' })).toBeInTheDocument()
  })

  it('nhân bản khi đã đủ 50 → hiện câu của BE', async () => {
    setup('/itineraries/5', {
      ...detail(),
      'POST /api/v1/itineraries/5/duplicate': () => json(409, { status: 409, code: 'LIST_FULL', detail: 'Bạn đã lưu tối đa 50 lộ trình. Xoá bớt để lưu thêm.' }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Nhân bản' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('tối đa 50 lộ trình')
  })

  it('xoá: hộp thoại xác nhận (focus ở Huỷ) → DELETE → về /trips', async () => {
    const { router, requests } = setup('/itineraries/5', {
      ...detail(),
      'DELETE /api/v1/itineraries/5': () => new Response(null, { status: 204 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá' }))
    const dialog = screen.getByRole('dialog', { name: 'Xoá lộ trình?' })
    expect(within(dialog).getByRole('button', { name: 'Huỷ' })).toHaveFocus()
    expect(requests.some((r) => r.method === 'DELETE')).toBe(false)
    fireEvent.click(within(dialog).getByRole('button', { name: 'Xoá lộ trình' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/trips'))
    expect(requests.filter((r) => r.method === 'DELETE')).toHaveLength(1)
  })

  it('xoá đang chạy: Esc / nền / Huỷ không đóng được; xoá xong vẫn về /trips', async () => {
    let finish!: () => void
    const { router } = setup('/itineraries/5', {
      ...detail(),
      'DELETE /api/v1/itineraries/5': () => new Promise<Response>((r) => { finish = () => r(new Response(null, { status: 204 })) }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Xoá' }))
    const dialog = screen.getByRole('dialog', { name: 'Xoá lộ trình?' })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Xoá lộ trình' }))
    expect(await within(dialog).findByRole('button', { name: 'Đang xoá…' })).toBeDisabled()
    fireEvent.keyDown(dialog, { key: 'Escape' })
    fireEvent.mouseDown(dialog.parentElement!)
    fireEvent.click(within(dialog).getByRole('button', { name: 'Huỷ' }))
    expect(screen.getByRole('dialog', { name: 'Xoá lộ trình?' })).toBeInTheDocument()
    finish()
    await waitFor(() => expect(router.state.location.pathname).toBe('/trips'))
  })

  it('chia sẻ: bật → hiện link /share/<token>; tắt → DELETE, hết link', async () => {
    const { requests } = setup('/itineraries/5', {
      ...detail(),
      'POST /api/v1/itineraries/5/share': () => json(200, { shareToken: 'abcDEF_123-x' }),
      'DELETE /api/v1/itineraries/5/share': () => new Response(null, { status: 204 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Chia sẻ' }))
    const dialog = screen.getByRole('dialog', { name: 'Chia sẻ lộ trình' })
    fireEvent.click(within(dialog).getByRole('button', { name: 'Bật chia sẻ' }))
    expect(await within(dialog).findByLabelText('Link chia sẻ')).toHaveValue(`${window.location.origin}/share/abcDEF_123-x`)
    // Nút vừa bấm biến mất: focus vào ô link, không rơi ra ngoài hộp thoại
    await waitFor(() => expect(within(dialog).getByLabelText('Link chia sẻ')).toHaveFocus())
    expect(screen.getByRole('button', { name: 'Đang chia sẻ' })).toBeInTheDocument()
    fireEvent.click(within(dialog).getByRole('button', { name: 'Tắt chia sẻ' }))
    expect(await within(dialog).findByRole('button', { name: 'Bật chia sẻ' })).toBeInTheDocument()
    await waitFor(() => expect(within(dialog).getByRole('button', { name: 'Bật chia sẻ' })).toHaveFocus())
    expect(within(dialog).queryByLabelText('Link chia sẻ')).toBeNull()
    expect(requests.filter((r) => r.url.endsWith('/share')).map((r) => r.method)).toEqual(['POST', 'DELETE'])
  })
})

describe('/share/:token', () => {
  const shared = { title: 'Chuyến chia sẻ', mode: 'AI', updatedAt: base.updatedAt, narrative: null,
    request: base.request, hotel: null, days: base.days, totals: base.totals, budgetVnd: null, warnings: [], unscheduled: [] }

  it('xem không cần đăng nhập, không có nút sửa; "Đăng nhập để tạo bản sao" → /login kèm from', async () => {
    const { router } = setup('/share/tok_1', { 'GET /public/itineraries/tok_1': () => json(200, shared) }, false)
    expect(await screen.findByRole('heading', { level: 1, name: 'Chuyến chia sẻ' })).toBeInTheDocument()
    expect(screen.queryByRole('button', { name: /Xoá "/ })).toBeNull()
    expect(screen.queryByRole('button', { name: 'Đổi tên' })).toBeNull()
    fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập để tạo bản sao' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/login'))
    expect(router.state.location.state).toEqual({ from: '/share/tok_1' })
  })

  it('đã đăng nhập: "Tạo bản sao cho tôi" → POST copy → mở bản sao', async () => {
    const { router } = setup('/share/tok_1', {
      'GET /public/itineraries/tok_1': () => json(200, shared),
      'POST /public/itineraries/tok_1/copy': () => json(201, { ...base, id: 8 }),
      'GET /api/v1/itineraries/8': () => json(200, { ...base, id: 8 }),
    })
    fireEvent.click(await screen.findByRole('button', { name: 'Tạo bản sao cho tôi' }))
    await waitFor(() => expect(router.state.location.pathname).toBe('/itineraries/8'))
  })

  it('đã hiện nội dung mà lần tải lại nền lỗi 5xx → vẫn giữ nội dung', async () => {
    let n = 0
    const { client } = setup('/share/tok_1', {
      'GET /public/itineraries/tok_1': () => (++n === 1 ? json(200, shared) : json(503, { status: 503 })),
    }, false)
    expect(await screen.findByRole('heading', { level: 1, name: 'Chuyến chia sẻ' })).toBeInTheDocument()
    await act(async () => { await client.refetchQueries({ queryKey: ['shared-itinerary', 'tok_1'] }) })
    await waitFor(() => expect(n).toBeGreaterThan(1))
    await new Promise((r) => setTimeout(r, 50))
    expect(screen.getByRole('heading', { level: 1, name: 'Chuyến chia sẻ' })).toBeInTheDocument()
  })

  it('link đã tắt / sai dạng → "Link chia sẻ không còn hiệu lực"', async () => {
    setup('/share/tok_1', {}, false)
    expect(await screen.findByRole('heading', { name: 'Link chia sẻ không còn hiệu lực' })).toBeInTheDocument()
  })

  it('token sai dạng thì không gọi API', async () => {
    const { requests } = setup('/share/a.b', {}, false)
    expect(await screen.findByRole('heading', { name: 'Link chia sẻ không còn hiệu lực' })).toBeInTheDocument()
    expect(requests.some((r) => r.url.includes('/public/'))).toBe(false)
  })
})
