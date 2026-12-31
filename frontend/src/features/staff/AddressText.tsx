import { useState } from 'react'
import { gpsLine, mapLocation } from './mapLocation'

/** Words shown by the component. English by default; the customer's order page passes translated text. */
export type AddressLabels = { open: string; show: string; hide: string; map: string }
const ENGLISH: AddressLabels = { open: 'Open location in maps', show: 'Show the map', hide: 'Hide the map', map: 'Delivery location on Google Maps' }

/**
 * Shows a delivery address line by line. A "GPS: lat,lng" line becomes an "Open in maps" link and a "Show the map"
 * button that reveals Google's embedded map for that spot. The map loads only after the button is pressed and uses
 * Google's plain embed, which needs no key or account.
 */
export function AddressText({ value, labels = ENGLISH }: { value: string; labels?: AddressLabels }) {
  const [mapOpen, setMapOpen] = useState(false)
  const place = mapLocation(value)
  return <span className="address-text">{value.split('\n').map((line, index) => {
    const gps = gpsLine.exec(line)
    if (!gps) return <span key={index}>{line}</span>
    return <span key={index}>
      <a className="text-link" href={`https://maps.google.com/?q=${gps[1]},${gps[2]}`} target="_blank" rel="noopener noreferrer">{labels.open} ({gps[1]}, {gps[2]})</a>
      {place && <> <button type="button" className="text-link address-map-toggle" aria-expanded={mapOpen} onClick={() => setMapOpen(open => !open)}>{mapOpen ? labels.hide : labels.show}</button></>}
    </span>
  })}
    {place && mapOpen && <iframe className="address-map" title={labels.map} src={place.embed} loading="lazy" referrerPolicy="no-referrer" sandbox="allow-scripts allow-same-origin allow-popups" />}
  </span>
}
