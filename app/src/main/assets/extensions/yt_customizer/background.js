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
  hidePopupsAndShopping: true,
  returnYoutubeDislikeEnabled: false,
  debugOverlayEnabled: false,
  preferredQuality: "auto",
  preferredShortsQuality: "auto",
  defaultPlaybackSpeed: 1.0,
  loopSingleVideo: false,
  sponsorBlockEnabled: true,
  sponsorBlockCategories: ["sponsor", "selfpromo", "interaction", "intro", "outro"],
  showEndScreenCards: true,
  backgroundPlayEnabled: true,
  showAdVideos: false,
  showAdWaitBadge: true,
  hasAppUpdate: false
};

const sponsorCache = new Map();
const endscreenCache = new Map();
const dislikeCache = new Map();
const SPONSOR_CATEGORIES = encodeURIComponent(
  JSON.stringify(["sponsor", "selfpromo", "interaction", "intro", "outro"])
);

function extractJsonObjectAt(source, startIndex) {
  if (!source || startIndex < 0 || source[startIndex] !== "{") return null;
  let depth = 0;
  let inString = false;
  let escaped = false;
  for (let i = startIndex; i < source.length; i++) {
    const ch = source[i];
    if (inString) {
      if (escaped) {
        escaped = false;
      } else if (ch === "\\") {
        escaped = true;
      } else if (ch === '"') {
        inString = false;
      }
      continue;
    }
    if (ch === '"') {
      inString = true;
    } else if (ch === "{") {
      depth++;
    } else if (ch === "}") {
      depth--;
      if (depth === 0) {
        return source.slice(startIndex, i + 1);
      }
    }
  }
  return null;
}

function readYouTubeText(obj) {
  if (!obj || typeof obj !== "object") return "";
  if (typeof obj.simpleText === "string") return obj.simpleText;
  if (Array.isArray(obj.runs)) {
    return obj.runs.map((r) => (r && typeof r.text === "string" ? r.text : "")).join("");
  }
  return "";
}

function resolveEndScreenUrl(endpoint) {
  if (!endpoint || typeof endpoint !== "object") return "";
  if (endpoint.watchEndpoint && endpoint.watchEndpoint.videoId) {
    let url = "/watch?v=" + encodeURIComponent(endpoint.watchEndpoint.videoId);
    if (endpoint.watchEndpoint.playlistId) {
      url += "&list=" + encodeURIComponent(endpoint.watchEndpoint.playlistId);
    }
    return url;
  }
  const webUrl =
    endpoint.commandMetadata &&
    endpoint.commandMetadata.webCommandMetadata &&
    endpoint.commandMetadata.webCommandMetadata.url;
  if (typeof webUrl === "string" && webUrl) {
    return webUrl;
  }
  if (endpoint.browseEndpoint) {
    if (typeof endpoint.browseEndpoint.canonicalBaseUrl === "string" && endpoint.browseEndpoint.canonicalBaseUrl) {
      return endpoint.browseEndpoint.canonicalBaseUrl;
    }
    if (typeof endpoint.browseEndpoint.browseId === "string" && endpoint.browseEndpoint.browseId) {
      return "/channel/" + encodeURIComponent(endpoint.browseEndpoint.browseId);
    }
  }
  if (endpoint.urlEndpoint && typeof endpoint.urlEndpoint.url === "string") {
    return endpoint.urlEndpoint.url;
  }
  return "";
}

function pickBestThumbnail(imageObj) {
  const list = imageObj && Array.isArray(imageObj.thumbnails) ? imageObj.thumbnails : [];
  if (list.length === 0) return "";
  const preferred = list.find((t) => t && Number(t.width) >= 240 && typeof t.url === "string" && t.url);
  if (preferred) return preferred.url;
  const last = list[list.length - 1];
  return last && typeof last.url === "string" ? last.url : "";
}

