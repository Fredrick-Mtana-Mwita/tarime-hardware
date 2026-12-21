import { describe, expect, it } from 'vitest'
import { TARIME_CENTER, inMara, isValidPoint, roundPoint } from './mapPoint'

describe('map points', () => {
  it('rounds to five decimals, the precision written into the address', () => {
    expect(roundPoint({ lat: -1.3400049999, lng: 34.36669999 })).toEqual({ lat: -1.34, lng: 34.3667 })
  })
  it('treats Tarime, Musoma and Mugumu as inside Mara and Dar es Salaam as outside', () => {
    expect(inMara(TARIME_CENTER)).toBe(true)
    expect(inMara({ lat: -1.5, lng: 33.8 })).toBe(true)
    expect(inMara({ lat: -2.07, lng: 34.6 })).toBe(true)
    expect(inMara({ lat: -6.8, lng: 39.28 })).toBe(false)
  })
  it('rejects impossible coordinates', () => {
    expect(isValidPoint({ lat: 91, lng: 0 })).toBe(false)
    expect(isValidPoint({ lat: 0, lng: Number.NaN })).toBe(false)
    expect(isValidPoint({ lat: -1.34, lng: 34.37 })).toBe(true)
  })
})
