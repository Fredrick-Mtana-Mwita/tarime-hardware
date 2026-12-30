const GPS_LINE = /^GPS: (-?\d{1,2}\.\d{1,6}),(-?\d{1,3}\.\d{1,6})\b/

export const gpsLine = GPS_LINE

export type MapLocation = { lat: string; lng: string; link: string; embed: string }

/**
 * Finds the "GPS: lat,lng" line of an address and builds the Google Maps link and embedded-map address from its
 * numbers only, so text typed by a customer can never become an arbitrary link or page address. Returns null when
 * there is no well-formed line or the numbers are not real coordinates.
 */
export function mapLocation(value: string): MapLocation | null {
  for (const line of value.split('\n')) {
    const match = GPS_LINE.exec(line)
    if (!match) continue
    const [, lat, lng] = match
    if (Math.abs(Number(lat)) > 90 || Math.abs(Number(lng)) > 180) return null
    return { lat, lng, link: `https://maps.google.com/?q=${lat},${lng}`, embed: `https://maps.google.com/maps?q=${lat},${lng}&z=17&output=embed` }
  }
  return null
}
