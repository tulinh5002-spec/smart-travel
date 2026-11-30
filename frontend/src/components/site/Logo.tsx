import { Link } from 'react-router-dom'
import logoIcon from '@/assets/figma/icons/logo.svg'
import { vi } from '@/shared/i18n/vi'

/** compact: ẩn dòng tagline dưới breakpoint sm (header mobile không đủ chỗ). */
export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <Link to="/" className="flex shrink-0 items-center gap-2">
      <span className="grid h-9 w-9 place-items-center rounded-[20px] bg-gradient-ocean shadow-btn">
        <img src={logoIcon} alt="" aria-hidden className="h-5 w-5" />
      </span>
      <span>
        <span className="block text-base leading-6 font-bold text-foreground">
          {vi.appName} <span className="text-primary">{vi.appNameAccent}</span>
        </span>
        <span className={`${compact ? 'hidden sm:block' : 'block'} text-[10px] leading-[12.5px] font-medium tracking-[1px] text-muted-foreground uppercase`}>
          {vi.tagline}
        </span>
      </span>
    </Link>
  )
}
