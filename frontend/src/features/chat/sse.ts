/** Một sự kiện Server-Sent Events đã ghép xong (`event:` + các dòng `data:`). */
export interface SseEvent {
  event: string
  data: string
}

/**
 * Bộ phân tích SSE tăng dần theo chuẩn WHATWG (đủ cho POST + fetch, vì EventSource chỉ hỗ trợ GET):
 * - dòng kết thúc bằng `\n`, `\r\n` hoặc `\r` (chunk có thể cắt giữa `\r` và `\n`);
 * - nhiều dòng `data:` nối bằng `\n`; bỏ đúng 1 dấu cách sau dấu `:`;
 * - dòng bắt đầu bằng `:` là chú thích (heartbeat); dòng trống phát sự kiện; sự kiện không có `data` bị bỏ.
 * `end()` phát nốt sự kiện cuối nếu stream đóng mà thiếu dòng trống.
 */
export function createSseParser(onEvent: (e: SseEvent) => void) {
  let buf = ''
  let event = ''
  let data: string[] = []
  let pendingCr = false

  const dispatch = () => {
    if (data.length > 0) onEvent({ event: event || 'message', data: data.join('\n') })
    event = ''
    data = []
  }

  const line = (l: string) => {
    if (l === '') {
      dispatch()
      return
    }
    if (l.startsWith(':')) return
    const i = l.indexOf(':')
    const field = i < 0 ? l : l.slice(0, i)
    let value = i < 0 ? '' : l.slice(i + 1)
    if (value.startsWith(' ')) value = value.slice(1)
    if (field === 'event') event = value
    else if (field === 'data') data.push(value)
  }

  return {
    push(chunk: string) {
      let s = chunk
      // `\r` cuối chunk trước + `\n` đầu chunk này là MỘT ký tự xuống dòng
      if (pendingCr && s.startsWith('\n')) s = s.slice(1)
      pendingCr = false
      buf += s
      let start = 0
      for (let i = 0; i < buf.length; i++) {
        const c = buf[i]
        if (c !== '\n' && c !== '\r') continue
        line(buf.slice(start, i))
        if (c === '\r') {
          if (i + 1 < buf.length) {
            if (buf[i + 1] === '\n') i++
          } else {
            pendingCr = true
          }
        }
        start = i + 1
      }
      buf = buf.slice(start)
    },
    end() {
      if (buf !== '') line(buf)
      buf = ''
      dispatch()
    },
  }
}
