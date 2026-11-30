import { useEffect, useRef, useState } from 'react'
import { Link } from 'react-router-dom'
import bot16 from '@/assets/figma/icons/bot-16.svg'
import copyIcon from '@/assets/figma/icons/copy.svg'
import externalIcon from '@/assets/figma/icons/external-link.svg'
import refreshIcon from '@/assets/figma/icons/refresh.svg'
import sparkles from '@/assets/figma/icons/sparkles-12.svg'
import type { UiMessage } from '@/features/chat/chatState'
import { ChatPlaceCard } from '@/features/chat/components/ChatPlaceCard'
import { Markdown } from '@/features/chat/components/Markdown'
import { SLOW_HINT_MS, errorText, formatClock } from '@/features/chat/display'
import { stripCitations } from '@/features/chat/text'
import { vi } from '@/shared/i18n/vi'

const t = vi.chat

function BotAvatar() {
  return (
    <span className="mt-1 grid h-8 w-8 shrink-0 place-items-center rounded-full bg-gradient-ocean" aria-hidden>
      <img src={bot16} alt="" className="h-4 w-4" />
    </span>
  )
}

export function UserBubble({ m }: { m: UiMessage }) {
  return (
    <div className="flex justify-end">
      <div className="flex max-w-[85%] flex-col items-end sm:max-w-[75%]">
        <p className="sr-only">{t.you}:</p>
        <div className="rounded-3xl rounded-br-xl bg-primary px-4 py-3 text-sm leading-5 whitespace-pre-wrap break-words text-primary-foreground">
          {m.content}
        </div>
        <time dateTime={m.createdAt} className="pt-1 text-[11px] leading-4 text-muted-foreground">{formatClock(m.createdAt)}</time>
      </div>
    </div>
  )
}

function Dots() {
  return (
    <span className="inline-flex items-center gap-1 py-1.5" aria-hidden>
      {[0, 150, 300].map((d) => (
        <span key={d} className="h-1.5 w-1.5 animate-bounce rounded-full bg-muted-foreground/70 motion-reduce:animate-none"
          style={{ animationDelay: `${d}ms` }} />
      ))}
    </span>
  )
}

function useCopy() {
  const [state, setState] = useState<'idle' | 'ok' | 'fail'>('idle')
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined)
  useEffect(() => () => clearTimeout(timer.current), [])
  const copy = async (text: string) => {
    try {
      await navigator.clipboard.writeText(text)
      setState('ok')
    } catch {
      setState('fail')
    }
    clearTimeout(timer.current)
    timer.current = setTimeout(() => setState('idle'), 2000)
  }
  return { state, copy }
}

const chip = 'inline-flex items-center gap-1 rounded-full border px-3 py-1 text-xs leading-4 font-medium text-muted-foreground hover:bg-muted disabled:cursor-not-allowed disabled:opacity-50'

/** Liên kết cảnh báo giá: ưu tiên thẻ địa điểm của câu trả lời, không có thì lấy nguồn có slug. */
function priceLinks(m: UiMessage): { slug: string; name: string }[] {
  const fromPlaces = m.places.map((p) => ({ slug: p.slug, name: p.name }))
  const list = fromPlaces.length > 0 ? fromPlaces : m.sources.filter((s) => s.slug).map((s) => ({ slug: s.slug!, name: s.name }))
  return list.filter((x, i) => list.findIndex((y) => y.slug === x.slug) === i)
}

