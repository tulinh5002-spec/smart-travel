// Chỉ chấp nhận đường dẫn nội bộ ("/..." nhưng không phải "//..." hay "/\..."), tránh open redirect.
export function safeFrom(value: unknown): string {
  if (typeof value !== 'string') return '/'
  if (!value.startsWith('/') || value.startsWith('//') || value.startsWith('/\\')) return '/'
  return value
}
