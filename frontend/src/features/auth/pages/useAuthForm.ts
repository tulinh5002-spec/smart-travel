import { useEffect, useRef, useState } from 'react'
import { ApiError } from '@/shared/api/client'
import { vi } from '@/shared/i18n/vi'

// Chạy một hành động auth, gom lỗi BE thành lỗi theo field (chỉ field của form) + lỗi chung.
export function useAuthForm(knownFields: readonly string[]) {
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({})
  const [formError, setFormError] = useState<string | null>(null)
  const [pending, setPending] = useState(false)
  const formRef = useRef<HTMLFormElement>(null)

  // Sau khi lỗi đã được render, đưa focus vào ô lỗi đầu tiên trong chính form này.
  useEffect(() => {
    if (Object.keys(fieldErrors).length > 0) {
      formRef.current?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus()
    }
  }, [fieldErrors])

  async function run(action: () => Promise<void>): Promise<boolean> {
    setPending(true)
    setFieldErrors({})
    setFormError(null)
    try {
      await action()
      return true
    } catch (e) {
      if (e instanceof ApiError) {
        const { errors, code, detail } = e.problem
        const byField: Record<string, string> = {}
        const general: string[] = []
        for (const err of errors ?? []) {
          if (knownFields.includes(err.field)) {
            byField[err.field] = byField[err.field] ? `${byField[err.field]}. ${err.message}` : err.message
          } else {
            general.push(err.message)
          }
        }
        setFieldErrors(byField)
        if (general.length > 0) setFormError(general.join('. '))
        else if (Object.keys(byField).length === 0) {
          setFormError((code && vi.auth.errors[code]) || detail || vi.auth.unknownError)
        }
      } else {
        setFormError(vi.auth.unknownError)
      }
      return false
    } finally {
      setPending(false)
    }
  }

  return { fieldErrors, formError, pending, run, formRef }
}
