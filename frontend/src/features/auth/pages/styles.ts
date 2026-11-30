export const submitClass =
  'w-full rounded-full bg-sunset px-7 py-3.5 text-[15px] leading-[22.5px] font-semibold text-sunset-foreground shadow-btn transition hover:brightness-105 disabled:opacity-60'

/**
 * Độ mạnh mật khẩu 0–4: đủ 8 ký tự, có cả chữ và số, có chữ hoa lẫn thường, có ký tự đặc biệt.
 * Chưa đủ 8 ký tự thì luôn là "yếu" (1) vì BE sẽ từ chối.
 */
export function passwordStrength(pw: string): number {
  if (!pw) return 0
  if (pw.length < 8) return 1
  let score = 0
  if (pw.length >= 8) score++
  if (/\p{L}/u.test(pw) && /\d/.test(pw)) score++
  if (/\p{Lu}/u.test(pw) && /\p{Ll}/u.test(pw)) score++
  if (/[^\p{L}\d\s]/u.test(pw)) score++
  return Math.max(score, 1)
}
