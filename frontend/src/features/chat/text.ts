/** Xử lý văn bản câu trả lời (thuần, có test): trích dẫn, khối markdown. Hiển thị ở `components/Markdown.tsx`. */

export const CITE = /\[\s*([PG]\d+(?:\s*[,;]\s*[PG]\d+)*)\s*\]/g
export const INLINE = /(\*\*[^*\n]+?\*\*|__[^_\n]+?__|\[\s*[PG]\d+(?:\s*[,;]\s*[PG]\d+)*\s*\]|\[[^\]\n]+\]\([^)\s]*\)|`[^`\n]+`|\*[^*\s][^*\n]*?\*)/g
export const PARTIAL_CITE_AT_END = /\[\s*(?:[PG]\d*(?:\s*[,;]\s*(?:[PG]\d*)?)*)?$/

/** Bỏ trích dẫn khi sao chép: "Mì Quảng [P3]." → "Mì Quảng." */
export function stripCitations(text: string): string {
  return text
    .replace(CITE, '')
    .replace(/[ \t]+([.,;:!?)])/g, '$1')
    .replace(/[ \t]{2,}/g, ' ')
    .replace(/[ \t]+$/gm, '')
}

export type Block =
  | { kind: 'p'; lines: string[] }
  | { kind: 'h'; text: string }
  | { kind: 'ul' | 'ol'; items: string[] }

const BULLET = /^\s*(?:[-*•+])\s+(.*)$/
const ORDERED = /^\s*\d{1,3}[.)]\s+(.*)$/
const HEADING = /^\s*#{1,6}\s+(.*)$/

export function parseBlocks(text: string): Block[] {
  const blocks: Block[] = []
  // Khối đang mở là phần tử cuối của `blocks` (h không bao giờ "mở")
  let open = false
  const last = () => (open ? blocks[blocks.length - 1] : undefined)
  for (const raw of text.replace(/\r\n?/g, '\n').split('\n')) {
    const line = raw.trimEnd()
    if (line.trim() === '') {
      open = false
      continue
    }
    const h = HEADING.exec(line)
    const item = BULLET.exec(line) ?? ORDERED.exec(line)
    const cur = last()
    if (h) {
      blocks.push({ kind: 'h', text: h[1] })
      open = false
    } else if (item) {
      const kind = BULLET.test(line) ? 'ul' : 'ol'
      if (cur && cur.kind === kind) cur.items.push(item[1])
      else blocks.push({ kind, items: [item[1]] })
      open = true
    } else if (cur && (cur.kind === 'ul' || cur.kind === 'ol') && /^\s{2,}/.test(raw)) {
      // dòng thụt lề sau một mục danh sách = phần tiếp theo của mục đó
      cur.items[cur.items.length - 1] += ` ${line.trim()}`
    } else if (cur && cur.kind === 'p') {
      cur.lines.push(line.trim())
    } else {
      blocks.push({ kind: 'p', lines: [line.trim()] })
      open = true
    }
  }
  return blocks
}

/**
 * Làm sạch câu hỏi trước khi gửi, khớp kiểm tra của BE (D14: chặn ký tự điều khiển trừ xuống dòng/tab, U+2028/2029,
 * ký tự bidi gồm U+061C, BOM → 400): CR/CRLF → xuống dòng, bidi/BOM bỏ hẳn, ký tự điều khiển khác → dấu cách; chuẩn hoá NFC
 * (BE đếm 1..500 code point sau NFC + bỏ khoảng trắng hai đầu).
 */
export function sanitizeQuestion(text: string): string {
  return text
    .replace(/\r\n?/g, '\n')
    .replace(/[\u200E\u200F\u061C\u202A-\u202E\u2066-\u2069\uFEFF]/g, '')
    .replace(/[^]/g, (c) => (isBlockedControl(c.charCodeAt(0)) ? ' ' : c))
    .normalize('NFC')
    .trim()
}

/** Ký tự điều khiển C0 (trừ tab, xuống dòng), DEL, C1, U+2028/2029 — so theo mã để khỏi viết ký tự điều khiển trong regex. */
function isBlockedControl(code: number): boolean {
  return (code < 0x20 && code !== 0x09 && code !== 0x0a) || (code >= 0x7f && code <= 0x9f) || code === 0x2028 || code === 0x2029
}
