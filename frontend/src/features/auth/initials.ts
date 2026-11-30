/** Chữ cái đầu để vẽ avatar: tối đa 2 ký tự, lấy từ chữ đầu và chữ cuối của tên (không phân biệt dấu cách thừa). */
export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean)
  if (parts.length === 0) return '?'
  const first = [...parts[0]][0]
  const last = parts.length > 1 ? [...parts[parts.length - 1]][0] : ''
  return (first + last).toUpperCase()
}