function parseInfoCardsFromHtml(html) {
  const marker = '"cards":{"cardCollectionRenderer":';
  const markerIdx = html.indexOf(marker);
  if (markerIdx === -1) return [];
  const objStart = markerIdx + '"cards":'.length;
  const rawJson = extractJsonObjectAt(html, objStart);
  if (!rawJson) return [];
  try {
    const parsed = JSON.parse(rawJson);
    const renderer = parsed && parsed.cardCollectionRenderer;
    const rawCards = renderer && Array.isArray(renderer.cards) ? renderer.cards : [];
    const cards = [];
    for (let i = 0; i < rawCards.length; i++) {
      const cr = rawCards[i] && rawCards[i].cardRenderer;
      if (!cr) continue;
      const teaserRenderer = cr.teaser && cr.teaser.simpleCardTeaserRenderer;
      const teaserMsg = readYouTubeText(teaserRenderer && teaserRenderer.message);
      const content = cr.content && typeof cr.content === "object" ? cr.content : null;
      let item = null;
      if (content) {
        item =
          content.videoInfoCardContentRenderer ||
          content.playlistInfoCardContentRenderer ||
          content.channelInfoCardContentRenderer ||
          content.linkInfoCardContentRenderer ||
          content.collaboratorInfoCardContentRenderer ||
          null;
        if (!item) {
          const firstVal = Object.values(content).find((v) => v && typeof v === "object");
          if (firstVal) item = firstVal;
        }
      }
      const itemTitle = item
        ? readYouTubeText(item.videoTitle || item.playlistTitle || item.channelName || item.title)
        : "";
      const label = teaserMsg || itemTitle;
      const targetUrl =
        resolveEndScreenUrl(item && (item.action || item.navigationEndpoint || item.endpoint || item.command)) ||
        resolveEndScreenUrl(teaserRenderer && teaserRenderer.onTapCommand);
      if (!label || !targetUrl) continue;

      const ranges = Array.isArray(cr.cueRanges) ? cr.cueRanges : [];
      for (let r = 0; r < ranges.length; r++) {
        const range = ranges[r];
        if (!range) continue;
        const startSec = Number(range.startCardActiveMs) / 1000;
        const teaserDur = Number(range.teaserDurationMs) / 1000;
        const rawEndSec = Number(range.endCardActiveMs) / 1000;
        if (!isFinite(startSec) || startSec < 0) continue;
        const duration = isFinite(teaserDur) && teaserDur > 1 ? Math.min(teaserDur, 12) : 6;
        const endSec =
          isFinite(rawEndSec) && rawEndSec > startSec
            ? Math.min(rawEndSec, startSec + duration)
            : startSec + duration;
        cards.push({
          id: "card-" + i + "-" + r + "-" + Math.round(startSec),
          startSec,
          endSec,
          label,
          url: targetUrl
        });
      }
    }
    return cards;
  } catch (_) {
    return [];
  }
}

async function fetchEndScreenElements(videoId) {
  if (!videoId || typeof videoId !== "string") return { elements: [], cards: [] };
  if (endscreenCache.has(videoId)) return endscreenCache.get(videoId);
  try {
    const url = "https://www.youtube.com/watch?v=" + encodeURIComponent(videoId) + "&app=desktop";
    const resp = await fetch(url, {
      method: "GET",
      credentials: "omit",
      cache: "no-store"
    });
    if (!resp.ok) {
      const empty = { elements: [], cards: [] };
      endscreenCache.set(videoId, empty);
      return empty;
    }
    const html = await resp.text();
    const cards = parseInfoCardsFromHtml(html);
    const elements = [];
    const marker = '"endscreen":{"endscreenRenderer":';
    const markerIdx = html.indexOf(marker);
    if (markerIdx !== -1) {
      const objStart = markerIdx + '"endscreen":'.length;
      const rawJson = extractJsonObjectAt(html, objStart);
      if (rawJson) {
        const parsed = JSON.parse(rawJson);
        const renderer = parsed && parsed.endscreenRenderer;
        const rawElements = renderer && Array.isArray(renderer.elements) ? renderer.elements : [];
        for (let i = 0; i < rawElements.length; i++) {
          const er = rawElements[i] && rawElements[i].endscreenElementRenderer;
          if (!er) continue;
          const style = String(er.style || "").toUpperCase();
          const left = Number(er.left);
          const top = Number(er.top);
          const width = Number(er.width);
          const aspectRatio = Number(er.aspectRatio) || (style === "CHANNEL" ? 1 : 16 / 9);
          const startSec = Number(er.startMs) / 1000;
          const endSec = Number(er.endMs) / 1000;
          const targetUrl = resolveEndScreenUrl(er.endpoint);
          const thumbnail = pickBestThumbnail(er.image);
          const title = readYouTubeText(er.title);
          if (
            !isFinite(left) ||
            !isFinite(top) ||
            !isFinite(width) ||
            width <= 0 ||
            !isFinite(startSec) ||
            !isFinite(endSec) ||
            endSec <= startSec ||
            !targetUrl
          ) {
            continue;
          }
          elements.push({
            id: String(i) + "-" + style + "-" + Math.round(startSec),
            style,
            left,
            top,
            width,
            aspectRatio,
            startSec,
            endSec,
            title,
            thumbnail,
            url: targetUrl
          });
        }
      }
    }
    const result = { elements, cards };
    if (endscreenCache.size > 40) {
      const firstKey = endscreenCache.keys().next().value;
      endscreenCache.delete(firstKey);
    }
    endscreenCache.set(videoId, result);
    return result;
  } catch (_) {
    return { elements: [], cards: [] };
  }
}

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

