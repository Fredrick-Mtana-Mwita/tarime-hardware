import { describe, expect, it } from 'vitest'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { AddressText } from './AddressText'
import { mapLocation } from './mapLocation'

const html = (value: string) => renderToStaticMarkup(createElement(AddressText, { value }))

describe('AddressText', () => {
  it('keeps lines and turns only well-formed GPS lines into a maps link', () => {
    const out = html('Area: Nyamisangura\nPlot 12\nGPS: -1.34917,34.36731 https://maps.google.com/?q=-1.34917,34.36731')
    expect(out).toContain('<span>Area: Nyamisangura</span><span>Plot 12</span>')
    expect(out).toContain('href="https://maps.google.com/?q=-1.34917,34.36731"')
    expect(html('GPS: javascript:alert(1)')).not.toContain('href')
  })
  it('offers a Show the map button but does not load the map until it is pressed', () => {
    const out = html('Plot 12\nGPS: -1.34917,34.36731')
    expect(out).toContain('Show the map')
    expect(out).toContain('aria-expanded="false"')
    expect(out).not.toContain('<iframe')
  })
  it('offers no map button when there is no usable location', () => {
    expect(html('Plot 12, blue gate')).not.toContain('button')
    expect(html('GPS: 99.00000,34.00000')).not.toContain('Show the map')
  })
  it('uses translated words when given them', () => {
    const out = renderToStaticMarkup(createElement(AddressText, { value: 'GPS: -1.34917,34.36731', labels: { open: 'Fungua mahali kwenye ramani', show: 'Onyesha ramani', hide: 'Ficha ramani', map: 'Mahali pa kupeleka' } }))
    expect(out).toContain('Fungua mahali kwenye ramani')
    expect(out).toContain('Onyesha ramani')
  })
})

describe('mapLocation', () => {
  it('builds the link and the embedded-map address from the numbers only', () => {
    expect(mapLocation('Area: X\nGPS: -1.34917,34.36731 https://evil.example/x')).toEqual({
      lat: '-1.34917', lng: '34.36731',
      link: 'https://maps.google.com/?q=-1.34917,34.36731',
      embed: 'https://maps.google.com/maps?q=-1.34917,34.36731&z=17&output=embed',
    })
  })
  it('ignores anything that is not a plain GPS line, and impossible coordinates', () => {
    expect(mapLocation('')).toBeNull()
    expect(mapLocation('Landmark: GPS: -1.3,34.3')).toBeNull()
    expect(mapLocation('GPS: <script>,34.00000')).toBeNull()
    expect(mapLocation('GPS: 91.00000,34.00000')).toBeNull()
    expect(mapLocation('GPS: -1.00000,181.00000')).toBeNull()
  })
  it('takes the first GPS line only', () => {
    expect(mapLocation('GPS: -1.10000,34.10000\nGPS: -2.00000,35.00000')?.lat).toBe('-1.10000')
  })
})