export function AssistantBubble({ m, canRegenerate, onRegenerate }: {
  m: UiMessage
  /** Chỉ câu trả lời cuối, khi không có lượt nào đang chạy */
  canRegenerate: boolean
  onRegenerate: () => void
}) {
  const { state, copy } = useCopy()
  const [slow, setSlow] = useState(false)
  const waiting = m.status === 'streaming' && m.content === ''
  useEffect(() => {
    if (!waiting) return
    const id = setTimeout(() => setSlow(true), SLOW_HINT_MS)
    return () => {
      clearTimeout(id)
      setSlow(false)
    }
  }, [waiting])

  const done = m.status === 'done'
  const hasText = m.content.trim() !== ''
  const priceIssue = m.warnings.some((w) => w.code === 'PRICE_MISMATCH')
  const amounts = [...new Set(m.warnings.filter((w) => w.code === 'PRICE_MISMATCH' && w.text).map((w) => w.text!))]
  const links = priceIssue ? priceLinks(m) : []
  const sourceNames = [...new Set(m.sources.map((s) => s.name))]

  return (
    <div className="flex gap-3">
      <BotAvatar />
      <div className="flex min-w-0 max-w-full flex-1 flex-col items-start sm:max-w-[85%]">
        <p className="sr-only">{t.assistantName}:</p>
        {(hasText || waiting) && (
          <div className="max-w-full rounded-3xl rounded-bl-xl bg-muted px-4 py-3 text-sm leading-[22.75px]">
            {waiting
              ? <><Dots /><span className="sr-only">{t.typing}</span></>
              : <Markdown text={m.content} sources={m.sources} streaming={m.status === 'streaming'} />}
          </div>
        )}
        {waiting && slow && <p className="pt-2 text-xs leading-4 text-muted-foreground">{t.slowHint}</p>}

        {m.status === 'error' && (
          <p role="alert" className={`mt-2 rounded-2xl border px-3 py-2 text-xs leading-5 ${m.error === 'STOPPED' ? 'text-muted-foreground' : 'border-destructive/30 bg-destructive/5 text-destructive'}`}>
            {errorText(m.error)}
            {m.error === 'RATE_LIMITED' && <> <Link to="/pricing" className="font-semibold underline">{t.seePlans}</Link></>}
          </p>
        )}

        {done && links.length > 0 && (
          <p role="note" className="mt-2 rounded-2xl border border-sunset/40 bg-sunset/10 px-3 py-2 text-xs leading-5 text-foreground">
            ⚠️ {t.priceWarning(amounts)}{' '}
            {links.map((l, i) => (
              <span key={l.slug}>{i > 0 && ', '}<Link to={`/places/${l.slug}`} className="font-semibold text-primary underline">{l.name}</Link></span>
            ))}
          </p>
        )}
        {done && priceIssue && links.length === 0 && (
          <p role="note" className="mt-2 rounded-2xl border border-sunset/40 bg-sunset/10 px-3 py-2 text-xs leading-5">⚠️ {t.priceWarningFallback(amounts)}</p>
        )}

        {done && m.places.length > 0 && (
          <div className="-mx-1 flex max-w-full gap-3 overflow-x-auto px-1 pt-3 pb-1">
            {m.places.slice(0, 3).map((p) => <ChatPlaceCard key={p.id} place={p} />)}
          </div>
        )}

        {done && sourceNames.length > 0 && (
          <p className="pt-2 text-[11px] leading-4 text-muted-foreground">{t.sourcesLabel} {sourceNames.join(' · ')}</p>
        )}

        {m.status !== 'streaming' && (
          <div className="flex flex-wrap items-center gap-1 pt-2">
            {canRegenerate && (
              <button type="button" onClick={onRegenerate} className={chip}>
                <img src={refreshIcon} alt="" aria-hidden className="h-3 w-3" />{t.regenerate}
              </button>
            )}
            {hasText && (
              <button type="button" onClick={() => void copy(stripCitations(m.content))} className={chip}>
                <img src={copyIcon} alt="" aria-hidden className="h-3 w-3" />
                {state === 'ok' ? t.copied : state === 'fail' ? t.copyFailed : t.copy}
              </button>
            )}
            {done && m.suggestPlanner && (
              <Link to="/planner" className="inline-flex items-center gap-1 rounded-full bg-sunset px-3 py-1 text-xs leading-4 font-semibold text-sunset-foreground shadow-btn hover:brightness-95">
                <img src={sparkles} alt="" aria-hidden className="h-3 w-3" />{t.planDetail}
                <img src={externalIcon} alt="" aria-hidden className="h-3 w-3" />
              </Link>
            )}
          </div>
        )}
        <time dateTime={m.createdAt} className="pt-1 text-[11px] leading-4 text-muted-foreground">{formatClock(m.createdAt)}</time>
      </div>
    </div>
  )
}
