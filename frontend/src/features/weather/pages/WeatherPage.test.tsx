import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { createMemoryRouter, RouterProvider } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { WeatherPage } from '@/features/weather/pages/WeatherPage'
import type { Forecast, PlaceCard, WeatherSuggestions } from '@/shared/api/types'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const forecast: Forecast = {
  current: { temp: 24.6, feelsLike: 27.1, code: 80, rainProb: 75, humidity: 84, windKmh: 14.2, updatedAt: '2026-11-14T19:20:00+07:00' },
  days: Array.from({ length: 7 }, (_, i) => ({
    date: `2026-11-${String(14 + i).padStart(2, '0')}`, code: i === 2 ? 95 : 80, tMin: 22, tMax: 26, rainProb: 80,
  })),
}

const place = (slug: string, name: string): PlaceCard => ({
  id: slug.length, slug, name, category: 'ATTRACTION', area: { slug: 'ngu-hanh-son', name: 'Ngũ Hành Sơn' }, imageUrl: null,
  avgRating: 4.5, reviewCount: 3, priceFrom: 40000, tags: [], avgVisitMinutes: 90, indoor: true, favorite: null, wishlisted: null, lat: 16, lng: 108.26,
})

const suggestions: WeatherSuggestions = {
  rainy: true, places: [place('bao-tang', 'Bảo tàng Chăm'), place('cho-han', 'Chợ Hàn')],
}

function renderPage(forecastRes: () => Response, suggestRes: () => Response = () => json(200, suggestions)) {
  const fetchMock = vitest.fn((input: RequestInfo | URL) => {
    const url = String(input)
    if (url.endsWith('/weather/forecast')) return Promise.resolve(forecastRes())
    if (url.endsWith('/weather/suggestions')) return Promise.resolve(suggestRes())
    return Promise.resolve(json(404, {}))
  })
  vitest.stubGlobal('fetch', fetchMock)
  const router = createMemoryRouter([{ path: '/weather', element: <WeatherPage /> }], { initialEntries: ['/weather'] })
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  render(<QueryClientProvider client={client}><RouterProvider router={router} /></QueryClientProvider>)
  return fetchMock
}

describe('WeatherPage', () => {
  afterEach(() => vitest.unstubAllGlobals())

  it('hiện thời tiết hiện tại, dự báo 7 ngày, gợi ý; không có khí hậu theo tháng', async () => {
    renderPage(() => json(200, forecast))
    expect(await screen.findByText('25°')).toBeInTheDocument()
    expect(screen.getByText('Mưa rào · cảm giác như 27°')).toBeInTheDocument()
    expect(screen.getByText(/Cập nhật 19:20/)).toBeInTheDocument()

    const strip = screen.getByRole('region', { name: 'Dự báo 7 ngày' })
    const items = within(strip).getAllByRole('listitem')
    expect(items).toHaveLength(7)
    expect(items[0]).toHaveTextContent('Hôm nay')
    expect(items[0]).toHaveAttribute('aria-current', 'date')
    expect(items[2]).toHaveTextContent('Mưa giông')

    const suggest = screen.getByRole('region', { name: 'Gợi ý cho hôm nay' })
    expect(within(suggest).getByText(/ưu tiên điểm trong nhà/)).toBeInTheDocument()
    expect(within(suggest).getByRole('link', { name: 'Bảo tàng Chăm' })).toHaveAttribute('href', '/places/bao-tang')
    expect(within(suggest).getByRole('link', { name: /Hỏi AI nên đi đâu khi mưa/ })).toHaveAttribute('href', '/chat')
    expect(screen.queryByRole('table')).toBeNull()
    expect(screen.queryByText(/Khí hậu|Mùa đẹp nhất|Lập lịch trình/)).toBeNull()
  })

  it('đổi sang °F đổi mọi nhiệt độ', async () => {
    renderPage(() => json(200, forecast))
    await screen.findByText('25°')
    fireEvent.click(screen.getByRole('button', { name: '°F' }))
    expect(screen.getByRole('button', { name: '°F' })).toHaveAttribute('aria-pressed', 'true')
    expect(screen.getByText('76°')).toBeInTheDocument()
    expect(screen.getByText('cảm giác như 81°', { exact: false })).toBeInTheDocument()
  })

  it('Open-Meteo lỗi (503): hiện thông báo + "Thử lại" (gọi lại dự báo và gợi ý), ẩn hiện tại, dự báo, gợi ý', async () => {
    let forecastOk = false
    const unavailable = () => json(503, { status: 503, code: 'WEATHER_UNAVAILABLE' })
    const fetchMock = renderPage(() => (forecastOk ? json(200, forecast) : unavailable()), () => (forecastOk ? json(200, suggestions) : unavailable()))
    expect(await screen.findByText('Chưa lấy được dự báo thời tiết')).toBeInTheDocument()
    expect(screen.queryByRole('region', { name: /Dự báo|Gợi ý/ })).toBeNull()
    await waitFor(() => expect(fetchMock.mock.calls.filter(([u]) => String(u).endsWith('/weather/suggestions'))).toHaveLength(1))

    forecastOk = true
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }))
    expect(await screen.findByText('25°')).toBeInTheDocument()
    expect(await within(screen.getByRole('region', { name: 'Gợi ý cho hôm nay' })).findByRole('link', { name: 'Bảo tàng Chăm' })).toBeInTheDocument()
  })
})
