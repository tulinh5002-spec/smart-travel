// Access token chỉ giữ trong bộ nhớ (không localStorage). Refresh token nằm trong cookie HttpOnly.
let accessToken: string | null = null

export const tokenStore = {
  get: () => accessToken,
  set: (t: string | null) => {
    accessToken = t
  },
}
