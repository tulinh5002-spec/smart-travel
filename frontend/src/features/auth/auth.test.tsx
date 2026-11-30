import { act, fireEvent, render, screen } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider, type InitialEntry } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { Layout } from '@/app/Layout'
import { AuthProvider } from '@/features/auth/AuthContext'
import { RequireRole } from '@/features/auth/guards'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { safeFrom } from '@/features/auth/safeFrom'
import { tokenStore } from '@/shared/api/auth-token'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const sampleUser = { id: 1, email: 'a@b.vn', displayName: 'An', role: 'USER' }
const adminUser = { ...sampleUser, role: 'ADMIN' }

function renderApp(entry: InitialEntry, fetchImpl: (url: string, init?: RequestInit) => Response) {
  vitest.stubGlobal('fetch', vitest.fn((url: string, init?: RequestInit) => Promise.resolve(fetchImpl(url, init))))
  const router = createMemoryRouter(
    [
      {
        element: (
          <AuthProvider>
            <Outlet />
          </AuthProvider>
        ),
        children: [
          { path: '/login', element: <LoginPage /> },
          { path: '/register', element: <RegisterPage /> },
          {
            element: <Layout />,
            children: [
              { path: '/', element: <p>trang chủ</p> },
              { path: '/planner', element: <p>lập lộ trình</p> },
            ],
          },
          { element: <RequireRole role="ADMIN" />, children: [{ path: '/admin', element: <p>khu admin</p> }] },
        ],
      },
    ],
    { initialEntries: [entry] },
  )
  render(<RouterProvider router={router} />)
  return router
}

function type(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } })
}

async function submitLogin(email: string, password: string) {
  await screen.findByLabelText('Email')
  type('Email', email)
  type('Mật khẩu', password)
  fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }))
}

const isRefresh = (url: string) => url.endsWith('/auth/refresh')

// Đăng xuất nằm trong menu avatar: mở menu rồi bấm.
async function clickLogout() {
  fireEvent.click(await screen.findByRole('button', { name: 'Menu tài khoản' }))
  fireEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }))
}

describe('safeFrom', () => {
  it('chỉ nhận đường dẫn nội bộ', () => {
    expect(safeFrom('/admin?x=1')).toBe('/admin?x=1')
    expect(safeFrom('//evil.com')).toBe('/')
    expect(safeFrom('/\\evil.com')).toBe('/')
    expect(safeFrom('https://evil.com')).toBe('/')
    expect(safeFrom(undefined)).toBe('/')
    expect(safeFrom(42)).toBe('/')
  })
})

