import { afterEach, beforeEach, describe, expect, it, vi as vitest } from 'vitest'
import { parseWarnings, quotaRefetchMs, STREAM_INTERRUPTED, streamChat, type StreamHandlers } from '@/features/chat/api'
import { lastQuestion, pendingAnswer, userMessage } from '@/features/chat/chatState'
import {
  loadGuestSessions, MAX_GUEST_SESSIONS, parseGuestSessions, removeGuestSession, renameGuestSession, titleFrom,
  upsertGuestSession,
} from '@/features/chat/guestSessions'
import { createSseParser, type SseEvent } from '@/features/chat/sse'
import { parseBlocks, sanitizeQuestion, stripCitations } from '@/features/chat/text'
import { tokenStore } from '@/shared/api/auth-token'
import { ApiError, setSessionExpiredHandler } from '@/shared/api/client'

// jsdom (pool vmThreads) không có ReadableStream toàn cục: lấy constructor từ body của Response (có sẵn)
const ReadableStream = new Response('x').body!.constructor as typeof globalThis.ReadableStream

const parseAll = (chunks: string[], end = true) => {
  const out: SseEvent[] = []
  const p = createSseParser((e) => out.push(e))
  chunks.forEach((c) => p.push(c))
  if (end) p.end()
  return out
}

describe('createSseParser', () => {
  it('ghép sự kiện bị cắt giữa chừng ở bất kỳ vị trí nào', () => {
    const text = 'event: meta\ndata: {"sessionId":"x"}\n\nevent: token\ndata: {"t":"Xin "}\n\nevent: done\ndata: {}\n\n'
    const expected = parseAll([text])
    expect(expected.map((e) => e.event)).toEqual(['meta', 'token', 'done'])
    for (let i = 1; i < text.length; i++) {
      expect(parseAll([text.slice(0, i), text.slice(i)])).toEqual(expected)
    }
    expect(parseAll([...text])).toEqual(expected)
  })

  it('CRLF/CR, \\r\\n bị cắt giữa 2 chunk, nhiều dòng data, chú thích, thiếu dấu cách', () => {
    expect(parseAll(['event:token\r', '\ndata: a\r\ndata:b\r\r', ': ping\n\n'])).toEqual([
      { event: 'token', data: 'a\nb' },
    ])
    // dấu cách thứ 2 được giữ (chỉ bỏ đúng 1)
    expect(parseAll(['data:  x\n\n'])).toEqual([{ event: 'message', data: ' x' }])
  })

  it('không phát sự kiện thiếu data; end() phát nốt sự kiện cuối không có dòng trống', () => {
    expect(parseAll(['event: meta\n\n'])).toEqual([])
    expect(parseAll(['event: done\ndata: {}'], false)).toEqual([])
    expect(parseAll(['event: done\ndata: {}'])).toEqual([{ event: 'done', data: '{}' }])
  })
})

describe('stripCitations / parseBlocks', () => {
  it('bỏ trích dẫn khi sao chép, kể cả dạng gộp, và dọn khoảng trắng trước dấu câu', () => {
    expect(stripCitations('Mì Quảng Bà Mua [P3]. Mở 6:00 [P3, G1] ; giá 40.000 đ [P3][G2]')).toBe(
      'Mì Quảng Bà Mua. Mở 6:00; giá 40.000 đ',
    )
    // ngoặc vuông thường không phải trích dẫn thì giữ nguyên
    expect(stripCitations('[Mẹo] đi sớm [p3]')).toBe('[Mẹo] đi sớm [p3]')
  })

  it('tách đoạn, tiêu đề, danh sách gạch đầu dòng / đánh số, dòng thụt lề nối vào mục trước', () => {
    const md = '## Gợi ý\nNgày 1:\nđi biển\n\n- **Mì Quảng** [P1]\n  ăn sáng\n* Bánh xèo\n1. Bà Nà\n2) Hội An\n\nCuối'
    expect(parseBlocks(md)).toEqual([
      { kind: 'h', text: 'Gợi ý' },
      { kind: 'p', lines: ['Ngày 1:', 'đi biển'] },
      { kind: 'ul', items: ['**Mì Quảng** [P1] ăn sáng', 'Bánh xèo'] },
      { kind: 'ol', items: ['Bà Nà', 'Hội An'] },
      { kind: 'p', lines: ['Cuối'] },
    ])
    expect(parseBlocks('\r\n\r\n')).toEqual([])
  })
})

