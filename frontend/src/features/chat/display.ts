import { vi } from '@/shared/i18n/vi'

const t = vi.chat

/** Sau ngần này ms chưa có chữ nào thì báo trước là có thể chờ lâu (Ollama chạy CPU ~35 s trước token đầu). */
export const SLOW_HINT_MS = 8000

export function formatClock(iso: string): string {
  const d = new Date(iso)
  return Number.isNaN(d.getTime()) ? '' : d.toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' })
}

export function errorText(code: string | undefined): string {
  return (code && t.errors[code]) || t.errors.default
}
