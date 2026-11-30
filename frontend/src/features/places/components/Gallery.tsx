import { useState } from 'react'
import chevronLeft from '@/assets/figma/icons/chevron-left-page.svg'
import chevronRight from '@/assets/figma/icons/chevron-right-page.svg'
import { PlaceImage } from '@/features/places/components/PlaceImage'
import type { Category } from '@/shared/api/types'
import { vi } from '@/shared/i18n/vi'

const t = vi.place
export const MAX_THUMBS = 4

const navButton = 'absolute top-1/2 grid h-10 w-10 -translate-y-1/2 place-items-center rounded-full bg-white/95 shadow-icon transition hover:bg-white'

/**
 * Gallery theo Figma "03": ảnh lớn + tối đa 4 ảnh nhỏ (2×2). Nhiều hơn 4 ảnh thì ô cuối hiện "+N" và nút ‹ › trên
 * ảnh lớn duyệt được mọi ảnh (API cho tới 11 ảnh).
 */
export function Gallery({ images, name, category }: { images: string[]; name: string; category: Category }) {
  const [active, setActive] = useState(0)
  // Ảnh nhỏ lỗi (URL ảnh phụ hỏng) thì thay bằng ô màu thay vì biểu tượng ảnh vỡ
  const [brokenThumbs, setBrokenThumbs] = useState<ReadonlySet<string>>(new Set())
  const main = images[active] ?? null
  const thumbs = images.slice(0, MAX_THUMBS)
  const hidden = images.length - thumbs.length
  const go = (i: number) => setActive((i + images.length) % images.length)
  return (
    <div className={`mt-6 grid gap-3 ${thumbs.length > 1 ? 'lg:grid-cols-[2fr_1fr]' : ''}`}>
      <div className="relative">
        <PlaceImage src={main} name={name} category={category}
          className="aspect-[16/10] w-full rounded-card object-cover lg:aspect-auto lg:h-[508px]" />
        {images.length > 1 && (
          <>
            <button type="button" onClick={() => go(active - 1)} aria-label={t.prevImage} className={`${navButton} left-4`}>
              <img src={chevronLeft} alt="" aria-hidden className="h-4 w-4" />
            </button>
            <button type="button" onClick={() => go(active + 1)} aria-label={t.nextImage} className={`${navButton} right-4`}>
              <img src={chevronRight} alt="" aria-hidden className="h-4 w-4" />
            </button>
            <span aria-live="polite" className="absolute right-4 bottom-4 rounded-full bg-navy/70 px-3 py-1 text-xs font-semibold text-cloud">
              {active + 1}/{images.length}
            </span>
          </>
        )}
      </div>
      {thumbs.length > 1 && (
        <div className="grid grid-cols-4 gap-3 lg:grid-cols-2 lg:grid-rows-2" role="group" aria-label={t.gallery}>
          {thumbs.map((src, i) => {
            const more = i === thumbs.length - 1 && hidden > 0
            return (
              <button key={src} type="button" onClick={() => setActive(i)} aria-label={t.showImage(i + 1)}
                aria-pressed={i === active}
                className={`relative overflow-hidden rounded-3xl border-2 transition ${i === active ? 'border-primary' : 'border-transparent hover:opacity-90'}`}>
                {brokenThumbs.has(src)
                  ? <span aria-hidden className="block aspect-square h-full w-full bg-gradient-ocean lg:aspect-auto" />
                  : <img src={src} alt="" onError={() => setBrokenThumbs((s) => new Set(s).add(src))}
                      className="aspect-square h-full w-full object-cover lg:aspect-auto" />}
                {more && (
                  <span aria-hidden className="absolute inset-0 grid place-items-center bg-navy/55 text-lg font-bold text-cloud">
                    +{hidden}
                  </span>
                )}
              </button>
            )
          })}
        </div>
      )}
    </div>
  )
}
