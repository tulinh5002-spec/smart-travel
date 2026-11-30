import { useEffect, useRef, useState } from 'react'
import googleIcon from '@/assets/figma/icons/google.svg'
import { vi } from '@/shared/i18n/vi'

interface GoogleCredentialResponse {
  credential?: string
}

interface GoogleIdApi {
  initialize: (options: {
    client_id: string
    callback: (response: GoogleCredentialResponse) => void
  }) => void
  renderButton: (parent: HTMLElement, options: {
    theme: 'outline'
    size: 'large'
    text: 'continue_with'
    shape: 'pill'
    width: number
  }) => void
}

declare global {
  interface Window {
    google?: { accounts: { id: GoogleIdApi } }
  }
}

let googleScriptLoad: Promise<void> | null = null

function loadGoogleIdentity(): Promise<void> {
  if (window.google?.accounts.id) return Promise.resolve()
  if (googleScriptLoad) return googleScriptLoad

  const script = document.createElement('script')
  script.src = 'https://accounts.google.com/gsi/client'
  script.async = true
  script.defer = true
  script.dataset.googleIdentity = 'true'
  googleScriptLoad = new Promise((resolve, reject) => {
    script.onload = () => resolve()
    script.onerror = () => {
      googleScriptLoad = null
      script.remove()
      reject(new Error('Google Identity Services không tải được'))
    }
  })
  document.head.append(script)
  return googleScriptLoad
}

export function GoogleSignInButton({
  onCredential,
  disabled,
}: {
  onCredential: (credential: string) => void
  disabled: boolean
}) {
  const clientId = import.meta.env.VITE_GOOGLE_CLIENT_ID?.trim() ?? ''
  const buttonRef = useRef<HTMLDivElement>(null)
  const onCredentialRef = useRef(onCredential)
  const [loadError, setLoadError] = useState(false)

  useEffect(() => {
    onCredentialRef.current = onCredential
  }, [onCredential])

  useEffect(() => {
    if (!clientId) return
    let active = true
    void loadGoogleIdentity().then(() => {
      if (!active) return
      if (!buttonRef.current || !window.google?.accounts.id) {
        setLoadError(true)
        return
      }
      window.google.accounts.id.initialize({
        client_id: clientId,
        callback: (response) => {
          if (response.credential) onCredentialRef.current(response.credential)
        },
      })
      window.google.accounts.id.renderButton(buttonRef.current, {
        theme: 'outline',
        size: 'large',
        text: 'continue_with',
        shape: 'pill',
        width: Math.floor(buttonRef.current.clientWidth),
      })
    }).catch(() => {
      if (active) setLoadError(true)
    })
    return () => {
      active = false
    }
  }, [clientId])

  const t = vi.auth
  return (
    <>
      {clientId ? (
        <div
          ref={buttonRef}
          aria-label={t.google}
          aria-busy={disabled}
          className={`mt-7 min-h-10 transition-opacity ${disabled ? 'pointer-events-none opacity-60' : ''}`}
        />
      ) : (
        <button
          type="button"
          disabled
          className="mt-7 flex w-full items-center justify-center gap-2 rounded-full border bg-background px-7 py-3.5 opacity-70"
        >
          <img src={googleIcon} alt="" aria-hidden className="h-[18px] w-[18px]" />
          <span className="text-[15px] leading-[22.5px] font-semibold">{t.google}</span>
          <span className="rounded-full bg-muted px-2.5 py-0.5 text-[11px] leading-[16.5px] font-semibold text-muted-foreground">
            {t.comingSoon}
          </span>
        </button>
      )}
      {loadError && <p role="alert" className="mt-2 text-sm text-destructive">{t.googleLoadFailed}</p>}
    </>
  )
}
