import { fireEvent, render, screen } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider, type InitialEntry } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { NotFoundPage } from '@/app/NotFoundPage'
import { AuthProvider } from '@/features/auth/AuthContext'
import { RequireRole } from '@/features/auth/guards'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { passwordStrength } from '@/features/auth/pages/styles'
import { tokenStore } from '@/shared/api/auth-token'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
const isRefresh = (url: string) => url.endsWith('/auth/refresh')
const sampleUser = { id: 1, email: 'a@b.vn', displayName: 'An', role: 'USER' }

function renderApp(entry: InitialEntry, fetchImpl: (url: string) => Response) {
  const fetchMock = vitest.fn((url: string) => Promise.resolve(fetchImpl(url)))
  vitest.stubGlobal('fetch', fetchMock)
  const router = createMemoryRouter(
    [
      {
        element: <AuthProvider><Outlet /></AuthProvider>,
        children: [
          { path: '/login', element: <LoginPage /> },
          { path: '/register', element: <RegisterPage /> },
          { path: '/search', element: <p>trang tìm kiếm</p> },
          { element: <RequireRole role="ADMIN" />, children: [{ path: '/admin', element: <p>khu admin</p> }] },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
    { initialEntries: [entry] },
  )
  render(<RouterProvider router={router} />)
  return { router, fetchMock }
}

describe('passwordStrength', () => {
  it.each([
    ['', 0],
    ['abc', 1],
    ['abcdefgh', 1],
    ['Ab1!xyz', 1], // chưa đủ 8 ký tự thì luôn yếu
    ['matkhau123', 2],
    ['Matkhau123', 3],
    ['Matkhau123!', 4],
  ])('%j → %i', (pw, score) => {
    expect(passwordStrength(pw)).toBe(score)
  })
})

describe('Trang đăng ký/đăng nhập theo Figma', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('chưa tick điều khoản thì không gửi request và báo lỗi', async () => {
    const { fetchMock } = renderApp('/register', () => json(401, {}))
    await screen.findByLabelText('Họ và tên')
    fireEvent.change(screen.getByLabelText('Họ và tên'), { target: { value: 'An' } })
    fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'a@b.vn' } })
    fireEvent.change(screen.getByLabelText('Mật khẩu'), { target: { value: 'matkhau123' } })
    fireEvent.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    expect(await screen.findByRole('alert')).toHaveTextContent('Bạn cần đồng ý với Điều khoản')
    expect(fetchMock.mock.calls.filter(([url]) => !isRefresh(url))).toHaveLength(0)
    expect(screen.getByRole('checkbox')).toHaveFocus()
    fireEvent.click(screen.getByRole('checkbox'))
    expect(screen.queryByRole('alert')).toBeNull()
  })

  it('thanh độ mạnh mật khẩu đổi theo nội dung nhập, trong vùng aria-live có sẵn từ đầu', async () => {
    renderApp('/register', () => json(401, {}))
    const pw = await screen.findByLabelText('Mật khẩu')
    const live = document.querySelector('[aria-live="polite"]')
    expect(live).toBeEmptyDOMElement()
    fireEvent.change(pw, { target: { value: 'Matkhau123' } })
    expect(screen.getByText('Mật khẩu khá mạnh')).toBeInTheDocument()
    fireEvent.change(pw, { target: { value: 'Matkhau123!' } })
    expect(screen.getByText('Mật khẩu mạnh')).toBeInTheDocument()
    expect(live).toHaveTextContent('Mật khẩu mạnh')
  })

  it('nút con mắt hiện/ẩn mật khẩu', async () => {
    renderApp('/login', () => json(401, {}))
    const pw = await screen.findByLabelText('Mật khẩu')
    expect(pw).toHaveAttribute('type', 'password')
    fireEvent.click(screen.getByRole('button', { name: 'Hiện mật khẩu' }))
    expect(pw).toHaveAttribute('type', 'text')
    fireEvent.click(screen.getByRole('button', { name: 'Ẩn mật khẩu' }))
    expect(pw).toHaveAttribute('type', 'password')
  })

  it('nút Google bị khoá và ghi "Sắp ra mắt"', async () => {
    renderApp('/login', () => json(401, {}))
    expect(await screen.findByRole('button', { name: /Tiếp tục với Google/ })).toBeDisabled()
    expect(screen.getByText('Sắp ra mắt')).toBeInTheDocument()
  })
})

describe('Trang lỗi theo Figma', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('404: ô tìm kiếm chuyển tới /search kèm từ khoá', async () => {
    const { router } = renderApp('/khong-co', () => json(401, {}))
    fireEvent.change(await screen.findByRole('textbox'), { target: { value: 'Hội An' } })
    fireEvent.click(screen.getByRole('button', { name: 'Tìm' }))
    expect(await screen.findByText('trang tìm kiếm')).toBeInTheDocument()
    expect(router.state.location.search).toBe('?q=H%E1%BB%99i%20An')
  })

  it('403: "Đăng nhập tài khoản khác" đăng xuất rồi về /login kèm state.from', async () => {
    const { router, fetchMock } = renderApp('/admin', (url) =>
      isRefresh(url) ? json(200, { accessToken: 't', user: sampleUser }) : new Response(null, { status: 204 }),
    )
    fireEvent.click(await screen.findByRole('button', { name: 'Đăng nhập tài khoản khác' }))
    expect(await screen.findByLabelText('Email')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toEqual({ from: '/admin' })
    // Thay thế, không push thêm một mục /login vào lịch sử (Back không kẹt ở /login)
    expect(router.state.historyAction).toBe('REPLACE')
    expect(fetchMock.mock.calls.some(([url]) => url.endsWith('/auth/logout'))).toBe(true)
    expect(tokenStore.get()).toBeNull()
  })
})
