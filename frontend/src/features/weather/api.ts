import { useQuery } from '@tanstack/react-query'
import { api, ApiError } from '@/shared/api/client'
import type { Forecast, WeatherSuggestions } from '@/shared/api/types'

/**
 * BE gọi Open-Meteo với timeout 5 s mỗi request (current + daily) rồi trả 503 `WEATHER_UNAVAILABLE`; FE chờ tối đa
 * WEATHER_TIMEOUT_MS. Không retry lỗi từ BE (503 là lỗi đã biết, retry chỉ làm trang chờ lâu hơn), retry 1 lần
 * với lỗi mạng/hết giờ.
 */
export const WEATHER_TIMEOUT_MS = 12_000

const retryNetworkOnce = (failures: number, error: Error) => !(error instanceof ApiError) && failures < 1

export function useForecast() {
  return useQuery({
    queryKey: ['weather', 'forecast'],
    queryFn: () => api<Forecast>('/weather/forecast', undefined, { timeoutMs: WEATHER_TIMEOUT_MS }),
    staleTime: 5 * 60_000,
    retry: retryNetworkOnce,
  })
}

/** 3 địa điểm hợp thời tiết hôm nay (BE trả 503 khi Open-Meteo lỗi). */
export function useWeatherSuggestions() {
  return useQuery({
    queryKey: ['weather', 'suggestions'],
    queryFn: () => api<WeatherSuggestions>('/weather/suggestions', undefined, { timeoutMs: WEATHER_TIMEOUT_MS }),
    staleTime: 5 * 60_000,
    retry: retryNetworkOnce,
  })
}
