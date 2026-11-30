import { act, render, waitFor } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { GoogleSignInButton } from '@/features/auth/pages/GoogleSignInButton'

interface GoogleIdOptions {
  client_id: string
  callback: (response: { credential?: string }) => void
}

interface GoogleButtonOptions {
  theme: 'outline'
  size: 'large'
  text: 'continue_with'
  shape: 'pill'
  width: number
}

describe('GoogleSignInButton', () => {
  afterEach(() => {
    vi.unstubAllEnvs()
    delete window.google
  })

  it('initializes Google Identity Services and forwards the returned credential', async () => {
    vi.stubEnv('VITE_GOOGLE_CLIENT_ID', 'web-client-id')
    const initialize = vi.fn<(options: GoogleIdOptions) => void>()
    const renderButton = vi.fn<(parent: HTMLElement, options: GoogleButtonOptions) => void>()
    window.google = { accounts: { id: { initialize, renderButton } } }
    const onCredential = vi.fn()

    render(<GoogleSignInButton onCredential={onCredential} disabled={false} />)

    await waitFor(() => expect(renderButton).toHaveBeenCalledOnce())
    expect(initialize).toHaveBeenCalledWith(expect.objectContaining({ client_id: 'web-client-id' }))
    const options = initialize.mock.calls[0]?.[0]
    if (!options) throw new Error('Google Identity Services was not initialized')

    act(() => options.callback({ credential: 'verified-id-token' }))

    expect(onCredential).toHaveBeenCalledWith('verified-id-token')
  })
})