describe('parseWarnings / sanitizeQuestion (hợp đồng D14)', () => {
  it('warnings dạng {code,text} (D14) và dạng chuỗi; bỏ phần tử sai dạng', () => {
    expect(parseWarnings([{ code: 'PRICE_MISMATCH', text: ' 50.000 đ ' }, 'X', { code: 'Y', text: '  ' }, { text: 'thiếu code' }, 5, null]))
      .toEqual([{ code: 'PRICE_MISMATCH', text: '50.000 đ' }, { code: 'X' }, { code: 'Y' }])
    expect(parseWarnings(undefined)).toEqual([])
  })

  it('làm sạch câu hỏi như BE kiểm: CRLF, bidi/BOM, ký tự điều khiển, U+2028, NFC, khoảng trắng hai đầu', () => {
    const nfd = 'Đa\u0300 Na\u0306\u0303ng' // "Đà Nẵng" dạng tổ hợp (NFD)
    expect(sanitizeQuestion(`  \uFEFF\u202EGiá\u202C vé\r\nBà Nà\u2028?\u0007\t ${nfd}  `))
      .toBe(`Giá vé\nBà Nà ? \t Đà Nẵng`)
    expect(sanitizeQuestion(nfd)).toHaveLength(7)
    expect(sanitizeQuestion(' \u200F\r ')).toBe('')
    expect(sanitizeQuestion('Gi\u061Cá vé')).toBe('Giá vé')
  })
})

describe('guestSessions', () => {
  const ID = (n: number) => `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`
  beforeEach(() => localStorage.clear())

  it('tên lấy từ câu hỏi: gộp khoảng trắng, cắt 60 code point không cắt đôi emoji', () => {
    expect(titleFrom('  Ăn gì\n\tngon?  ')).toBe('Ăn gì ngon?')
    const long = '🍜'.repeat(70)
    const title = titleFrom(long)
    expect([...title]).toHaveLength(60)
    expect(title.endsWith('…')).toBe(true)
    expect(title.includes('�')).toBe(false)
  })

  it('bỏ mục sai dạng / trùng từ localStorage; sắp mới nhất lên đầu', () => {
    const list = parseGuestSessions([
      { id: ID(1), title: 'A', updatedAt: '2026-11-20T10:00:00Z' },
      { id: 'không-phải-uuid', title: 'x', updatedAt: '2026-11-20T10:00:00Z' },
      { id: ID(2), title: 5, updatedAt: '2026-11-21T10:00:00Z' },
      { id: ID(1), title: 'trùng', updatedAt: '2026-11-22T10:00:00Z' },
      { id: ID(3), title: 'B', updatedAt: 'hôm qua' },
      null,
    ])
    expect(list).toEqual([
      { id: ID(2), title: null, updatedAt: '2026-11-21T10:00:00Z' },
      { id: ID(1), title: 'A', updatedAt: '2026-11-20T10:00:00Z' },
    ])
    expect(parseGuestSessions('rác')).toEqual([])
    localStorage.setItem('st.chat.guestSessions', '{hỏng')
    expect(loadGuestSessions()).toEqual([])
  })

  it('upsert đưa lên đầu, giữ tên cũ; đổi tên, xoá; tối đa 30 phiên', () => {
    upsertGuestSession(ID(1), 'Câu đầu', new Date('2026-11-20T10:00:00Z'))
    upsertGuestSession(ID(2), 'Câu hai', new Date('2026-11-20T11:00:00Z'))
    const list = upsertGuestSession(ID(1), 'câu sau không đổi tên', new Date('2026-11-20T12:00:00Z'))
    expect(list.map((s) => [s.id, s.title])).toEqual([[ID(1), 'Câu đầu'], [ID(2), 'Câu hai']])
    expect(renameGuestSession(ID(2), 'Tên mới').find((s) => s.id === ID(2))?.title).toBe('Tên mới')
    expect(removeGuestSession(ID(1)).map((s) => s.id)).toEqual([ID(2)])
    for (let i = 10; i < 50; i++) upsertGuestSession(ID(i), `q${i}`, new Date(Date.UTC(2026, 10, 21, 0, i)))
    const all = loadGuestSessions()
    expect(all).toHaveLength(MAX_GUEST_SESSIONS)
    expect(all[0].id).toBe(ID(49))
  })
})

