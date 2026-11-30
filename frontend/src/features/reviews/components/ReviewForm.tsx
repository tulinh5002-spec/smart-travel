import { useEffect, useId, useRef, useState, type FormEvent } from 'react'
import { useSaveReview } from '@/features/reviews/api'
import { MAX_CONTENT, MIN_CONTENT } from '@/features/reviews/format'
import { StarInput } from '@/features/reviews/components/Stars'
import { ApiError } from '@/shared/api/client'
import type { Review } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.reviews

function errorMessage(e: unknown): string {
  if (!(e instanceof ApiError)) return t.genericError
  const p = e.problem
  if (p.code === 'ALREADY_REVIEWED') return t.alreadyReviewed
  if (p.code === 'RATE_LIMITED') return t.rateLimited
  return p.errors?.[0]?.message ?? p.detail ?? t.genericError
}

/** Viết mới (`initial` null) hoặc sửa review của mình (PRD US3.1). */
export function ReviewForm({ placeId, slug, initial, onDone }: {
  placeId: number
  slug: string
  initial: Review | null
  onDone: () => void
}) {
  const id = useId()
  const [rating, setRating] = useState(initial?.rating ?? 0)
  const [content, setContent] = useState(initial?.content ?? '')
  const [error, setError] = useState<string | null>(null)
  const save = useSaveReview(placeId, slug)
  const textRef = useRef<HTMLTextAreaElement>(null)
  const length = content.trim().length

  useEffect(() => {
    textRef.current?.focus()
  }, [])

  function submit(e: FormEvent) {
    e.preventDefault()
    if (rating < 1) return setError(t.needRating)
    if (length < MIN_CONTENT) return setError(t.tooShort(MIN_CONTENT))
    setError(null)
    save.mutate(
      { id: initial?.id, rating, content: content.trim() },
      {
        onSuccess: onDone,
        onError: (err) => setError(errorMessage(err)),
      },
    )
  }

  return (
    <form onSubmit={submit} noValidate className="rounded-3xl border bg-muted/40 p-5">
      <fieldset>
        <legend className="text-sm font-semibold">{t.yourRating}</legend>
        <div className="mt-1">
          <StarInput name={`${id}-rating`} value={rating} onChange={setRating} />
        </div>
      </fieldset>
      <label htmlFor={`${id}-content`} className="mt-4 block text-sm font-semibold">{t.content}</label>
      <textarea id={`${id}-content`} ref={textRef} value={content} maxLength={MAX_CONTENT} rows={4}
        onChange={(e) => setContent(e.target.value)} placeholder={t.placeholder}
        aria-describedby={`${id}-count`} aria-invalid={error != null && length < MIN_CONTENT}
        className="mt-1 w-full resize-y rounded-2xl border bg-background p-3 text-base leading-6 outline-none focus:border-primary" />
      <p id={`${id}-count`} className="text-right text-xs text-muted-foreground">{t.length(length, MAX_CONTENT)}</p>
      {error && <p role="alert" className="mt-2 text-sm text-destructive">{error}</p>}
      <div className="mt-3 flex flex-wrap gap-2">
        <button type="submit" disabled={save.isPending}
          className="rounded-full bg-primary px-5 py-2 text-sm font-semibold text-primary-foreground transition hover:brightness-110 disabled:opacity-60">
          {initial ? t.save : t.submit}
        </button>
        <button type="button" onClick={onDone} className="rounded-full border px-5 py-2 text-sm font-semibold hover:border-primary">
          {t.cancel}
        </button>
      </div>
    </form>
  )
}
