import { fireEvent, render, screen, within } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider, type InitialEntry } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { Layout } from '@/app/Layout'
import { AuthProvider } from '@/features/auth/AuthContext'
import { initials } from '@/features/auth/initials'
import { tokenStore } from '@/shared/api/auth-token'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const userOf = (role: 'USER' | 'ADMIN') => ({ id: 1, email: 'an@b.vn', displayName: 'Nguyễn Văn An', role })

function renderLayout(refresh: Response, entry: InitialEntry = '/') {
  vitest.stubGlobal('fetch', vitest.fn(() => Promise.resolve(refresh)))
  const router = createMemoryRouter(
    [
      {
        element: <AuthProvider><Outlet /></AuthProvider>,
        children: [
          {
            element: <Layout />,
            children: [
              { path: '/', element: <p>trang chủ</p> },
              { path: '/trips', element: <p>chuyến đi</p> },
              { path: '/login', element: <p>đăng nhập</p> },
              { path: '/register', element: <p>đăng ký</p> },
            ],
          },
        ],
      },
    ],
    { initialEntries: [entry] },
  )
  render(<RouterProvider router={router} />)
  return router
}

describe('initials', () => {
  it.each([
    ['Nguyễn Văn An', 'NA'],
    ['An', 'A'],
    ['  trần   thị  bé ', 'TB'],
    ['đặng', 'Đ'],
    ['', '?'],
    ['   ', '?'],
  ])('%j → %s', (name, expected) => {
    expect(initials(name)).toBe(expected)
  })
})

describe('Layout: header và footer', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('footer có liên kết theo Figma, lời nhắc giá tham khảo và không có dữ liệu liên hệ giả', async () => {
    renderLayout(json(401, {}))
    const footer = await screen.findByRole('contentinfo')
    expect(within(footer).getByRole('link', { name: 'Lập lịch trình' })).toHaveAttribute('href', '/planner')
    expect(within(footer).getByRole('link', { name: 'Gói AI' })).toHaveAttribute('href', '/pricing')
    expect(within(footer).getByRole('link', { name: 'Phố cổ Hội An' })).toHaveAttribute('href', '/search?q=H%E1%BB%99i%20An')
    expect(footer).toHaveTextContent('tham khảo')
    // Không dựng hộp nhận ưu đãi chưa có backend.
    expect(within(footer).queryByRole('textbox')).toBeNull()
  })

  it('header có menu chính và mục "Thêm" mở ra Thời tiết, Gói AI; Esc đóng lại', async () => {
    renderLayout(json(401, {}))
    const header = await screen.findByRole('banner')
    for (const name of ['Trang chủ', 'Khám phá', 'AI Chat', 'Lập lịch trình', 'Chuyến đi của tôi']) {
      expect(within(header).getByRole('link', { name })).toBeInTheDocument()
    }
    const more = within(header).getByRole('button', { name: 'Thêm' })
    fireEvent.click(more)
    expect(more).toHaveAttribute('aria-expanded', 'true')
    expect(within(header).getByRole('link', { name: 'Thời tiết' })).toHaveAttribute('href', '/weather')
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(more).toHaveAttribute('aria-expanded', 'false')
    expect(within(header).queryByRole('link', { name: 'Thời tiết' })).toBeNull()
  })

  it('Esc đóng hộp "Thêm" và trả focus về nút mở; bấm ra ngoài hoặc Tab ra ngoài cũng đóng', async () => {
    renderLayout(json(401, {}))
    const header = await screen.findByRole('banner')
    const more = within(header).getByRole('button', { name: 'Thêm' })
    fireEvent.click(more)
    const weather = within(header).getByRole('link', { name: 'Thời tiết' })
    weather.focus()
    fireEvent.keyDown(document, { key: 'Escape' })
    expect(more).toHaveFocus()

    fireEvent.click(more)
    expect(more).toHaveAttribute('aria-controls')
    fireEvent.pointerDown(document.body)
    expect(more).toHaveAttribute('aria-expanded', 'false')

    fireEvent.click(more)
    const outside = within(header).getByRole('link', { name: 'Trang chủ' })
    fireEvent.blur(more, { relatedTarget: outside })
    expect(more).toHaveAttribute('aria-expanded', 'false')
  })

  it('link Đăng ký ở header giữ đích quay lại: trang thường → chính trang đó', async () => {
    const router = renderLayout(json(401, {}), '/trips')
    fireEvent.click(await screen.findByRole('link', { name: 'Đăng ký' }))
    expect(await screen.findByText('đăng ký')).toBeInTheDocument()
    expect(router.state.location.state).toEqual({ from: '/trips' })
  })

  it('link Đăng ký ở header khi đang ở /login thì chuyển tiếp state.from sẵn có, không trỏ về /login', async () => {
    const router = renderLayout(json(401, {}), { pathname: '/login', state: { from: '/trips' } })
    fireEvent.click(await screen.findByRole('link', { name: 'Đăng ký' }))
    expect(await screen.findByText('đăng ký')).toBeInTheDocument()
    expect(router.state.location.state).toEqual({ from: '/trips' })
  })

  it('đã đăng nhập thì header hiện avatar chữ cái đầu và tên; menu có Tài khoản, Đăng xuất, không có Quản trị cho USER', async () => {
    renderLayout(json(200, { accessToken: 't', user: userOf('USER') }))
    const header = await screen.findByRole('banner')
    expect(await within(header).findByText('NA')).toBeInTheDocument()
    expect(within(header).getByText('Nguyễn Văn An')).toBeInTheDocument()
    fireEvent.click(within(header).getByRole('button', { name: 'Menu tài khoản' }))
    expect(within(header).getByRole('link', { name: 'Tài khoản' })).toHaveAttribute('href', '/account')
    expect(within(header).getByRole('button', { name: 'Đăng xuất' })).toBeInTheDocument()
    expect(within(header).queryByRole('link', { name: 'Quản trị' })).toBeNull()
  })

  it('ADMIN thấy mục Quản trị trong menu avatar', async () => {
    renderLayout(json(200, { accessToken: 't', user: userOf('ADMIN') }))
    const header = await screen.findByRole('banner')
    fireEvent.click(await within(header).findByRole('button', { name: 'Menu tài khoản' }))
    expect(within(header).getByRole('link', { name: 'Quản trị' })).toHaveAttribute('href', '/admin')
  })
})
