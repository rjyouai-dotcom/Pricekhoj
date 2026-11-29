

import express from "express";
import dotenv from "dotenv";

dotenv.config();

const app = express();
app.use(express.json({ limit: "20kb" }));
app.use(express.static("public"));

const API_BASE = "https://api.quickcommerceapi.com";
const API_KEY = process.env.QUICKCOMMERCE_API_KEY;
const PORT = process.env.PORT || 3000;

const CORE_PLATFORMS = ["BlinkIt", "Zepto", "Swiggy", "BigBasket"];
const PINCODE_PLATFORMS = ["JioMart", "Minutes"];

const PLATFORM_NAMES = {
  BlinkIt: "Blinkit",
  Zepto: "Zepto",
  Swiggy: "Instamart",
  BigBasket: "BigBasket",
  JioMart: "JioMart",
  Minutes: "Flipkart Minutes"
};

function validPincode(value) {
  return /^[1-9][0-9]{5}$/.test(String(value || "").trim());
}

function validCoordinates(lat, lon) {
  const latitude = Number(lat);
  const longitude = Number(lon);

  return (
    Number.isFinite(latitude) &&
    Number.isFinite(longitude) &&
    latitude >= -90 &&
    latitude <= 90 &&
    longitude >= -180 &&
    longitude <= 180
  );
}

async function qcGet(path, params) {
  if (!API_KEY) {
    const error = new Error(
      "API key missing. Configure QUICKCOMMERCE_API_KEY in your hosting environment."
    );
    error.status = 503;
    throw error;
  }

  const url = new URL(API_BASE + path);

  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== "") {
      url.searchParams.set(key, String(value));
    }
  }

  const controller = new AbortController();
  const timeout = setTimeout(() => controller.abort(), 20000);

  try {
    const response = await fetch(url, {
      method: "GET",
      headers: {
        "X-API-Key": API_KEY,
        "Accept": "application/json"
      },
      signal: controller.signal
    });

    const data = await response.json().catch(() => ({}));

    if (!response.ok || data.status === "error") {
      const error = new Error(
        data.message ||
        data.error ||
        `QuickCommerce API returned ${response.status}`
      );

      error.status = response.status;
      throw error;
    }

    return data;
  } catch (error) {
    if (error.name === "AbortError") {
      const timeoutError = new Error("QuickCommerce API request timed out. Please try again.");
      timeoutError.status = 504;
      throw timeoutError;
    }

    throw error;
  } finally {
    clearTimeout(timeout);
  }
}

function getPlatforms(pincode) {
  return validPincode(pincode)
    ? [...CORE_PLATFORMS, ...PINCODE_PLATFORMS]
    : [...CORE_PLATFORMS];
}

app.get("/api/health", (_req, res) => {
  res.json({
    ok: true,
    keyConfigured: Boolean(API_KEY),
    message: API_KEY ? "PriceKhoj backend ready" : "API key is not configured"
  });
});

// Check delivery availability at the user's GPS location.
app.post("/api/availability", async (req, res) => {
  try {
    const { lat, lon } = req.body || {};
    const pincode = String(req.body?.pincode || "").trim();

    if (!validCoordinates(lat, lon)) {
      return res.status(400).json({
        error: "Valid GPS latitude and longitude are required."
      });
    }

    if (pincode && !validPincode(pincode)) {
      return res.status(400).json({
        error: "Please enter a valid 6-digit Indian PIN code."
      });
    }

    const platforms = getPlatforms(pincode);

    const data = await qcGet("/v1/groupeta", {
      lat,
      lon,
      platforms: platforms.join(","),
      pincode: pincode || undefined
    });

    const results = data?.data?.results || [];

    const available = results
      .filter(item => item.open === true)
      .map(item => ({
        apiName: item.platform,
        name: PLATFORM_NAMES[item.platform] || item.platform,
        eta: item.eta || null,
        storeId: item.store_id || null,
        open: true
      }));

    res.json({
      location: {
        lat: Number(lat),
        lon: Number(lon),
        pincode: pincode || null
      },
      available,
      failedPlatforms: data?.data?.failed_platforms || [],
      checkedPlatforms: platforms.length,
      checkedPlatformNames: platforms.map(
        platform => PLATFORM_NAMES[platform] || platform
      ),
      creditsRemaining: data.credits_remaining ?? null
    });

  } catch (error) {
    console.error("Availability error:", error.message);

    res.status(error.status || 502).json({
      error: error.message || "Availability check failed."
    });
  }
});

// Search products only on platforms confirmed open at this location.
app.post("/api/search", async (req, res) => {
  try {
    const { q, lat, lon, platforms } = req.body || {};
    const pincode = String(req.body?.pincode || "").trim();

    if (!q || !String(q).trim()) {
      return res.status(400).json({
        error: "Please enter a product name."
      });
    }

    if (!validCoordinates(lat, lon)) {
      return res.status(400).json({
        error: "Valid GPS location is required."
      });
    }

    if (pincode && !validPincode(pincode)) {
      return res.status(400).json({
        error: "Please enter a valid 6-digit PIN code."
      });
    }

    const allowedPlatforms = getPlatforms(pincode);

    const selectedPlatforms = (
      Array.isArray(platforms) ? platforms : []
    ).filter(platform => allowedPlatforms.includes(platform));

    if (!selectedPlatforms.length) {
      return res.status(400).json({
        error: "No verified available platforms. Please check your location again."
      });
    }

    const data = await qcGet("/v1/groupsearch", {
      q: String(q).trim(),
      lat,
      lon,
      platforms: selectedPlatforms.join(","),
      pincode: pincode || undefined
    });

    const results = data?.data?.results || {};
    const products = [];

    for (const [platform, items] of Object.entries(results)) {
      if (!selectedPlatforms.includes(platform)) continue;

      if (!Array.isArray(items)) continue;

      for (const item of items) {
        if (item.available === false) continue;

        const rawPrice = item.offer_price ?? item.price ?? item.mrp;
        const price = Number(rawPrice);

        if (!Number.isFinite(price) || price <= 0) continue;

        const image = Array.isArray(item.images)
          ? item.images[0]
          : null;

        products.push({
          platform: PLATFORM_NAMES[platform] || platform,
          apiPlatform: platform,
          name: item.name || "Product",
          brand: item.brand || "",
          quantity: item.quantity || "",
          price,
          mrp: Number(item.mrp) || 0,
          available: true,
          eta: item.platform?.sla || null,
          image,
          deeplink: item.deeplink || null,
          itemId: item.id || item.item_id || null,
          currency: item.currency || "INR"
        });
      }
    }

    products.sort((a, b) => a.price - b.price);

    res.json({
      query: String(q).trim(),
      products,
      failedPlatforms: data?.data?.failed_platforms || [],
      creditsRemaining: data.credits_remaining ?? null,
      note: "Prices are API results at the time of this request. Delivery and handling charges may differ at checkout."
    });

  } catch (error) {
    console.error("Product search error:", error.message);

    res.status(error.status || 502).json({
      error: error.message || "Product search failed."
    });
  }
});

app.listen(PORT, () => {
  console.log(`PriceKhoj running on port ${PORT}`);
});
