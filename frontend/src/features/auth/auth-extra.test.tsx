import { fireEvent, render, screen } from '@testing-library/react'
import { createMemoryRouter, Outlet, RouterProvider, type InitialEntry } from 'react-router-dom'
import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { authApi } from '@/features/auth/api'
import { AuthProvider } from '@/features/auth/AuthContext'
import { RequireAuth } from '@/features/auth/guards'
import { LoginPage } from '@/features/auth/pages/LoginPage'
import { RegisterPage } from '@/features/auth/pages/RegisterPage'
import { tokenStore } from '@/shared/api/auth-token'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const sampleUser = { id: 1, email: 'a@b.vn', displayName: 'An', role: 'USER' }
const isRefresh = (url: string) => url.endsWith('/auth/refresh')

type Handler = (url: string, init?: RequestInit) => Response | Promise<Response>

function renderApp(entry: InitialEntry, fetchImpl: Handler) {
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
          { element: <RequireAuth />, children: [{ path: '/me', element: <p>trang cá nhân</p> }] },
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

async function submitLogin() {
  await screen.findByLabelText('Email')
  type('Email', 'a@b.vn')
  type('Mật khẩu', 'matkhau123')
  fireEvent.click(screen.getByRole('button', { name: 'Đăng nhập' }))
}

async function submitRegister() {
  await screen.findByLabelText('Họ và tên')
  type('Họ và tên', 'An')
  type('Email', 'a@b.vn')
  type('Mật khẩu', 'matkhau123')
  fireEvent.click(screen.getByRole('checkbox'))
  fireEvent.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
}

afterEach(() => {
  vitest.unstubAllGlobals()
  tokenStore.set(null)
})

describe('RequireAuth', () => {
  it('chuyển khách về /login kèm state.from gồm cả query string', async () => {
    const router = renderApp('/me?tab=1', () => json(401, {}))
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
    expect(router.state.location.state).toEqual({ from: '/me?tab=1' })
  })

  it('đang chờ khôi phục phiên thì không chuyển nhầm và không lộ nội dung; xong thì vào đúng trang', async () => {
    let release: () => void = () => {}
    const gate = new Promise<void>((r) => (release = r))
    const router = renderApp('/me', (url) => {
      if (isRefresh(url)) return gate.then(() => json(200, { accessToken: 't', user: sampleUser })) as unknown as Response
      return json(404, {})
    })
    // Refresh chưa trả lời: vẫn ở /me, chưa có nội dung.
    await Promise.resolve()
    expect(router.state.location.pathname).toBe('/me')
    expect(screen.queryByText('trang cá nhân')).toBeNull()
    release()
    expect(await screen.findByText('trang cá nhân')).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/me')
  })

  it('người dùng đã đăng nhập thấy nội dung', async () => {
    renderApp('/me', () => json(200, { accessToken: 't', user: sampleUser }))
    expect(await screen.findByText('trang cá nhân')).toBeInTheDocument()
  })
})

describe('khôi phục phiên khi mount', () => {
  it('refresh trả 5xx thì coi là khách, ready=true (không treo) và RequireAuth chuyển về /login', async () => {
    const router = renderApp('/me', () => json(503, {}))
    expect(await screen.findByRole('button', { name: 'Đăng nhập' })).toBeInTheDocument()
    expect(router.state.location.pathname).toBe('/login')
  })

  it('refresh lỗi mạng thì form đăng nhập vẫn hiện', async () => {
    renderApp('/login', () => {
      throw new TypeError('network')
    })
    expect(await screen.findByLabelText('Email')).toBeInTheDocument()
  })
})

describe('LoginPage lỗi từ BE', () => {
  it('429 RATE_LIMITED hiển thị thông báo tiếng Việt', async () => {
    renderApp('/login', (url) => (isRefresh(url) ? json(401, {}) : json(429, { status: 429, code: 'RATE_LIMITED' })))
    await submitLogin()
    expect(await screen.findByRole('alert')).toHaveTextContent('Bạn thao tác quá nhanh. Vui lòng thử lại sau ít phút.')
  })

  it('429 không có code thì dùng detail của BE', async () => {
    renderApp('/login', (url) =>
      isRefresh(url) ? json(401, {}) : json(429, { status: 429, detail: 'Thao tác quá nhiều lần' }),
    )
    await submitLogin()
    expect(await screen.findByRole('alert')).toHaveTextContent('Thao tác quá nhiều lần')
  })

  it('ACCOUNT_LOCKED hiển thị thông báo khóa tài khoản', async () => {
    renderApp('/login', (url) => (isRefresh(url) ? json(401, {}) : json(403, { status: 403, code: 'ACCOUNT_LOCKED' })))
    await submitLogin()
    expect(await screen.findByRole('alert')).toHaveTextContent('Tài khoản đang bị khóa tạm thời')
  })

  it('lỗi không có code/detail (500) hiển thị thông báo chung', async () => {
    renderApp('/login', (url) => (isRefresh(url) ? json(401, {}) : json(500, {})))
    await submitLogin()
    expect(await screen.findByRole('alert')).toHaveTextContent('Có lỗi xảy ra. Vui lòng thử lại.')
  })

  it('lỗi mạng khi đăng nhập hiển thị thông báo chung', async () => {
    renderApp('/login', (url) => {
      if (isRefresh(url)) return json(401, {})
      throw new TypeError('network')
    })
    await submitLogin()
    expect(await screen.findByRole('alert')).toHaveTextContent('Có lỗi xảy ra. Vui lòng thử lại.')
  })

  it('nút bị vô hiệu và đổi chữ khi đang gửi, bật lại sau khi lỗi', async () => {
    let release: () => void = () => {}
    const gate = new Promise<void>((r) => (release = r))
    renderApp('/login', (url) =>
      isRefresh(url) ? json(401, {}) : (gate.then(() => json(401, { status: 401, code: 'INVALID_CREDENTIALS' })) as unknown as Response),
    )
    await submitLogin()
    const btn = await screen.findByRole('button', { name: 'Đang xử lý…' })
    expect(btn).toBeDisabled()
    release()
    expect(await screen.findByRole('alert')).toBeInTheDocument()
    expect(screen.getByRole('button', { name: 'Đăng nhập' })).toBeEnabled()
  })
})

describe('RegisterPage lỗi từ BE', () => {
  it('409 EMAIL_TAKEN hiển thị "Email này đã được đăng ký."', async () => {
    renderApp('/register', (url) => (isRefresh(url) ? json(401, {}) : json(409, { status: 409, code: 'EMAIL_TAKEN' })))
    await submitRegister()
    expect(await screen.findByRole('alert')).toHaveTextContent('Email này đã được đăng ký.')
  })

  it('429 RATE_LIMITED hiển thị thông báo tiếng Việt', async () => {
    renderApp('/register', (url) => (isRefresh(url) ? json(401, {}) : json(429, { status: 429, code: 'RATE_LIMITED' })))
    await submitRegister()
    expect(await screen.findByRole('alert')).toHaveTextContent('Bạn thao tác quá nhanh')
  })

  it('lỗi theo field displayName hiện dưới ô và không có lỗi chung', async () => {
    renderApp('/register', (url) =>
      isRefresh(url)
        ? json(401, {})
        : json(400, { status: 400, code: 'VALIDATION_ERROR', errors: [{ field: 'displayName', message: 'Tên hiển thị 2–50 ký tự' }] }),
    )
    await submitRegister()
    const msg = await screen.findByText('Tên hiển thị 2–50 ký tự')
    expect(msg).toHaveAttribute('id', 'displayName-error')
    expect(screen.getAllByRole('alert')).toHaveLength(1) // chỉ lỗi theo field, không có lỗi chung
  })

  it('nút bị vô hiệu và đổi chữ khi đang gửi', async () => {
    let release: () => void = () => {}
    const gate = new Promise<void>((r) => (release = r))
    renderApp('/register', (url) =>
      isRefresh(url) ? json(401, {}) : (gate.then(() => json(409, { status: 409, code: 'EMAIL_TAKEN' })) as unknown as Response),
    )
    await submitRegister()
    expect(await screen.findByRole('button', { name: 'Đang xử lý…' })).toBeDisabled()
    release()
    await screen.findByRole('alert')
    expect(screen.getByRole('button', { name: 'Tạo tài khoản' })).toBeEnabled()
  })

  it('cắt khoảng trắng đầu/cuối của email và tên hiển thị trước khi gửi', async () => {
    let body: unknown
    renderApp('/register', (url, init) => {
      if (isRefresh(url)) return json(401, {})
      body = JSON.parse(String(init?.body))
      return json(201, { accessToken: 'r', user: sampleUser })
    })
    await screen.findByLabelText('Họ và tên')
    type('Họ và tên', '  An  ')
    type('Email', '  a@b.vn ')
    type('Mật khẩu', 'matkhau123')
    fireEvent.click(screen.getByRole('checkbox'))
    fireEvent.click(screen.getByRole('button', { name: 'Tạo tài khoản' }))
    await vitest.waitFor(() => expect(body).toBeDefined())
    expect(body).toEqual({ email: 'a@b.vn', password: 'matkhau123', displayName: 'An' })
  })
})

describe('authApi', () => {
  function stub(res: Response) {
    const f = vitest.fn((_url: string, _init?: RequestInit) => Promise.resolve(res))
    vitest.stubGlobal('fetch', f)
    return f
  }

  it('login: POST /api/v1/auth/login với body JSON, credentials include, không Bearer', async () => {
    tokenStore.set('cu')
    const f = stub(json(200, { accessToken: 't', user: sampleUser }))
    const r = await authApi.login({ email: 'a@b.vn', password: 'p' })
    const [url, init] = f.mock.calls[0]
    expect(url).toBe('/api/v1/auth/login')
    expect(init?.method).toBe('POST')
    expect(JSON.parse(String(init?.body))).toEqual({ email: 'a@b.vn', password: 'p' })
    expect(init?.credentials).toBe('include')
    const h = init?.headers as Record<string, string>
    expect(h['Content-Type']).toBe('application/json')
    expect(h.Authorization).toBeUndefined()
    expect(r.accessToken).toBe('t')
  })

  it('register: POST /api/v1/auth/register với email, password, displayName', async () => {
    const f = stub(json(201, { accessToken: 't', user: sampleUser }))
    await authApi.register({ email: 'a@b.vn', password: 'p', displayName: 'An' })
    const [url, init] = f.mock.calls[0]
    expect(url).toBe('/api/v1/auth/register')
    expect(init?.method).toBe('POST')
    expect(JSON.parse(String(init?.body))).toEqual({ email: 'a@b.vn', password: 'p', displayName: 'An' })
  })

  it('logout: POST /api/v1/auth/logout không body, nhận 204 trả undefined', async () => {
    const f = stub(new Response(null, { status: 204 }))
    await expect(authApi.logout()).resolves.toBeUndefined()
    const [url, init] = f.mock.calls[0]
    expect(url).toBe('/api/v1/auth/logout')
    expect(init?.method).toBe('POST')
    expect(init?.body).toBeUndefined()
  })
})