describe('chatState', () => {
  it('lastQuestion lấy câu hỏi gần nhất', () => {
    expect(lastQuestion([userMessage('a'), pendingAnswer(), userMessage('b'), pendingAnswer()])).toBe('b')
    expect(lastQuestion([pendingAnswer()])).toBeNull()
  })
})

// ---------------------------------------------------------------- streamChat

const enc = new TextEncoder()
function sseResponse(chunks: string[], status = 200) {
  const body = new ReadableStream<Uint8Array>({
    start(c) {
      chunks.forEach((s) => c.enqueue(enc.encode(s)))
      c.close()
    },
  })
  return new Response(body as unknown as BodyInit, { status, headers: { 'Content-Type': 'text/event-stream;charset=UTF-8' } })
}
const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/problem+json' } })

function recorder() {
  const log: string[] = []
  const h: StreamHandlers = {
    onMeta: (m) => log.push(`meta:${m.sessionId}:${m.sources.map((s) => s.key).join(',')}`),
    onToken: (t) => log.push(`token:${t}`),
    onDone: (d) => log.push(`done:${d.messageId}:${d.warnings.map((w) => w.code + (w.text ? `=${w.text}` : '')).join(',')}:${d.places.length}:${d.suggestPlanner}`),
    onError: (c) => log.push(`error:${c}`),
  }
  return { log, h }
}

