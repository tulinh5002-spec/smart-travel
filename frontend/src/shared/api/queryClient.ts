import { QueryClient } from '@tanstack/react-query'

/** Dùng chung cho QueryClientProvider (main.tsx) và route loader (router.tsx). */
export const queryClient = new QueryClient({
  defaultOptions: { queries: { staleTime: 30_000, retry: 1 } },
})
