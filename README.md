# PriceKhoj Live Location starter

This is a real integration scaffold (not a live working deployment yet) for location-aware quick-commerce comparison.

## Included behaviour
1. User taps **Use my location**; browser requests GPS permission.
2. Browser sends lat/lon to the backend.
3. Backend calls QuickCommerceAPI `/v1/groupeta` and lists only platforms with `open: true`.
4. Product search calls `/v1/groupsearch` only for those confirmed available platforms.
5. Results are sorted by offer price; available deeplinks are shown.

## Platform mapping
- BlinkIt -> Blinkit
- Zepto -> Zepto
- Swiggy -> Instamart
- BigBasket -> BigBasket
- JioMart -> JioMart
- Minutes -> Flipkart Minutes

Important: QuickCommerceAPI documentation says ETA endpoint does not support Amazon. Therefore Amazon/Amazon Now is not shown as a verified available service in this build. It can only be added to a separate product-search lane if the provider exposes a reliable location-level delivery/availability signal; do not mark it available based only on a product search.

## Setup
Requires Node.js 18+.

1. Extract this folder.
2. Run `npm install`.
3. Copy `.env.example` to `.env`.
4. Put your API key in `.env` as `QUICKCOMMERCE_API_KEY=...` (never put it in browser code or share it in chat).
5. Run `npm start`.
6. Open `http://localhost:3000`.

For GPS to work on a phone, deploy the app on HTTPS (or use localhost during development). The browser will ask for location permission. The user can deny it; the app must not track location without permission.

## Before public launch
- Deploy backend to a secure HTTPS host and store API key in environment secrets.
- Add reverse geocoding to resolve pincode where required (JioMart and Minutes require pincode according to API docs); this starter accepts an optional pincode but does not guess one.
- Add checkout fee/handling fee data if provider exposes it; product offer price is not necessarily final cart total.
- Validate API coverage and retailer terms, monitor credit consumption, add rate limiting and privacy policy.
- Amazon Now is not verified by ETA endpoint in the referenced API documentation.
