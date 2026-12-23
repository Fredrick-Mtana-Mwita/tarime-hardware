import { useEffect, useRef } from 'react'
import L from 'leaflet'
import 'leaflet/dist/leaflet.css'
import { TARIME_CENTER, roundPoint } from '../../shared/mapPoint'
import type { Point } from '../../shared/mapPoint'

/**
 * A free OpenStreetMap map. Tap or click to drop a pin, or drag the pin to adjust it.
 * Loaded on demand (see AddressFields) so customers who never open the map do not download it.
 */
export default function MapPicker({ value, onPick, label }: { value: Point | null; onPick: (point: Point) => void; label: string }) {
  const element = useRef<HTMLDivElement>(null)
  const map = useRef<L.Map | null>(null)
  const pin = useRef<L.Marker | null>(null)
  const place = useRef<(point: Point) => void>(() => {})
  const own = useRef('')
  const pick = useRef(onPick)
  useEffect(() => { pick.current = onPick }, [onPick])

  useEffect(() => {
    if (!element.current) return
    const start = value ?? TARIME_CENTER
    const instance = L.map(element.current, { center: [start.lat, start.lng], zoom: value ? 16 : 13, scrollWheelZoom: false })
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright" target="_blank" rel="noopener noreferrer">OpenStreetMap</a> contributors',
    }).addTo(instance)
    const icon = L.divIcon({ className: 'map-pin', html: '<span></span>', iconSize: [28, 28], iconAnchor: [14, 28] })
    place.current = point => {
      if (pin.current) { pin.current.setLatLng([point.lat, point.lng]); return }
      const marker = L.marker([point.lat, point.lng], { icon, draggable: true, alt: label }).addTo(instance)
      marker.on('dragend', () => {
        const at = marker.getLatLng(); const point = roundPoint({ lat: at.lat, lng: at.lng })
        own.current = `${point.lat},${point.lng}`; pick.current(point)
      })
      pin.current = marker
    }
    if (value) place.current(value)
    instance.on('click', event => {
      const point = roundPoint({ lat: event.latlng.lat, lng: event.latlng.lng })
      own.current = `${point.lat},${point.lng}`
      place.current(point); pick.current(point)
    })
    map.current = instance
    // Stop any pan or zoom animation first, or Leaflet can throw when the map is removed mid-animation.
    return () => { instance.stop(); instance.remove(); map.current = null; pin.current = null }
    // The map is created once. Later changes to `value` are applied by the effect below.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  useEffect(() => {
    if (!map.current) return
    if (!value) { pin.current?.remove(); pin.current = null; return }
    place.current(value)
    // A tap or drag on the map already shows the pin where the customer put it; only move the view for
    // locations that came from elsewhere, such as the phone's GPS.
    if (own.current === `${value.lat},${value.lng}`) return
    map.current.setView([value.lat, value.lng], Math.max(map.current.getZoom(), 15), { animate: false })
  }, [value])

  return <div ref={element} className="map-picker" role="application" aria-label={label} />
}
