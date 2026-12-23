/** Where the delivery map opens: Tarime town. */
export const TARIME_CENTER = { lat: -1.34, lng: 34.3667 }

/**
 * A generous box around Mara region. A point outside it is still accepted (a customer may be ordering for a
 * relative elsewhere), but the form says the shop will confirm whether it can deliver there.
 */
const MARA_BOX = { south: -2.8, north: -0.9, west: 33.3, east: 35.2 }

export type Point = { lat: number; lng: number }

/** Five decimals is about one metre, and matches how the address text is written. */
export function roundPoint(point: Point): Point {
  return { lat: Number(point.lat.toFixed(5)), lng: Number(point.lng.toFixed(5)) }
}

export function isValidPoint(point: Point): boolean {
  return Number.isFinite(point.lat) && Number.isFinite(point.lng) && Math.abs(point.lat) <= 90 && Math.abs(point.lng) <= 180
}

export function inMara(point: Point): boolean {
  return point.lat >= MARA_BOX.south && point.lat <= MARA_BOX.north && point.lng >= MARA_BOX.west && point.lng <= MARA_BOX.east
}
