import { Suspense, lazy, useState } from 'react'
import { useT } from '../../shared/i18n'
import { shopSettings } from '../../shared/shopSettings'
import { deliveryArea } from '../../shared/deliveryArea'
import { inMara, roundPoint } from '../../shared/mapPoint'

export type Location = { lat: number; lng: number } | null

/** The map (and its library) loads only when a customer opens it. If it cannot load, the form still works in words. */
const MapPicker = lazy(() => import('./MapPicker').catch(() => ({ default: MapUnavailable })))
function MapUnavailable() {
  const t = useT()
  return <p role="alert" className="form-error">{t('The map could not load. Describe the place in words instead.')}</p>
}

/**
 * Delivery address in parts: area, house/street details, a landmark, and an optional location. The location can
 * come from the phone or from a pin dropped on a free OpenStreetMap map. Mara region areas are offered as a list,
 * and "Another area" lets anyone type theirs.
 */
export function AddressFields({ location, onLocation }: { location: Location; onLocation: (value: Location) => void }) {
  const t = useT()
  const [locating, setLocating] = useState(false)
  const [locationError, setLocationError] = useState('')
  const [mapOpen, setMapOpen] = useState(false)
  const areas = shopSettings.deliveryAreas
  const known = areas.groups.flatMap(group => group.areas as readonly string[])
  const saved = deliveryArea()
  const [area, setArea] = useState(() => known.includes(saved) ? saved : saved ? 'other' : '')
  function locate() {
    if (!('geolocation' in navigator)) { setLocationError('This browser cannot share a location. Describe the place in words instead.'); return }
    setLocating(true); setLocationError('')
    navigator.geolocation.getCurrentPosition(
      position => { onLocation(roundPoint({ lat: position.coords.latitude, lng: position.coords.longitude })); setLocating(false) },
      () => { setLocationError('Location was not shared. Describe the place in words instead.'); setLocating(false) },
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 60000 })
  }
  return <fieldset className="address-fields"><legend>{t('Delivery address')}</legend>
    <div className="checkout-pair">
      <div className="checkout-field">
        <label htmlFor="order-area">{t('Area or village')}</label>
        {areas.confirmed ? <>
          <select id="order-area" name={area === 'other' ? undefined : 'area'} value={area} onChange={event => setArea(event.target.value)} required>
            <option value="" disabled>{t('Choose your area')}</option>
            {areas.groups.map(group => <optgroup key={group.label} label={t(group.label)}>{group.areas.map(a => <option key={a} value={a}>{a}</option>)}</optgroup>)}
            <option value="other">{t('Another area…')}</option>
          </select>
          {area === 'other' && <input aria-label={t('Area or village')} name="area" required minLength={2} maxLength={60} defaultValue={known.includes(saved) ? '' : saved} placeholder={t('Type your area or village')} />}
        </> : <input id="order-area" name="area" required minLength={2} maxLength={60} defaultValue={saved} placeholder={t('e.g. Nyamisangura, Tarime')} />}
      </div>
      <div className="checkout-field">
        <label htmlFor="order-landmark">{t('Nearest landmark')} <span>{t('(optional)')}</span></label>
        <input id="order-landmark" name="landmark" maxLength={80} placeholder={t('e.g. Opposite the market, near the church')} />
      </div>
    </div>
    <label htmlFor="order-address">{t('House, street or plot')}</label>
    <textarea id="order-address" name="address" autoComplete="street-address" required minLength={3} maxLength={250} rows={2} placeholder={t('e.g. Plot 12, blue gate')} />
    <div className="location-row">
      {location && <p className="location-set">{t('Location added')} · {location.lat.toFixed(4)}, {location.lng.toFixed(4)} <button type="button" className="text-link" onClick={() => onLocation(null)}>{t('Remove')}</button></p>}
      <div className="location-actions">
        {!location && <button type="button" className="button secondary" onClick={locate} disabled={locating}>{locating ? t('Getting your location…') : t('Add my current location')}</button>}
        <button type="button" className="button secondary" aria-expanded={mapOpen} aria-controls="delivery-map" onClick={() => setMapOpen(open => !open)}>{mapOpen ? t('Hide map') : t('Choose on map')}</button>
      </div>
      {mapOpen && <div id="delivery-map" className="map-panel">
        <small className="commerce-muted">{t('Tap the map where we should deliver, or drag the pin to adjust it.')}</small>
        <Suspense fallback={<p className="commerce-muted" role="status">{t('Loading map…')}</p>}>
          <MapPicker value={location} onPick={onLocation} label={t('Map of the delivery location')} />
        </Suspense>
      </div>}
      {location && !inMara(location) && <small role="status" className="form-error">{t('This place looks outside Mara region. The shop will tell you whether it can deliver there.')}</small>}
      <small className="commerce-muted">{t('Optional. Helps the driver find you. Your location is shared only with the shop for this order.')}</small>
      {locationError && <small role="alert" className="form-error">{t(locationError)}</small>}
    </div>
    <p className="commerce-muted">{t('The shop will confirm delivery coverage and agree the fee with you before confirmation.')}</p>
  </fieldset>
}
