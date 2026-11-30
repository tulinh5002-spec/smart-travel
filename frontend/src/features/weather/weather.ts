export type WeatherIcon = 'sun' | 'cloud-sun' | 'cloud' | 'fog' | 'drizzle' | 'rain' | 'storm' | 'snow'

/** Mã WMO (Open-Meteo) → nhãn tiếng Việt + icon. Mã lạ → "Không rõ" với icon mây. */
export function wmoInfo(code: number): { label: string; icon: WeatherIcon } {
  if (code === 0) return { label: 'Trời quang', icon: 'sun' }
  if (code === 1) return { label: 'Ít mây', icon: 'cloud-sun' }
  if (code === 2) return { label: 'Có mây', icon: 'cloud-sun' }
  if (code === 3) return { label: 'Nhiều mây', icon: 'cloud' }
  if (code === 45 || code === 48) return { label: 'Sương mù', icon: 'fog' }
  if (code >= 51 && code <= 57) return { label: 'Mưa phùn', icon: 'drizzle' }
  if (code === 61) return { label: 'Mưa nhỏ', icon: 'rain' }
  if (code === 63) return { label: 'Mưa vừa', icon: 'rain' }
  if (code === 65) return { label: 'Mưa to', icon: 'rain' }
  if (code === 66 || code === 67) return { label: 'Mưa lạnh', icon: 'rain' }
  if ((code >= 71 && code <= 77) || code === 85 || code === 86) return { label: 'Tuyết', icon: 'snow' }
  if (code >= 80 && code <= 82) return { label: 'Mưa rào', icon: 'rain' }
  if (code >= 95 && code <= 99) return { label: 'Mưa giông', icon: 'storm' }
  return { label: 'Không rõ', icon: 'cloud' }
}

/** Màu icon thời tiết theo Figma: nắng cam, còn lại xanh chủ đạo. */
export function iconColor(icon: WeatherIcon): string {
  return icon === 'sun' ? 'text-sunset' : icon === 'cloud' || icon === 'fog' ? 'text-muted-foreground' : 'text-primary'
}

export type TempUnit = 'C' | 'F'

/** Nhiệt độ làm tròn theo đơn vị hiển thị (dữ liệu luôn là °C). */
export function temp(c: number, unit: TempUnit): number {
  return Math.round(unit === 'F' ? (c * 9) / 5 + 32 : c)
}

/** Ngày trong dự báo: phần tử đầu là "Hôm nay", còn lại CN/T2…T7; kèm "dd/MM". `date` dạng YYYY-MM-DD. */
export function dayLabel(date: string, index: number): { name: string; short: string } {
  const [y, m, d] = date.split('-').map(Number)
  const dow = new Date(Date.UTC(y, m - 1, d)).getUTCDay()
  const name = index === 0 ? 'Hôm nay' : dow === 0 ? 'CN' : `T${dow + 1}`
  return { name, short: `${String(d).padStart(2, '0')}/${String(m).padStart(2, '0')}` }
}

const VN = 'Asia/Ho_Chi_Minh'

/** "Thứ Bảy, 14/11/2026" theo giờ Việt Nam. */
export function longDate(now: Date): string {
  const weekday = new Intl.DateTimeFormat('vi-VN', { weekday: 'long', timeZone: VN }).format(now)
  const date = new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric', timeZone: VN }).format(now)
  return `${weekday.charAt(0).toUpperCase()}${weekday.slice(1)}, ${date}`
}

/** "19:20" theo giờ Việt Nam. */
export function clockTime(iso: string): string {
  return new Intl.DateTimeFormat('vi-VN', { hour: '2-digit', minute: '2-digit', hour12: false, timeZone: VN })
    .format(new Date(iso))
}
