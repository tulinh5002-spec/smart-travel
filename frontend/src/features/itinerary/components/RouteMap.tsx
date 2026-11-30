import { useEffect, useRef } from 'react'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import type { RoutePoint } from '@/features/itinerary/itinerary'

/**
 * Bản đồ tuyến trong ngày (PRD US4.2): các điểm đánh số theo thứ tự, nối bằng đường thẳng (không phải đường đi thật —
 * engine tính quãng đường bằng haversine × 1,3). Nền OpenStreetMap. Tải lười cùng Leaflet để không nặng các trang khác.
 */
export default function RouteMap({ points, label, hotelLabel }: { points: RoutePoint[]; label: string; hotelLabel: string }) {
  const el = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!el.current || points.length === 0) return
    const map = L.map(el.current, { scrollWheelZoom: false, attributionControl: true })
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>',
    }).addTo(map)
    const latlngs = points.map((p) => L.latLng(p.lat, p.lng))
    if (latlngs.length > 1) {
      L.polyline(latlngs, { color: '#007da4', weight: 4, opacity: 0.85, dashArray: '6 8' }).addTo(map)
    }
    for (const p of points) {
      const hotel = p.order === 0
      const text = hotel ? 'H' : String(p.order)
      L.marker([p.lat, p.lng], {
        title: hotel ? `${hotelLabel}: ${p.label}` : `${p.order}. ${p.label}`,
        alt: p.label,
        icon: L.divIcon({
          className: '',
          html: `<span style="display:grid;place-items:center;width:28px;height:28px;border-radius:9999px;border:2px solid #fff;`
            + `background:${hotel ? '#091f3b' : '#fa8927'};color:#fff;font:700 12px/1 'Be Vietnam Pro',sans-serif;`
            + `box-shadow:0 4px 10px rgb(11 34 62 / .25)">${text}</span>`,
          iconSize: [28, 28],
          iconAnchor: [14, 14],
        }),
      }).addTo(map)
    }
    if (latlngs.length === 1) map.setView(latlngs[0], 14)
    else map.fitBounds(L.latLngBounds(latlngs), { padding: [32, 32], maxZoom: 15 })
    return () => {
      map.remove()
    }
  }, [points, hotelLabel])

  return <div ref={el} role="region" aria-label={label} className="size-full" />
}