describe('streamChat', () => {
  afterEach(() => {
    vitest.unstubAllGlobals()
    tokenStore.set(null)
  })

  it('gửi POST JSON, đọc sự kiện theo thứ tự; chữ tiếng Việt bị cắt giữa byte UTF-8 vẫn đúng', async () => {
    const all = enc.encode('event: meta\ndata: {"sessionId":"s1","sources":[{"key":"P1","name":"Mì Quảng"}]}\n\n'
      + 'event: token\ndata: {"t":"Đà Nẵng"}\n\nevent: done\ndata: {"messageId":7,"warnings":[{"code":"PRICE_MISMATCH","text":"50.000 đ"}],"places":[],"suggestPlanner":true}\n\n')
    // cắt giữa ký tự nhiều byte ("Đ" = 2 byte)
    const cut = all.indexOf(0xc4) + 1
    const body = new ReadableStream<Uint8Array>({
      start(c) {
        c.enqueue(all.slice(0, cut))
        c.enqueue(all.slice(cut))
        c.close()
      },
    })
    const fetchMock = vitest.fn(() => Promise.resolve(new Response(body as unknown as BodyInit, { headers: { 'Content-Type': 'text/event-stream' } })))
    vitest.stubGlobal('fetch', fetchMock)
    tokenStore.set('tok')
    const { log, h } = recorder()
    await streamChat({ message: 'Ăn gì?' }, h, new AbortController().signal)
    expect(log).toEqual(['meta:s1:P1', 'token:Đà Nẵng', 'done:7:PRICE_MISMATCH=50.000 đ:0:true'])
    const [url, init] = fetchMock.mock.calls[0] as unknown as [string, RequestInit]
    expect(url).toBe('/api/v1/chat/messages')
    expect(init.method).toBe('POST')
    expect(JSON.parse(init.body as string)).toEqual({ message: 'Ăn gì?' })
    expect((init.headers as Record<string, string>).Authorization).toBe('Bearer tok')
  })

  it('stream đóng mà chưa có done/error → STREAM_INTERRUPTED; event error → mã lỗi', async () => {
    vitest.stubGlobal('fetch', vitest.fn(() => Promise.resolve(sseResponse(['event: token\ndata: {"t":"a"}\n\n']))))
    const a = recorder()
    await streamChat({ message: 'x' }, a.h, new AbortController().signal)
    expect(a.log).toEqual(['token:a', `error:${STREAM_INTERRUPTED}`])

    vitest.stubGlobal('fetch', vitest.fn(() => Promise.resolve(sseResponse(['event: error\ndata: {"code":"AI_UNAVAILABLE"}\n\n']))))
    const b = recorder()
    await streamChat({ message: 'x' }, b.h, new AbortController().signal)
    expect(b.log).toEqual(['error:AI_UNAVAILABLE'])
  })

  it('lỗi HTTP trước stream (429) ném ApiError có code', async () => {
    vitest.stubGlobal('fetch', vitest.fn(() => Promise.resolve(json(429, { code: 'RATE_LIMITED', status: 429 }))))
    const { log, h } = recorder()
    await expect(streamChat({ message: 'x' }, h, new AbortController().signal)).rejects.toSatisfy(
      (e: unknown) => e instanceof ApiError && e.problem.code === 'RATE_LIMITED' && e.problem.status === 429,
    )
    expect(log).toEqual([])
  })

  it('401 khi có token: refresh rồi gửi lại bằng token mới', async () => {
    tokenStore.set('old')
    const fetchMock = vitest.fn((input: RequestInfo | URL, init?: RequestInit) => {
      const url = String(input)
      if (url.endsWith('/auth/refresh')) {
        return Promise.resolve(new Response(JSON.stringify({ accessToken: 'new', user: { id: 1, email: 'a@b.c', displayName: 'A', role: 'USER' } }), { status: 200 }))
      }
      const auth = (init!.headers as Record<string, string>).Authorization
      return Promise.resolve(auth === 'Bearer new' ? sseResponse(['event: done\ndata: {"messageId":1}\n\n']) : json(401, {}))
    })
    vitest.stubGlobal('fetch', fetchMock)
    const { log, h } = recorder()
    await streamChat({ message: 'x' }, h, new AbortController().signal)
    expect(log).toEqual(['done:1::0:false'])
    expect(fetchMock).toHaveBeenCalledTimes(3)
  })

  it('401 khi có token mà refresh thất bại: không gửi lại như khách, báo hết phiên, ném 401', async () => {
    tokenStore.set('old')
    const expired = vitest.fn()
    setSessionExpiredHandler(expired)
    const fetchMock = vitest.fn((input: RequestInfo | URL) =>
      Promise.resolve(String(input).endsWith('/auth/refresh') ? json(401, {}) : json(401, { status: 401, code: 'UNAUTHORIZED' })))
    vitest.stubGlobal('fetch', fetchMock)
    const { log, h } = recorder()
    await expect(streamChat({ message: 'x' }, h, new AbortController().signal)).rejects.toSatisfy(
      (e: unknown) => e instanceof ApiError && e.problem.status === 401 && e.problem.code === 'UNAUTHORIZED',
    )
    const posts = fetchMock.mock.calls.filter(([u]) => String(u).endsWith('/chat/messages'))
    expect(posts).toHaveLength(1)
    expect(expired).toHaveBeenCalledTimes(1)
    expect(log).toEqual([])
    setSessionExpiredHandler(() => {})
  })

  it('hết phiên: chỉ báo sau khi đã đọc xong body 401 (báo sớm thì trang kịp huỷ lượt gửi đang chờ body)', async () => {
    tokenStore.set('old')
    let bodyDone = false
    const seen: boolean[] = []
    setSessionExpiredHandler(() => seen.push(bodyDone))
    const slow401 = () => new Response(new ReadableStream<Uint8Array>({
      start(c) {
        setTimeout(() => {
          bodyDone = true
          c.enqueue(new TextEncoder().encode(JSON.stringify({ status: 401, code: 'UNAUTHORIZED' })))
          c.close()
        }, 30)
      },
    }) as unknown as BodyInit, { status: 401, headers: { 'Content-Type': 'application/json' } })
    vitest.stubGlobal('fetch', vitest.fn((input: RequestInfo | URL) =>
      Promise.resolve(String(input).endsWith('/auth/refresh') ? json(401, {}) : slow401())))
    const { h } = recorder()
    await expect(streamChat({ message: 'x' }, h, new AbortController().signal)).rejects.toBeInstanceOf(ApiError)
    expect(seen).toEqual([true])
    setSessionExpiredHandler(() => {})
  })

  it('quotaRefetchMs: 1 s sau resetAt, tối thiểu 5 s, không có resetAt → không hẹn', () => {
    const now = Date.parse('2026-11-26T11:00:00Z')
    expect(quotaRefetchMs({ used: 20, limit: 20, resetAt: '2026-11-26T11:30:00Z' }, now)).toBe(30 * 60_000 + 1000)
    expect(quotaRefetchMs({ used: 20, limit: 20, resetAt: '2026-11-26T10:00:00Z' }, now)).toBe(5000)
    expect(quotaRefetchMs({ used: 0, limit: 20, resetAt: null }, now)).toBe(false)
    expect(quotaRefetchMs(undefined, now)).toBe(false)
  })
})