describe('auth FE', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('đăng nhập thành công thì chuyển về trang chủ', async () => {
    renderApp('/login', (url) => (isRefresh(url) ? json(401, {}) : json(200, { accessToken: 't', user: sampleUser })))
    await submitLogin('a@b.vn', 'matkhau123')
    expect(await screen.findByText('trang chủ')).toBeInTheDocument()
    expect(tokenStore.get()).toBe('t')
  })

  it('đăng nhập xong quay về trang from trong state', async () => {
    const router = renderApp({ pathname: '/login', state: { from: '/admin' } }, (url) =>
      isRefresh(url) ? json(401, {}) : json(200, { accessToken: 't', user: adminUser }),
    )
    await submitLogin('a@b.vn', 'matkhau123')
    expect(await screen.findByText('khu admin')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/admin')
  })

  it('bỏ qua from không an toàn (open redirect)', async () => {
    renderApp({ pathname: '/login', state: { from: '//evil.com' } }, (url) =>
      isRefresh(url) ? json(401, {}) : json(200, { accessToken: 't', user: sampleUser }),
    )
    await submitLogin('a@b.vn', 'matkhau123')
    expect(await screen.findByText('trang chủ')).toBeInTheDocument()
  })

  it('hiển thị lỗi INVALID_CREDENTIALS bằng tiếng Việt', async () => {
    renderApp('/login', (url) =>
      isRefresh(url) ? json(401, {}) : json(401, { status: 401, code: 'INVALID_CREDENTIALS' }),
    )
    await submitLogin('a@b.vn', 'sai')
    expect(await screen.findByRole('alert')).toHaveTextContent('Email hoặc mật khẩu không đúng.')
  })

  it('hiển thị lỗi theo field và đưa focus vào ô lỗi', async () => {
    renderApp('/login', (url) =>
      isRefresh(url)
        ? json(401, {})
        : json(400, { status: 400, code: 'VALIDATION_ERROR', errors: [{ field: 'email', message: 'Email không hợp lệ' }] }),
    )
    await submitLogin('x', 'y')
    expect(await screen.findByText('Email không hợp lệ')).toBeInTheDocument()
    await vitest.waitFor(() => expect(screen.getByLabelText('Email')).toHaveFocus())
  })

  it('field lạ trong errors[] được đưa vào lỗi chung thay vì bị nuốt', async () => {
    renderApp('/login', (url) =>
      isRefresh(url)
        ? json(401, {})
        : json(400, { status: 400, code: 'VALIDATION_ERROR', errors: [{ field: 'credentials', message: 'Thông tin không hợp lệ' }] }),
    )
    await submitLogin('a@b.vn', 'x')
    expect(await screen.findByRole('alert')).toHaveTextContent('Thông tin không hợp lệ')
  })

  it('nhiều lỗi cùng một field được ghép lại', async () => {
    renderApp('/register', (url) =>
      isRefresh(url)
        ? json(401, {})
        : json(400, {
            status: 400,
            errors: [
              { field: 'password', message: 'Mật khẩu tối thiểu 8 ký tự' },
              { field: 'password', message: 'Mật khẩu quá dài' },
            ],
          }),
    )
    await screen.findByLabelText('Họ và tên')
    type('Họ và tên', 'An')
    type('Email', 'a@b.vn')
    type('Mật khẩu', '1')
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    const alert = await screen.findByText(/Mật khẩu tối thiểu 8 ký tự/)
    expect(alert).toHaveTextContent('Mật khẩu quá dài')
  })

  it('đăng ký thành công thì vào trang chủ', async () => {
    renderApp('/register', (url) => (isRefresh(url) ? json(401, {}) : json(201, { accessToken: 'r', user: sampleUser })))
    await screen.findByLabelText('Họ và tên')
    type('Họ và tên', 'An')
    type('Email', 'a@b.vn')
    type('Mật khẩu', 'matkhau123')
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    expect(await screen.findByText('trang chủ')).toBeInTheDocument()
    expect(tokenStore.get()).toBe('r')
  })

  it('khôi phục phiên từ cookie khi tải trang rồi chuyển khỏi /login', async () => {
    renderApp('/login', () => json(200, { accessToken: 't', user: sampleUser }))
    expect(await screen.findByText('trang chủ')).toBeInTheDocument()
  })

  it('RequireRole chuyển khách về /login kèm state.from', async () => {
    const router = renderApp('/admin', () => json(401, {}))
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toEqual({ from: '/admin' })
  })

  it('RequireRole chặn USER vào khu ADMIN', async () => {
    renderApp('/admin', () => json(200, { accessToken: 't', user: sampleUser }))
    expect(await screen.findByRole('heading', { name: 'Bạn không có quyền truy cập trang này' })).toBeInTheDocument()
  })

  it('đăng xuất thành công xóa phiên', async () => {
    renderApp('/', (url) => (isRefresh(url) ? json(200, { accessToken: 't', user: sampleUser }) : new Response(null, { status: 204 })))
    await clickLogout()
    expect(await screen.findByRole('link', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(tokenStore.get()).toBeNull()
  })

  it('đăng xuất không đính Bearer (token có thể đã hết hạn) và không refresh trong lúc logout', async () => {
    let logoutAuth: string | null | undefined
    let refreshCount = 0
    renderApp('/', (url, init) => {
      if (isRefresh(url)) {
        refreshCount++
        return json(200, { accessToken: 't', user: sampleUser })
      }
      logoutAuth = ((init?.headers ?? {}) as Record<string, string>).Authorization ?? null
      return new Response(null, { status: 204 })
    })
    await clickLogout()
    await screen.findByRole('link', { name: 'Đăng nhập' })
    expect(logoutAuth).toBeNull()
    expect(refreshCount).toBe(1) // chỉ lần khôi phục phiên lúc mount
  })

  it('menu mobile không tự mở lại khi quay về đúng trang cũ bằng Back', async () => {
    const router = renderApp('/', () => json(401, {}))
    fireEvent.click(await screen.findByRole('button', { name: 'Mở menu' }))
    expect(screen.getByRole('button', { name: 'Mở menu' })).toHaveAttribute('aria-expanded', 'true')
    await act(async () => {
      await router.navigate('/planner')
    })
    expect(screen.getByRole('button', { name: 'Mở menu' })).toHaveAttribute('aria-expanded', 'false')
    await act(async () => {
      await router.navigate(-1)
    })
    expect(router.state.location.pathname).toBe('/')
    expect(screen.getByRole('button', { name: 'Mở menu' })).toHaveAttribute('aria-expanded', 'false')
  })

  it('lỗi đăng xuất không hiện lại khi quay về đúng trang cũ bằng Back', async () => {
    const router = renderApp('/', (url) => (isRefresh(url) ? json(200, { accessToken: 't', user: sampleUser }) : json(500, {})))
    await clickLogout()
    expect(await screen.findByRole('alert')).toHaveTextContent('Không đăng xuất được')
    await act(async () => {
      await router.navigate('/planner')
    })
    expect(screen.queryByRole('alert')).toBeNull()
    await act(async () => {
      await router.navigate(-1)
    })
    expect(router.state.location.pathname).toBe('/')
    expect(screen.queryByRole('alert')).toBeNull()
  })

  // Dựng app với /auth/logout bị giữ lại (gate) để bấm đúp trong lúc lời gọi đầu còn bay.
  async function renderWithPendingLogout(logoutStatus: number) {
    const counts = { logout: 0, refresh: 0 }
    let release: () => void = () => {}
    const gate = new Promise<void>((r) => (release = r))
    vitest.stubGlobal(
      'fetch',
      vitest.fn((url: string) => {
        if (isRefresh(url)) {
          counts.refresh++
          return Promise.resolve(json(200, { accessToken: 't', user: sampleUser }))
        }
        counts.logout++
        return gate.then(() => (logoutStatus === 204 ? new Response(null, { status: 204 }) : json(logoutStatus, {})))
      }),
    )
    const router = createMemoryRouter(
      [{ element: <AuthProvider><Layout /></AuthProvider>, children: [{ path: '/', element: <p>trang chủ</p> }] }],
      { initialEntries: ['/'] },
    )
    render(<RouterProvider router={router} />)
    await screen.findByRole('button', { name: 'Menu tài khoản' })
    return { counts, release }
  }

  it('bấm đúp Đăng xuất chỉ gửi một /auth/logout và không refresh thêm trong lúc chờ', async () => {
    const { counts, release } = await renderWithPendingLogout(204)
    const refreshBefore = counts.refresh // lần khôi phục phiên lúc mount
    // Bấm Đăng xuất hai lần liền (mở lại menu) trước khi BE trả lời
    await clickLogout()
    await clickLogout()
    release()
    await screen.findByRole('link', { name: 'Đăng nhập' })
    expect(counts.logout).toBe(1)
    expect(counts.refresh).toBe(refreshBefore)
  })

  it('bấm đúp Đăng xuất khi BE lỗi 500: báo lỗi một lần, phiên còn và bấm lại gửi được', async () => {
    const { counts, release } = await renderWithPendingLogout(500)
    // Bấm Đăng xuất hai lần liền (mở lại menu) trước khi BE trả lời
    await clickLogout()
    await clickLogout()
    release()
    expect(await screen.findByRole('alert')).toHaveTextContent('Không đăng xuất được')
    expect(screen.getAllByRole('alert')).toHaveLength(1)
    expect(counts.logout).toBe(1)
    expect(tokenStore.get()).toBe('t')
    await clickLogout()
    await vitest.waitFor(() => expect(counts.logout).toBe(2)) // logoutRef đã được dọn
  })

  it('đăng xuất lỗi thì giữ phiên và báo lỗi', async () => {
    renderApp('/', (url) => (isRefresh(url) ? json(200, { accessToken: 't', user: sampleUser }) : json(500, {})))
    await clickLogout()
    expect(await screen.findByRole('alert')).toHaveTextContent('Không đăng xuất được')
    expect(screen.getByRole('button', { name: 'Menu tài khoản' })).toBeInTheDocument()
    expect(tokenStore.get()).toBe('t')
  })
})
