import express from "express";
import dotenv from "dotenv";

dotenv.config();
const app = express();
app.use(express.json());
app.use(express.static("public"));

const API_BASE = "https://api.quickcommerceapi.com";
const API_KEY = process.env.QUICKCOMMERCE_API_KEY;
const PORT = process.env.PORT || 3000;

// API names as documented by QuickCommerceAPI.
// Amazon is intentionally not included in ETA verification: its docs say ETA is unavailable for Amazon.
const ETA_PLATFORMS = ["BlinkIt", "Zepto", "Swiggy", "BigBasket", "JioMart", "Minutes"];
const SEARCH_NAME = {
  BlinkIt: "Blinkit",
  Zepto: "Zepto",
  Swiggy: "Instamart",
  BigBasket: "BigBasket",
  JioMart: "JioMart",
  Minutes: "Flipkart Minutes"
};

async function qcGet(path, params) {
  if (!API_KEY) {
    const err = new Error("Server API key is not configured. Add QUICKCOMMERCE_API_KEY to .env.");
    err.status = 503;
    throw err;
  }
  const url = new URL(API_BASE + path);
  Object.entries(params).forEach(([k,v]) => {
    if (v !== undefined && v !== null && v !== "") url.searchParams.set(k, String(v));
  });
  const res = await fetch(url, { headers: { "X-API-Key": API_KEY } });
  const data = await res.json().catch(() => ({}));
  if (!res.ok || data.status === "error") {
    const err = new Error(data.message || data.error || `QuickCommerce API returned ${res.status}`);
    err.status = res.status;
    throw err;
  }
  return data;
}

app.get("/api/health", (_req,res) => res.json({
  ok: true,
  keyConfigured: Boolean(API_KEY),
  message: API_KEY ? "Backend ready" : "Add API key in server .env"
}));

// Step 1: ask QuickCommerceAPI which delivery services are open at this GPS point.
app.post("/api/availability", async (req,res) => {
  try {
    const { lat, lon, pincode } = req.body || {};
    if (!Number.isFinite(Number(lat)) || !Number.isFinite(Number(lon))) {
      return res.status(400).json({ error: "Valid GPS latitude and longitude are required." });
    }
    const data = await qcGet("/v1/groupeta", {
      lat, lon, platforms: ETA_PLATFORMS.join(","), pincode
    });
    const results = data?.data?.results || [];
    const available = results
      .filter(x => x.open === true)
      .map(x => ({
        apiName: x.platform,
        name: SEARCH_NAME[x.platform] || x.platform,
        eta: x.eta || null,
        storeId: x.store_id || null,
        open: true
      }));
    res.json({
      location: { lat: Number(lat), lon: Number(lon), pincode: pincode || null },
      available,
      failedPlatforms: data?.data?.failed_platforms || [],
      checkedPlatforms: ETA_PLATFORMS.length,
      creditsRemaining: data.credits_remaining ?? null
    });
  } catch (e) {
    res.status(e.status || 502).json({ error: e.message });
  }
});

// Step 2: search only services confirmed open at the current GPS point.
app.post("/api/search", async (req,res) => {
  try {
    const { q, lat, lon, pincode, platforms } = req.body || {};
    if (!q || !String(q).trim()) return res.status(400).json({ error: "Enter a product to search." });
    if (!Number.isFinite(Number(lat)) || !Number.isFinite(Number(lon))) {
      return res.status(400).json({ error: "GPS location is required." });
    }
    const allowed = (Array.isArray(platforms) ? platforms : [])
      .map(p => ETA_PLATFORMS.includes(p) ? p : null).filter(Boolean);
    if (!allowed.length) return res.status(400).json({ error: "No verified available quick-commerce platforms for this location." });

    const data = await qcGet("/v1/groupsearch", {
      q: String(q).trim(), lat, lon, platforms: allowed.join(","), pincode
    });
    const results = data?.data?.results || {};
    const products = [];
    for (const [platform, items] of Object.entries(results)) {
      for (const item of (Array.isArray(items) ? items : [])) {
        if (item.available === false) continue;
        products.push({
          platform: SEARCH_NAME[platform] || platform,
          apiPlatform: platform,
          name: item.name,
          brand: item.brand || "",
          quantity: item.quantity || "",
          price: Number(item.offer_price ?? item.price ?? item.mrp ?? 0),
          mrp: Number(item.mrp ?? 0),
          available: item.available !== false,
          eta: item.platform?.sla || null,
          image: Array.isArray(item.images) ? item.images[0] : null,
          deeplink: item.deeplink || null,
          itemId: item.id || item.item_id || null,
          currency: item.currency || "INR"
        });
      }
    }
    products.sort((a,b) => a.price - b.price);
    res.json({
      query: q,
      products,
      failedPlatforms: data?.data?.failed_platforms || [],
      creditsRemaining: data.credits_remaining ?? null,
      note: "Prices are API results at the time of this request. Retailer checkout may add fees or apply account-specific offers."
    });
  } catch (e) {
    res.status(e.status || 502).json({ error: e.message });
  }
});

app.listen(PORT, () => console.log(`PriceKhoj running on http://localhost:${PORT}`));