async function fetchDislikeCount(videoId) {
  if (!videoId || typeof videoId !== "string") return null;
  if (dislikeCache.has(videoId)) return dislikeCache.get(videoId);
  try {
    const url = "https://returnyoutubedislikeapi.com/votes?videoId=" + encodeURIComponent(videoId);
    const resp = await fetch(url, { method: "GET", credentials: "omit", cache: "no-store" });
    if (!resp.ok) return null;
    const data = await resp.json();
    const dislikes = typeof data.dislikes === "number" && isFinite(data.dislikes) ? Math.max(0, Math.round(data.dislikes)) : null;
    if (dislikes !== null) {
      if (dislikeCache.size > 80) {
        const firstKey = dislikeCache.keys().next().value;
        dislikeCache.delete(firstKey);
      }
      dislikeCache.set(videoId, dislikes);
    }
    return dislikes;
  } catch (_) {
    return null;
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

    const sendFallback = (excludeId) => {
      const remaining = typeof excludeId === "number" ? tabs.filter((t) => t.id !== excludeId) : tabs;
      const videoTab = remaining.find((t) => t.url && (t.url.includes("/watch") || t.url.includes("/shorts/")));
      if (videoTab && typeof videoTab.id === "number") {
        browser.tabs.sendMessage(videoTab.id, payload).catch(() => {});
        return;
      }
      const activeTab = remaining.find((t) => t.active) || remaining[0];
      if (activeTab && typeof activeTab.id === "number") {
        browser.tabs.sendMessage(activeTab.id, payload).catch(() => {});
      }
    };

    // Prefer exact targetUrl match first, with automatic fallback if tab closed/navigated
    if (targetUrl) {
      const exact = tabs.find((t) => t.url === targetUrl);
      if (exact && typeof exact.id === "number") {
        browser.tabs.sendMessage(exact.id, payload).catch(() => sendFallback(exact.id));
        return;
      }
    }

    sendFallback(null);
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
      // Deliver play/pause/seek/next/prev to the exact target tab first, with fallback to watch/shorts tabs
      browser.tabs.query({ url: "*://*.youtube.com/*" }).then((tabs) => {
        const list = tabs || [];
        if (list.length === 0) return;

        const deliverToFallbackTabs = (excludeId) => {
          const candidates = typeof excludeId === "number" ? list.filter((t) => t.id !== excludeId) : list;
          const videoTabs = candidates.filter((t) => t.url && (t.url.includes("/watch") || t.url.includes("/shorts/")));
          const targets = videoTabs.length > 0 ? videoTabs : candidates;
          for (const tab of targets) {
            if (typeof tab.id === "number") {
              browser.tabs.sendMessage(tab.id, message).catch(() => {});
            }
          }
        };

        const targetUrl = message.targetUrl || null;
        const exact = targetUrl ? list.find((t) => t.url === targetUrl) : null;
        if (exact && typeof exact.id === "number") {
          browser.tabs.sendMessage(exact.id, message).catch(() => deliverToFallbackTabs(exact.id));
          return;
        }
        deliverToFallbackTabs(null);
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

  if (message.type === "FETCH_ENDSCREEN" && message.videoId) {
    fetchEndScreenElements(message.videoId)
      .then((res) => sendResponse(res))
      .catch(() => sendResponse({ elements: [], cards: [] }));
    return true;
  }

  if (message.type === "FETCH_DISLIKES" && message.videoId) {
    fetchDislikeCount(message.videoId)
      .then((dislikes) => sendResponse({ dislikes }))
      .catch(() => sendResponse({ dislikes: null }));
    return true;
  }

  if (
    message.type === "VIDEO_STATE" ||
    message.type === "REQUEST_MINI_PLAYER" ||
    message.type === "SHARE_CONTENT" ||
    message.type === "OPEN_SETTINGS" ||
    message.type === "DEBUG_EVENT" ||
    message.type === "DEBUG_STATS"
  ) {
    if (!nativePort) {
      connectNative();
    }
    if (nativePort) {
      try {
        nativePort.postMessage(message);
      } catch (_) {
        nativePort = null;
        connectNative();
      }
    }
    return false;
  }

  return false;
});

connectNative();
