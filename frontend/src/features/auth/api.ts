import { api, type AuthResponse } from '@/shared/api/client'

export const authApi = {
  login: (body: { email: string; password: string }) =>
    api<AuthResponse>('/auth/login', { method: 'POST', body: JSON.stringify(body) }),
  googleLogin: (credential: string) =>
    api<AuthResponse>('/auth/google', { method: 'POST', body: JSON.stringify({ credential }) }),
  register: (body: { email: string; password: string; displayName: string }) =>
    api<AuthResponse>('/auth/register', { method: 'POST', body: JSON.stringify(body) }),
  logout: () => api<void>('/auth/logout', { method: 'POST' }),
}
