"use strict";

const NATIVE_APP_ID = "yt_customizer";

let nativePort = null;
let currentSettings = {
  showShortsBottomBar: false,
  showShortsHome: false,
  showShortsSearch: false,
  showShortsChannel: false,
  showShortsSubscriptions: false,
  redirectShortsToWatch: true,
  autoNextShorts: true,
  showPostsHome: false,
  showPostsSubscriptions: false,
  showPostsSearch: false,
  showPostsChannel: true,
  hideComments: false,
  hideAiFeatures: true,
  debugOverlayEnabled: false,
  preferredQuality: "auto",
  preferredShortsQuality: "auto",
  sponsorBlockEnabled: true,
  backgroundPlayEnabled: true,
  showAdVideos: false,
  showAdWaitBadge: true
};

const sponsorCache = new Map();
const SPONSOR_CATEGORIES = encodeURIComponent(
  JSON.stringify(["sponsor", "selfpromo", "interaction", "intro", "outro"])
);

async function fetchSponsorSegments(videoId) {
  if (!videoId || typeof videoId !== "string") return [];
  if (sponsorCache.has(videoId)) return sponsorCache.get(videoId);
  try {
    const url =
      "https://sponsor.ajay.app/api/skipSegments?videoID=" +
      encodeURIComponent(videoId) +
      "&categories=" +
      SPONSOR_CATEGORIES;
    const resp = await fetch(url, { method: "GET", cache: "no-store" });
    if (!resp.ok) {
      sponsorCache.set(videoId, []);
      return [];
    }
    const raw = await resp.json();
    const segments = Array.isArray(raw)
      ? raw
          .filter((item) => item && Array.isArray(item.segment) && item.segment.length >= 2)
          .map((item) => ({
            uuid: String(item.UUID || item.segment[0] + "-" + item.segment[1]),
            category: String(item.category || "sponsor"),
            start: Number(item.segment[0]) || 0,
            end: Number(item.segment[1]) || 0
          }))
          .filter((s) => s.end > s.start + 0.5)
      : [];
    if (sponsorCache.size > 60) {
      const firstKey = sponsorCache.keys().next().value;
      sponsorCache.delete(firstKey);
    }
    sponsorCache.set(videoId, segments);
    return segments;
  } catch (_) {
    return [];
  }
}

browser.storage.local.get("ytb_settings").then((stored) => {
  if (stored && stored.ytb_settings) {
    currentSettings = Object.assign({}, currentSettings, stored.ytb_settings);
  }
}).catch(() => {});

function broadcastToYouTubeTabs(payload) {
  browser.tabs.query({ url: "*://*.youtube.com/*" }).then((tabs) => {
    for (const tab of tabs) {
      if (typeof tab.id === "number") {
        browser.tabs.sendMessage(tab.id, payload).catch(() => {});
      }
    }
  }).catch(() => {});
}

function sendToTargetTab(payload) {
  const targetUrl = payload.targetUrl || null;
  browser.tabs.query({ url: "*://*.youtube.com/*" }).then((tabs) => {
    if (!tabs || tabs.length === 0) return;

    // Prefer exact targetUrl match first, then any watch/shorts tab when multiple GeckoSessions exist
    if (targetUrl) {
      const exact = tabs.find((t) => t.url === targetUrl);
      if (exact && typeof exact.id === "number") {
        browser.tabs.sendMessage(exact.id, payload).catch(() => {});
        return;
      }
    }

    const videoTab = tabs.find((t) => t.url && (t.url.includes("/watch") || t.url.includes("/shorts/")));
    if (videoTab && typeof videoTab.id === "number") {
      browser.tabs.sendMessage(videoTab.id, payload).catch(() => {});
      return;
    }

    const activeTab = tabs.find((t) => t.active) || tabs[0];
    if (activeTab && typeof activeTab.id === "number") {
      browser.tabs.sendMessage(activeTab.id, payload).catch(() => {});
    }
  }).catch(() => {});
}

function connectNative() {
  try {
    nativePort = browser.runtime.connectNative(NATIVE_APP_ID);
  } catch (err) {
    console.error("[yt_customizer] Failed to connectNative:", err);
    setTimeout(connectNative, 2000);
    return;
  }

  nativePort.onMessage.addListener((message) => {
    if (!message || typeof message !== "object") return;

    if (message.type === "UPDATE_SETTINGS" && message.settings) {
      currentSettings = Object.assign({}, currentSettings, message.settings);
      browser.storage.local.set({ ytb_settings: currentSettings }).catch(() => {});
      broadcastToYouTubeTabs({
        type: "SETTINGS_UPDATED",
        settings: currentSettings
      });
    } else if (
      message.type === "SET_VIDEO_ONLY_MODE" ||
      message.type === "SET_BACKGROUND_MODE"
    ) {
      if (!message.enabled || message.type === "SET_BACKGROUND_MODE") {
        broadcastToYouTubeTabs(message);
      } else {
        sendToTargetTab(message);
      }
    } else if (message.type === "MEDIA_COMMAND") {
      // Deliver play/pause/seek/next/prev to the exact target tab first, or watch/shorts tabs as fallback
      browser.tabs.query({ url: "*://*.youtube.com/*" }).then((tabs) => {
        const list = tabs || [];
        const targetUrl = message.targetUrl || null;
        const exact = targetUrl ? list.find((t) => t.url === targetUrl) : null;
        if (exact && typeof exact.id === "number") {
          browser.tabs.sendMessage(exact.id, message).catch(() => {});
          return;
        }
        const videoTabs = list.filter((t) => t.url && (t.url.includes("/watch") || t.url.includes("/shorts/")));
        const targets = videoTabs.length > 0 ? videoTabs : list;
        for (const tab of targets) {
          if (typeof tab.id === "number") {
            browser.tabs.sendMessage(tab.id, message).catch(() => {});
          }
        }
      }).catch(() => {});
    }
  });

  nativePort.onDisconnect.addListener(() => {
    nativePort = null;
    setTimeout(connectNative, 1500);
  });

  try {
    nativePort.postMessage({ type: "READY" });
  } catch (_) {}
}

browser.runtime.onMessage.addListener((message, _sender, sendResponse) => {
  if (!message || typeof message !== "object") return false;

  if (message.type === "GET_SETTINGS") {
    sendResponse({ settings: currentSettings });
    return false;
  }

  if (message.type === "FETCH_SPONSOR_SEGMENTS" && message.videoId) {
    fetchSponsorSegments(message.videoId)
      .then((segments) => sendResponse({ segments }))
      .catch(() => sendResponse({ segments: [] }));
    return true;
  }

  if (
    (message.type === "VIDEO_STATE" ||
      message.type === "REQUEST_MINI_PLAYER" ||
      message.type === "SHARE_CONTENT" ||
      message.type === "OPEN_SETTINGS" ||
      message.type === "DEBUG_EVENT" ||
      message.type === "DEBUG_STATS") &&
    nativePort
  ) {
    try {
      nativePort.postMessage(message);
    } catch (_) {}
    return false;
  }

  return false;
});

connectNative();
