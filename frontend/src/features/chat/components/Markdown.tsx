import { Fragment, type ReactNode } from 'react'
import { Link } from 'react-router-dom'
import type { ChatSource } from '@/features/chat/api'
import { INLINE, PARTIAL_CITE_AT_END, parseBlocks } from '@/features/chat/text'

/**
 * Hiển thị câu trả lời của LLM: markdown tối giản (đoạn, tiêu đề, danh sách `-`/`*`/`•`/`1.`, **đậm**, *nghiêng*,
 * `code`) dựng thành phần tử React — KHÔNG dùng innerHTML, nên nội dung (kể cả review người dùng được LLM trích lại)
 * không thể chèn HTML/script. Link markdown `[chữ](url)` chỉ giữ phần chữ.
 *
 * Trích dẫn `[P12]`/`[G3]` (cả dạng gộp `[P12, G3]`) thành số thứ tự nguồn; nguồn có slug thì là link tới trang địa
 * điểm. Khoá không có trong `sources` bị bỏ (TECH 7.3 bước 9). Lúc đang stream, phần trích dẫn còn dở ở cuối
 * (`[P1`) được ẩn để chữ không nhấp nháy.
 */

interface Ctx {
  sources: ChatSource[]
}

function citation(raw: string, ctx: Ctx, key: string): ReactNode {
  const keys = raw.slice(1, -1).split(/[,;]/).map((k) => k.trim())
  const refs = keys
    .map((k) => ({ k, i: ctx.sources.findIndex((s) => s.key === k) }))
    .filter((r) => r.i >= 0)
  if (refs.length === 0) return null
  return (
    <Fragment key={key}>
      {refs.map(({ k, i }) => {
        const s = ctx.sources[i]
        const cls = 'ml-0.5 inline-grid min-w-4 place-items-center rounded-full bg-accent px-1 align-super text-[10px] leading-4 font-semibold text-accent-foreground'
        return s.slug
          ? <Link key={k} to={`/places/${s.slug}`} title={s.name} aria-label={`Nguồn: ${s.name}`} className={`${cls} hover:bg-primary hover:text-primary-foreground`}>{i + 1}</Link>
          : <span key={k} title={s.name} aria-label={`Nguồn: ${s.name}`} className={cls}>{i + 1}</span>
      })}
    </Fragment>
  )
}

function inline(text: string, ctx: Ctx, prefix: string): ReactNode[] {
  const out: ReactNode[] = []
  let last = 0
  let n = 0
  for (const m of text.matchAll(INLINE)) {
    const tok = m[0]
    const at = m.index
    if (at > last) out.push(text.slice(last, at))
    const key = `${prefix}-${n++}`
    if (tok.startsWith('**') || tok.startsWith('__')) out.push(<strong key={key} className="font-semibold">{inline(tok.slice(2, -2), ctx, key)}</strong>)
    else if (tok.startsWith('`')) out.push(<code key={key} className="rounded bg-background/70 px-1 text-[13px]">{tok.slice(1, -1)}</code>)
    else if (/^\[\s*[PG]\d/.test(tok)) out.push(citation(tok, ctx, key))
    else if (tok.startsWith('[')) out.push(tok.slice(1, tok.indexOf('](')))
    else out.push(<em key={key}>{inline(tok.slice(1, -1), ctx, key)}</em>)
    last = at + tok.length
  }
  if (last < text.length) out.push(text.slice(last))
  return out
}

export function Markdown({ text, sources, streaming = false }: { text: string; sources: ChatSource[]; streaming?: boolean }) {
  const src = streaming ? text.replace(PARTIAL_CITE_AT_END, '') : text
  const ctx = { sources }
  return (
    <div className="space-y-1.5 break-words">
      {parseBlocks(src).map((b, i) => {
        const k = `b${i}`
        if (b.kind === 'h') return <p key={k} className="font-semibold">{inline(b.text, ctx, k)}</p>
        if (b.kind === 'p') {
          return (
            <p key={k}>
              {b.lines.map((l, j) => (
                <Fragment key={j}>{j > 0 && <br />}{inline(l, ctx, `${k}-${j}`)}</Fragment>
              ))}
            </p>
          )
        }
        const List = b.kind === 'ul' ? 'ul' : 'ol'
        return (
          <List key={k} className={`space-y-1 pl-5 ${b.kind === 'ul' ? 'list-disc' : 'list-decimal'}`}>
            {b.items.map((it, j) => <li key={j}>{inline(it, ctx, `${k}-${j}`)}</li>)}
          </List>
        )
      })}
    </div>
  )
}
