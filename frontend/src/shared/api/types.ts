export interface Area {
  slug: string
  name: string
  zone: 'TRUNG_TAM' | 'NAM' | 'BA_NA' | 'MY_SON' | 'CU_LAO_CHAM'
  lat: number
  lng: number
}

export interface Tag {
  slug: string
  name: string
}

export type Category = 'ATTRACTION' | 'FOOD' | 'CAFE' | 'HOTEL' | 'ACTIVITY' | 'SHOPPING'

/** docs/API.md PlaceCard */
export interface PlaceCard {
  id: number
  slug: string
  name: string
  category: Category
  area: { slug: string; name: string }
  imageUrl: string | null
  avgRating: number
  reviewCount: number
  priceFrom: number | null
  tags: string[]
  avgVisitMinutes: number
  indoor: boolean
  favorite: boolean | null
  wishlisted: boolean | null
  lat: number
  lng: number
  /** Chỉ có trong danh sách `nearby` */
  distanceKm?: number
}

export interface PriceItem {
  type: 'TICKET_ADULT' | 'TICKET_CHILD' | 'MEAL_PER_PERSON' | 'ROOM_PER_NIGHT' | 'SERVICE'
  label: string
  minVnd: number
  maxVnd: number
  surveyedAt: string
}

/** dow: 1 = thứ Hai … 7 = Chủ nhật; thiếu ngày = đóng cửa */
export interface OpeningHours {
  dow: number
  open: string
  close: string
}

export interface PlaceDetail extends PlaceCard {
  address: string | null
  lat: number
  lng: number
  description: string | null
  images: string[]
  highlights: string[]
  tips: string[]
  prices: PriceItem[]
  openingHours: OpeningHours[]
  openNow: boolean
  nearby: PlaceCard[]
  similar: PlaceCard[]
}

export interface AutocompleteItem {
  id: number
  slug: string
  name: string
  area: { slug: string; name: string }
}

export interface Page<T> {
  items: T[]
  page: number
  size: number
  total: number
}

export interface PublicStats {
  places: number
  foodPlaces: number
  categories: number
  tags: number
}

/** docs/API.md GET /weather/forecast. Nhiệt độ °C, `code` là mã WMO. */
export interface CurrentWeather {
  temp: number
  feelsLike: number
  code: number
  rainProb: number | null
  humidity: number
  windKmh: number
  updatedAt: string
}
export interface DayForecast {
  date: string
  code: number
  tMin: number
  tMax: number
  rainProb: number | null
}
export interface Forecast {
  current: CurrentWeather
  days: DayForecast[]
}
/** GET /weather/suggestions */
export interface WeatherSuggestions {
  rainy: boolean
  places: PlaceCard[]
}

export interface Review {
  id: number
  rating: number
  content: string
  author: { id: number; displayName: string }
  createdAt: string
  updatedAt: string
  /** Review của người đang đăng nhập (luôn đứng đầu trang 0). */
  mine: boolean
}

export type ReviewSort = 'new' | 'high' | 'low'

// ---------------------------------------------------------------- Lộ trình (docs/API.md TripRequest / TripPlan)
export type SpendLevel = 'SAVING' | 'STANDARD' | 'PREMIUM'
export type Pace = 'RELAXED' | 'NORMAL' | 'PACKED'
export type Transport = 'MOTORBIKE' | 'CAR' | 'WALK_GRAB'
export type LodgingMode = 'AUTO' | 'PLACE' | 'NONE'

export interface TripRequest {
  mode: 'AI' | 'MANUAL'
  startDate: string
  days: number
  adults: number
  children: number
  origin?: string
  budgetVnd?: number
  spendLevel: SpendLevel
  interests: string[]
  pace: Pace
  transport: Transport
  lodging: { mode: LodgingMode; placeId?: number }
  mustInclude: number[]
  exclude: number[]
  notes?: string
}

export interface ItineraryItem {
  id?: number
  type: 'HOTEL' | 'VISIT' | 'MEAL' | 'FREE'
  slot: 'MORNING' | 'AFTERNOON' | 'EVENING'
  place: PlaceCard | null
  title?: string
  address?: string
  start: string
  end: string
  startLocked: boolean
  durationMinutes: number
  travelMinutes: number
  estCostVnd: number
  userCostVnd?: number
  costPerPerson?: boolean
  note?: string
}

export interface TripPlan {
  request: TripRequest
  hotel: PlaceCard | null
  days: { dayIndex: number; date: string; zone: Area['zone'] | null; title: string; items: ItineraryItem[] }[]
  totals: { lodging: number; meals: number; tickets: number; transport: number; other: number; grand: number }
  budgetVnd: number | null
  warnings: { code: string; params: Record<string, unknown> }[]
  unscheduled: { placeId: number; reason: string }[]
}

/** Body POST /itineraries/recompute và `plan` của POST /itineraries (docs/API.md). */
export interface RecomputeBody {
  request: TripRequest
  days: {
    dayIndex: number
    zone: Area['zone'] | null
    items: {
      type: ItineraryItem['type']
      slot: ItineraryItem['slot']
      placeId?: number
      /** Bỏ trống = BE tự xếp giờ (mục mới / vừa chuyển chỗ) */
      start?: string
      startLocked: boolean
      /** Bỏ trống = BE dùng thời lượng mặc định của địa điểm */
      durationMinutes?: number
      title?: string
      address?: string
      userCostVnd?: number
      costPerPerson?: boolean
      note?: string
    }[]
  }[]
}

/** Lộ trình đã lưu (API.md: Itinerary extends TripPlan). */
export interface Itinerary extends TripPlan {
  id: number
  title: string
  mode: TripRequest['mode']
  version: number
  shareToken: string | null
  createdAt: string
  updatedAt: string
  narrative: string | null
}

export interface ItinerarySummary {
  id: number
  title: string
  mode: TripRequest['mode']
  startDate: string
  days: number
  grand: number
  coverImageUrl: string | null
  shared: boolean
  updatedAt: string
}
