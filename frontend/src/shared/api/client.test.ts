import { afterEach, describe, expect, it, vi as vitest } from 'vitest'
import { tokenStore } from '@/shared/api/auth-token'
import {
  api,
  bumpAuthGeneration,
  refreshSession,
  setLoggingOut,
  setRefreshedHandler,
  setSessionExpiredHandler,
} from '@/shared/api/client'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

const user = { id: 1, email: 'a@b.vn', displayName: 'An', role: 'USER' as const }

interface Call {
  url: string
  auth: string | null
  contentType: string | null
  credentials: RequestCredentials | undefined
}

function stubFetch(handler: (c: Call) => Response | Promise<Response>) {
  const calls: Call[] = []
  vitest.stubGlobal(
    'fetch',
    vitest.fn((url: string, init?: RequestInit) => {
      const headers = (init?.headers ?? {}) as Record<string, string>
      const call = {
        url,
        auth: headers.Authorization ?? null,
        contentType: headers['Content-Type'] ?? null,
        credentials: init?.credentials,
      }
      calls.push(call)
      return Promise.resolve(handler(call))
    }),
  )
  return calls
}

// Trả về hàm đọc header của lần fetch gần nhất dưới dạng Headers (không phụ thuộc cách viết hoa/thường).
function stubHeaders() {
  let last: HeadersInit | undefined
  vitest.stubGlobal(
    'fetch',
    vitest.fn((_url: string, init?: RequestInit) => {
      last = init?.headers
      return Promise.resolve(json(200, {}))
    }),
  )
  return () => new Headers(last)
}

describe('api client: header của caller', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it.each([
    ['object', { 'X-Foo': '1' }],
    ['Headers', new Headers({ 'X-Foo': '1' })],
    ['mảng cặp', [['X-Foo', '1']] as [string, string][]],
  ])('giữ header dạng %s và vẫn đính Bearer', async (_name, headers) => {
    tokenStore.set('tok')
    const sent = stubHeaders()
    await api('/x', { headers })
    expect(sent().get('x-foo')).toBe('1')
    expect(sent().get('authorization')).toBe('Bearer tok')
  })

  it('header Authorization của caller ghi đè Bearer mặc định (không phân biệt hoa thường)', async () => {
    tokenStore.set('tok')
    const sent = stubHeaders()
    await api('/x', { headers: { authorization: 'Bearer khac' } })
    expect(sent().get('authorization')).toBe('Bearer khac')
  })

  it('header Content-Type của caller ghi đè mặc định application/json', async () => {
    const sent = stubHeaders()
    await api('/x', { method: 'POST', body: 'abc', headers: { 'content-type': 'text/plain' } })
    expect(sent().get('content-type')).toBe('text/plain')
  })

  it('body FormData: không đặt Content-Type JSON để trình duyệt tự thêm boundary', async () => {
    const sent = stubHeaders()
    await api('/x', { method: 'POST', body: new FormData() })
    expect(sent().get('content-type')).toBeNull()
  })

  it('gọi lại sau refresh thay Authorization cũ của caller bằng Bearer mới', async () => {
    tokenStore.set('cu')
    const auths: (string | null)[] = []
    vitest.stubGlobal(
      'fetch',
      vitest.fn((url: string, init?: RequestInit) => {
        if (url.endsWith('/auth/refresh')) return Promise.resolve(json(200, { accessToken: 'moi', user }))
        const a = new Headers(init?.headers).get('authorization')
        auths.push(a)
        return Promise.resolve(a === 'Bearer moi' ? json(200, {}) : json(401, {}))
      }),
    )
    await api('/x', { headers: { Authorization: 'Bearer cu' } })
    expect(auths).toEqual(['Bearer cu', 'Bearer moi'])
  })

  it('không có header của caller thì vẫn đặt Content-Type JSON khi có body', async () => {
    const sent = stubHeaders()
    await api('/x', { method: 'POST', body: '{}' })
    expect(sent().get('content-type')).toBe('application/json')
  })
})

const isRefresh = (c: Call) => c.url.endsWith('/auth/refresh')
const refreshCalls = (calls: Call[]) => calls.filter(isRefresh)

