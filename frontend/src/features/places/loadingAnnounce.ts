/**
 * Chống đọc lặp "Đang tải…": khung chờ của AppShellFallback rồi của trang lần lượt mount cho CÙNG một đường dẫn khi BE
 * chậm hơn mốc chờ của loader (đã tái hiện: đọc 2 lần). Chỉ bỏ qua khi cùng đường dẫn trong DEDUPE_MS — sang địa điểm
 * khác vẫn đọc. Dùng performance.now() (đơn điệu) thay vì Date.now() (đổi giờ hệ thống có thể chặn mọi thông báo).
 */
const DEDUPE_MS = 3000
let last: { path: string; at: number } | null = null

export function shouldAnnounceLoading(path: string): boolean {
  const now = performance.now()
  if (last && last.path === path && now - last.at < DEDUPE_MS) return false
  last = { path, at: now }
  return true
}

export function resetAnnounceForTest(): void {
  last = null
}
