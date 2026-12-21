# Delivery areas and the delivery map

Customers who choose delivery pick their area from a list for Mara region and can drop a pin on a map. This page explains how it works and how the shop changes it.

## What the customer sees (checkout, delivery)
- **Area or village:** a dropdown grouped as *Tarime town*, *Around Tarime* and *Other Mara towns*, plus **Another area…**, which shows a box to type any area or village.
- **Choose on map:** opens a map centred on Tarime. Tap to drop a pin, or drag the pin to adjust it. **Add my current location** uses the phone's GPS instead. Either way the location can be removed.
- A location far outside Mara shows a note that the shop will say whether it can deliver there. It does not block the order.
- The header's **Deliver to** box suggests the same areas as the customer types.
- If the map cannot load (for example, no signal), the form says so and the area, landmark and house fields still work.

## What staff and drivers see
The chosen location is written into the order's address as a line `GPS: -1.34000,34.36670 https://maps.google.com/?q=...`. Staff order pages show it as **Open location in maps**, which opens Google Maps with the pin. This is a plain link and needs no Google account, key or card. No backend change was needed.

## Changing the area list
Edit `deliveryAreas.groups` in `frontend/src/shared/shopSettings.ts`, then rebuild and redeploy. Add or remove names, or add a new group. If you add a group label, also add its Swahili translation in `frontend/src/shared/i18n/sw.ts`.

**The shop should review the starting list.** The eight Tarime town names were already in the project; *Sirari*, *Nyamongo* and the other Mara towns were added as common examples and have not been confirmed by the shop. Coverage and the delivery fee are still agreed by the shop before an order is confirmed.

## Why OpenStreetMap and not Google Maps
Google's map and place-search services need a Google Cloud account with a billing card, which the project's no-card rule does not allow. The map uses **OpenStreetMap** through the free **Leaflet** library:
- The map code is loaded only when a customer opens the map (about 150 kB), so it does not slow the rest of the site.
- OpenStreetMap's public tile server is meant for light use and requires the visible credit that the map already shows. If the shop grows to heavy traffic, switch the tile address in `MapPicker.tsx` to a free-tier tile provider with its own terms, or a paid one with the Owner's approval.
- Opening the map sends the customer's browser (and so their IP address) to OpenStreetMap's servers to fetch map pictures. The chosen coordinates are not sent to OpenStreetMap; they go only to the shop with the order.
- Searching a street name or business on the map (a "place search") is not included. A free option exists (Nominatim) but has strict usage limits; add it only after the shop confirms it wants it.

## Files
`frontend/src/features/orders/AddressFields.tsx` (form), `MapPicker.tsx` (map), `frontend/src/shared/mapPoint.ts` (helpers and the Mara region box), `frontend/src/shared/shopSettings.ts` (area list), `frontend/src/features/staff/AddressText.tsx` (staff map link).

## Checks
- `frontend`: `npm run lint`, `npm test` (includes `mapPoint.test.ts`), `npm run build`.
- The map form was also checked in a real browser at desktop and phone sizes: area groups, picking and typing an area, map opening with tiles, tap to place, drag to adjust, remove, phone location, outside-Mara note, hide map, and no page errors.
- The end-to-end test `e2e/orders.spec.ts` was updated for the new address fields. It needs the backend running and has not been re-run.