describe('api client', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
    setSessionExpiredHandler(() => {})
    setRefreshedHandler(() => {})
    setLoggingOut(false)
  })

  it.each(['/auth/logout', '/auth/login', '/auth/register', '/auth/refresh'])(
    'không gửi Bearer tới %s dù đang có token (BE trả 401 nếu token hết hạn)',
    async (path) => {
      tokenStore.set('het-han')
      const calls = stubFetch(() => json(200, {}))
      await api(path, { method: 'POST', body: '{}' })
      expect(calls[0]?.auth).toBeNull()
    },
  )

  it('vẫn gửi Bearer tới endpoint thường', async () => {
    tokenStore.set('t')
    const calls = stubFetch(() => json(200, {}))
    await api('/me')
    expect(calls[0]?.auth).toBe('Bearer t')
  })

  it('đang đăng xuất thì refreshSession không gọi mạng và trả null', async () => {
    const calls = stubFetch(() => json(200, { accessToken: 'new', user }))
    setLoggingOut(true)
    await expect(refreshSession()).resolves.toBeNull()
    expect(calls).toHaveLength(0)
  })

  it('đang đăng xuất, request 401 không kích hoạt refresh', async () => {
    tokenStore.set('old')
    const calls = stubFetch(() => json(401, {}))
    setLoggingOut(true)
    await expect(api('/places')).rejects.toMatchObject({ problem: { status: 401 } })
    expect(refreshCalls(calls)).toHaveLength(0)
    expect(tokenStore.get()).toBe('old')
  })

  it('gửi Bearer token và cookie (credentials: include)', async () => {
    tokenStore.set('old')
    const calls = stubFetch(() => json(200, { ok: true }))
    await api('/places')
    expect(calls[0]).toMatchObject({ auth: 'Bearer old', credentials: 'include' })
  })

  it('chỉ đặt Content-Type khi có body', async () => {
    const calls = stubFetch(() => json(200, {}))
    await api('/places')
    await api('/places', { method: 'POST', body: '{}' })
    expect(calls[0]?.contentType).toBeNull()
    expect(calls[1]?.contentType).toBe('application/json')
  })

  it('timeoutMs: mỗi lần fetch có tín hiệu hết giờ riêng (lần gọi lại sau refresh không dùng chung tín hiệu cũ)', async () => {
    tokenStore.set('old')
    const signals: (AbortSignal | null | undefined)[] = []
    vitest.stubGlobal('fetch', vitest.fn((url: string, init?: RequestInit) => {
      signals.push(url.endsWith('/auth/refresh') ? null : init?.signal)
      if (url.endsWith('/auth/refresh')) return Promise.resolve(json(200, { accessToken: 'new', user }))
      const auth = (init?.headers as Record<string, string> | undefined)?.Authorization
      return Promise.resolve(auth === 'Bearer new' ? json(200, { ok: 1 }) : json(401, {}))
    }))
    await expect(api('/places/x', undefined, { timeoutMs: 8000 })).resolves.toEqual({ ok: 1 })
    const [first, , retry] = signals
    expect(first).toBeInstanceOf(AbortSignal)
    expect(retry).toBeInstanceOf(AbortSignal)
    expect(retry).not.toBe(first)
  })

  it('timeoutMs + signal của caller khi trình duyệt không có AbortSignal.any: huỷ từ caller vẫn có hiệu lực', async () => {
    const original = AbortSignal.any
    // Giả lập trình duyệt cũ
    Object.defineProperty(AbortSignal, 'any', { value: undefined, configurable: true, writable: true })
    try {
      let seen: AbortSignal | null | undefined
      vitest.stubGlobal('fetch', vitest.fn((_url: string, init?: RequestInit) => {
        seen = init?.signal
        return new Promise<Response>(() => {})
      }))
      const caller = new AbortController()
      void api('/places/x', { signal: caller.signal }, { timeoutMs: 8000 }).catch(() => {})
      await Promise.resolve()
      expect(seen?.aborted).toBe(false)
      caller.abort()
      expect(seen?.aborted).toBe(true)
    } finally {
      Object.defineProperty(AbortSignal, 'any', { value: original, configurable: true, writable: true })
    }
  })

  it('401 thì refresh rồi gọi lại bằng token mới và báo user mới', async () => {
    tokenStore.set('old')
    const refreshed = vitest.fn()
    setRefreshedHandler(refreshed)
    const calls = stubFetch((c) => {
      if (isRefresh(c)) return json(200, { accessToken: 'new', user })
      return c.auth === 'Bearer new' ? json(200, { ok: 1 }) : json(401, {})
    })
    await expect(api('/places')).resolves.toEqual({ ok: 1 })
    expect(calls.map((c) => c.auth)).toEqual(['Bearer old', null, 'Bearer new'])
    expect(tokenStore.get()).toBe('new')
    expect(refreshed).toHaveBeenCalledWith(user)
  })

  it('nhiều request 401 đồng thời chỉ gọi /auth/refresh một lần', async () => {
    tokenStore.set('old')
    const calls = stubFetch((c) => {
      if (isRefresh(c)) return json(200, { accessToken: 'new', user })
      return c.auth === 'Bearer new' ? json(200, { ok: 1 }) : json(401, {})
    })
    await Promise.all([api('/a'), api('/b'), api('/c')])
    expect(refreshCalls(calls)).toHaveLength(1)
  })

  it('request nhận 401 muộn khi token đã được request khác làm mới thì retry luôn, không refresh thêm', async () => {
    tokenStore.set('old')
    let first = true
    const calls = stubFetch((c) => {
      if (c.auth === 'Bearer new') return json(200, { ok: 1 })
      if (first) {
        first = false
        tokenStore.set('new') // giả lập request khác đã refresh xong trong lúc request này đang bay
      }
      return json(401, {})
    })
    await expect(api('/b')).resolves.toEqual({ ok: 1 })
    expect(refreshCalls(calls)).toHaveLength(0)
    expect(calls.map((c) => c.auth)).toEqual(['Bearer old', 'Bearer new'])
  })

  it('refresh bị từ chối (401) thì xóa token và báo hết phiên', async () => {
    tokenStore.set('old')
    const expired = vitest.fn()
    setSessionExpiredHandler(expired)
    stubFetch(() => json(401, {}))
    await expect(api('/places')).rejects.toMatchObject({ problem: { status: 401 } })
    expect(tokenStore.get()).toBeNull()
    expect(expired).toHaveBeenCalledOnce()
  })

  it('refresh gặp 5xx thì giữ token, trả lại lỗi 401 gốc và không báo hết phiên', async () => {
    tokenStore.set('old')
    const expired = vitest.fn()
    setSessionExpiredHandler(expired)
    stubFetch((c) => (isRefresh(c) ? json(503, {}) : json(401, {})))
    await expect(api('/places')).rejects.toMatchObject({ problem: { status: 401 } })
    expect(tokenStore.get()).toBe('old')
    expect(expired).not.toHaveBeenCalled()
  })

  it('refresh gặp lỗi mạng thì giữ token và không báo hết phiên', async () => {
    tokenStore.set('old')
    const expired = vitest.fn()
    setSessionExpiredHandler(expired)
    vitest.stubGlobal(
      'fetch',
      vitest.fn((url: string) =>
        url.endsWith('/auth/refresh') ? Promise.reject(new TypeError('network')) : Promise.resolve(json(401, {})),
      ),
    )
    await expect(api('/places')).rejects.toMatchObject({ problem: { status: 401 } })
    expect(tokenStore.get()).toBe('old')
    expect(expired).not.toHaveBeenCalled()
  })

  it('không refresh cho các endpoint /auth/*', async () => {
    tokenStore.set('old')
    const calls = stubFetch(() => json(401, { code: 'INVALID_CREDENTIALS' }))
    await expect(api('/auth/login', { method: 'POST' })).rejects.toBeDefined()
    expect(refreshCalls(calls)).toHaveLength(0)
  })

  it('không refresh khi chưa có token (khách)', async () => {
    const calls = stubFetch(() => json(401, {}))
    await expect(api('/me')).rejects.toBeDefined()
    expect(refreshCalls(calls)).toHaveLength(0)
  })

  it('refresh bắt đầu trước khi đăng xuất/đăng nhập thì kết quả bị bỏ, không ghi đè token', async () => {
    let release!: (r: Response) => void
    vitest.stubGlobal('fetch', vitest.fn(() => new Promise<Response>((resolve) => (release = resolve))))
    const pending = refreshSession()
    bumpAuthGeneration() // giả lập logout hoặc login xảy ra trong lúc refresh đang bay
    tokenStore.set('phien-moi')
    release(json(200, { accessToken: 'cu', user }))
    await expect(pending).resolves.toBeNull()
    expect(tokenStore.get()).toBe('phien-moi')
  })

  it('phiên mới được đặt trong lúc refresh đang bay thì request vẫn được thử lại bằng token mới (không 401 oan)', async () => {
    tokenStore.set('old')
    let release!: (r: Response) => void
    vitest.stubGlobal(
      'fetch',
      vitest.fn((url: string, init?: RequestInit) => {
        if (url.endsWith('/auth/refresh')) return new Promise<Response>((resolve) => (release = resolve))
        const auth = ((init?.headers ?? {}) as Record<string, string>).Authorization
        return Promise.resolve(auth === 'Bearer new' ? json(200, { ok: 1 }) : json(401, {}))
      }),
    )
    const pending = api('/places')
    await vitest.waitFor(() => expect(release).toBeDefined())
    bumpAuthGeneration() // giả lập đăng nhập phiên mới trong lúc refresh đang bay
    tokenStore.set('new')
    release(json(200, { accessToken: 'cu', user }))
    await expect(pending).resolves.toEqual({ ok: 1 })
    expect(tokenStore.get()).toBe('new')
  })

  it('lỗi đồng bộ khi bắt đầu refresh (thiếu AbortSignal.timeout) không làm kẹt các lần refresh sau', async () => {
    const calls = stubFetch(() => json(200, { accessToken: 't', user }))
    const abort = AbortSignal as unknown as { timeout?: unknown }
    const original = abort.timeout
    abort.timeout = undefined // giả lập trình duyệt cũ
    try {
      await expect(refreshSession()).resolves.toBeNull()
    } finally {
      abort.timeout = original
    }
    expect(calls).toHaveLength(0)
    await expect(refreshSession()).resolves.toMatchObject({ accessToken: 't' })
    expect(calls).toHaveLength(1)
  })

  it('refresh 401 đến muộn không xóa token của phiên vừa đăng nhập', async () => {
    let release!: (r: Response) => void
    vitest.stubGlobal('fetch', vitest.fn(() => new Promise<Response>((resolve) => (release = resolve))))
    const pending = refreshSession()
    bumpAuthGeneration()
    tokenStore.set('phien-moi')
    release(json(401, {}))
    await expect(pending).resolves.toBeNull()
    expect(tokenStore.get()).toBe('phien-moi')
  })
})
