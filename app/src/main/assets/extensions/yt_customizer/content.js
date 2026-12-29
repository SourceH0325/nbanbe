"use strict";

(function () {
  const DEFAULT_SETTINGS = {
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

  let settings = Object.assign({}, DEFAULT_SETTINGS);
  let lastUrl = location.href;
  let lastAppliedVideoId = null;
  let lastAppliedSpeedVideoId = "";
  let userOverrodeSpeedVideoId = "";
  let isApplyingDefaultSpeed = false;
  let domScanScheduled = false;
  let videoOnlyMode = false;
  let backgroundMode = false;
  let allowExplicitPause = false;
  let explicitlyPausedByUser = false;
  let playbackGuardWatchdogTimer = null;
  let transitionAutoResumeCount = 0;
  let lastUserGestureTime = 0;
  let miniTransitionProtectUntil = 0;
  let origMediaPause = null;
  let qualityRetryTimer = null;
  let autonavActive = false;
  let autonavDrawerDismissedKey = "";
  let autonavCheckTimer = null;
  let cachedContentBoxKey = "";
  let cachedContentBox = null;
  let captionApplyTimers = [];

  // ---------------------------------------------------------------------------
  // 0a. Prune adPlacements / playerAds / adSlots from ALL player response paths
  //     (ytInitialPlayerResponse + Response.prototype.json + JSON.parse)
  // ---------------------------------------------------------------------------
  const AD_PRUNE_KEYS = ["adPlacements", "playerAds", "adSlots", "adBreakHeartbeatParams", "adBreakParams"];
  const channelIdByVideoId = Object.create(null);
  const adPrunedVideoIds = new Set();
  let lastAdPrunedAt = 0;

  function markAdPrunedForVideo(videoId) {
    lastAdPrunedAt = performance.now();
    if (videoId && typeof videoId === "string") {
      if (adPrunedVideoIds.size > 60) {
        adPrunedVideoIds.clear();
      }
      adPrunedVideoIds.add(videoId);
    }
  }

  function pruneAdKeysRecursive(node, prunedSet, depth, meta) {
    if (!node || typeof node !== "object" || depth > 3) return;
    const target = node.wrappedJSObject || node;
    if (Array.isArray(target)) {
      const len = Math.min(target.length, 16);
      for (let i = 0; i < len; i++) {
        pruneAdKeysRecursive(target[i], prunedSet, depth + 1, meta);
      }
      return;
    }
    try {
      const vd = target.videoDetails;
      if (vd && typeof vd.videoId === "string" && vd.videoId) {
        if (meta && !meta.videoId) meta.videoId = vd.videoId;
        if (typeof vd.channelId === "string" && vd.channelId) {
          channelIdByVideoId[vd.videoId] = vd.channelId;
        }
      }
    } catch (_) {}
    for (let i = 0; i < AD_PRUNE_KEYS.length; i++) {
      const k = AD_PRUNE_KEYS[i];
      if (k in target && target[k]) {
        try {
          delete target[k];
          prunedSet.add(k);
        } catch (_) {}
      }
    }
    if (target.playerResponse && typeof target.playerResponse === "object") {
      pruneAdKeysRecursive(target.playerResponse, prunedSet, depth + 1, meta);
    }
    if (target.response && typeof target.response === "object") {
      pruneAdKeysRecursive(target.response, prunedSet, depth + 1, meta);
    }
  }

  function prunePlayerResponseAds(obj, source) {
    if (settings.showAdVideos) return;
    if (!obj || typeof obj !== "object") return;
    try {
      const prunedSet = new Set();
      const meta = { videoId: "" };
      pruneAdKeysRecursive(obj, prunedSet, 0, meta);
      if (prunedSet.size > 0) {
        markAdPrunedForVideo(meta.videoId || extractVideoId() || "");
        sendDebugEvent(
          "STAGE",
          "AD_PRUNE",
          "광고 슬롯 제거 [" + (source || "page") + "] (" + Array.from(prunedSet).join(", ") + ")",
          "",
          false
        );
      }
    } catch (_) {}
  }

  function installInitialPlayerAdPruner() {
    try {
      if (typeof exportFunction !== "function" || !window.wrappedJSObject) return;
      const pageWin = window.wrappedJSObject;

      // 1. Initial full-page load ytInitialPlayerResponse
      let storedResp = pageWin.ytInitialPlayerResponse;
      if (storedResp) {
        prunePlayerResponseAds(storedResp, "initial");
      }
      const getter = exportFunction(function () {
        return storedResp;
      }, window);
      const setter = exportFunction(function (val) {
        prunePlayerResponseAds(val, "initial");
        storedResp = val;
      }, window);
      Object.defineProperty(pageWin, "ytInitialPlayerResponse", {
        configurable: true,
        get: getter,
        set: setter
      });

      // 2. SPA fetch() Response.prototype.json() for /youtubei/v1/player, get_watch, pbj=1
      const respProto = pageWin.Response && pageWin.Response.prototype;
      if (respProto && typeof respProto.json === "function") {
        const origRespJson = respProto.json;
        const onJsonResolved = exportFunction(function (data) {
          prunePlayerResponseAds(data, "fetch.json");
          return data;
        }, window);
        const wrappedRespJson = exportFunction(function () {
          const url = typeof this.url === "string" ? this.url : "";
          const promise = origRespJson.call(this);
          if (
            url &&
            (url.indexOf("/youtubei/v1/player") !== -1 ||
              url.indexOf("/youtubei/v1/get_watch") !== -1 ||
              url.indexOf("pbj=1") !== -1)
          ) {
            try {
              return promise.then(onJsonResolved);
            } catch (_) {
              return promise;
            }
          }
          return promise;
        }, window);
        Object.defineProperty(respProto, "json", {
          configurable: true,
          writable: true,
          value: wrappedRespJson
        });
      }

      // 3. Streamed /youtubei/v1/get_watch chunks & XHR parsed via JSON.parse()
      const pageJson = pageWin.JSON;
      if (pageJson && typeof pageJson.parse === "function") {
        const origJsonParse = pageJson.parse;
        const wrappedJsonParse = exportFunction(function (text, reviver) {
          const parsed =
            reviver === undefined
              ? origJsonParse.call(this, text)
              : origJsonParse.call(this, text, reviver);
          if (
            !settings.showAdVideos &&
            typeof text === "string" &&
            text.length > 400 &&
            (text.indexOf('"adPlacements"') !== -1 ||
              text.indexOf('"playerAds"') !== -1 ||
              text.indexOf('"adSlots"') !== -1)
          ) {
            prunePlayerResponseAds(parsed, "JSON.parse");
          }
          return parsed;
        }, window);
        Object.defineProperty(pageJson, "parse", {
          configurable: true,
          writable: true,
          value: wrappedJsonParse
        });
      }
    } catch (_) {}
  }

  // ---------------------------------------------------------------------------
  // 0. Smart Auto-Pause Guard for PiP & Mini Player
  //    Blocks ONLY YouTube's automatic JS pause() while in videoOnlyMode;
  //    ALWAYS allows pause in normal mode, on user gesture, or via native Pause!
  // ---------------------------------------------------------------------------
  function installMediaPauseGuard() {
    const markUserGesture = (event) => {
      if (!event || !event.isTrusted) return;
      lastUserGestureTime = Date.now();
    };
    window.addEventListener("pointerdown", markUserGesture, true);
    window.addEventListener("pointerup", markUserGesture, true);
    window.addEventListener("touchstart", markUserGesture, true);
    window.addEventListener("touchend", markUserGesture, true);
    window.addEventListener("click", markUserGesture, true);
    window.addEventListener("keydown", markUserGesture, true);

    try {
      if (typeof exportFunction === "function" && window.wrappedJSObject) {
        const mediaProto =
          window.wrappedJSObject.HTMLMediaElement &&
          window.wrappedJSObject.HTMLMediaElement.prototype;
        if (mediaProto && typeof mediaProto.pause === "function") {
          origMediaPause = mediaProto.pause;
          const guardedPause = exportFunction(function () {
            const now = Date.now();
            // During PiP/MiniPlayer/Background transition window, block unsolicited YouTube/focus pause!
            if (now < miniTransitionProtectUntil && !allowExplicitPause) {
              return undefined;
            }
            const protectAutoPause = videoOnlyMode || (backgroundMode && settings.backgroundPlayEnabled);
            // In PiP, Mini Player (web controls hidden), and Background Audio, only explicit native
            // MEDIA_COMMAND("pause") (allowExplicitPause=true) may pause playback.
            if (protectAutoPause && !allowExplicitPause) {
              return undefined;
            }
            return origMediaPause.call(this);
          }, window);
          Object.defineProperty(mediaProto, "pause", {
            configurable: true,
            writable: true,
            value: guardedPause
          });
        }
      }
    } catch (_) {}
  }

  // ---------------------------------------------------------------------------
  // 1. CSP-Proof Page Visibility Bypass via Document.prototype + wrappedJSObject
  // ---------------------------------------------------------------------------
  function installVisibilityBypass() {
    try {
      if (typeof exportFunction === "function" && window.wrappedJSObject) {
        const pageDocProto = window.wrappedJSObject.Document && window.wrappedJSObject.Document.prototype;
        const pageDoc = document.wrappedJSObject;

        const hiddenGetter = exportFunction(function () {
          return false;
        }, window);

        const visStateGetter = exportFunction(function () {
          return "visible";
        }, window);

        const hasFocusFn = exportFunction(function () {
          return true;
        }, window);

        if (pageDocProto) {
          Object.defineProperty(pageDocProto, "hidden", { configurable: true, get: hiddenGetter });
          Object.defineProperty(pageDocProto, "visibilityState", { configurable: true, get: visStateGetter });
          Object.defineProperty(pageDocProto, "webkitHidden", { configurable: true, get: hiddenGetter });
          Object.defineProperty(pageDocProto, "webkitVisibilityState", { configurable: true, get: visStateGetter });
          Object.defineProperty(pageDocProto, "hasFocus", { configurable: true, value: hasFocusFn });
        }
        if (pageDoc) {
          Object.defineProperty(pageDoc, "hidden", { configurable: true, get: hiddenGetter });
          Object.defineProperty(pageDoc, "visibilityState", { configurable: true, get: visStateGetter });
          Object.defineProperty(pageDoc, "hasFocus", { configurable: true, value: hasFocusFn });
        }
      }
    } catch (_) {}

    const blockEvent = (e) => {
      if (settings.backgroundPlayEnabled || videoOnlyMode) {
        e.stopImmediatePropagation();
      }
    };
    window.addEventListener("visibilitychange", blockEvent, true);
    document.addEventListener("visibilitychange", blockEvent, true);
    document.addEventListener("webkitvisibilitychange", blockEvent, true);
    window.addEventListener("pagehide", blockEvent, true);
    window.addEventListener("blur", blockEvent, true);
    document.addEventListener("blur", blockEvent, true);
  }

  // ---------------------------------------------------------------------------
  // 1b. Native Share Bridge (Polyfill navigator.share + Share Button Interceptor)
  // ---------------------------------------------------------------------------
  function buildCanonicalShareUrl() {
    const vid = extractVideoId();
    if (vid) {
      return location.pathname.startsWith("/shorts/")
        ? "https://youtube.com/shorts/" + vid
        : "https://youtu.be/" + vid;
    }
    return location.href;
  }

  function requestNativeShare(title, url) {
    const shareUrl = (url && String(url).trim()) || buildCanonicalShareUrl();
    const shareTitle = (title && String(title).trim()) || document.title.replace(/ - YouTube$/, "");
    try {
      browser.runtime.sendMessage({
        type: "SHARE_CONTENT",
        title: shareTitle,
        url: shareUrl
      }).catch(() => {});
    } catch (_) {}
  }

  function installNativeShareBridge() {
    try {
      if (typeof exportFunction === "function" && window.wrappedJSObject && window.wrappedJSObject.navigator) {
        const nav = window.wrappedJSObject.navigator;
        const shareFn = exportFunction(function (data) {
          const d = data || {};
          requestNativeShare(d.title || "", d.url || d.text || "");
          return window.wrappedJSObject.Promise.resolve();
        }, window);
        const canShareFn = exportFunction(function () {
          return true;
        }, window);
        Object.defineProperty(nav, "share", { configurable: true, writable: true, value: shareFn });
        Object.defineProperty(nav, "canShare", { configurable: true, writable: true, value: canShareFn });
      }
    } catch (_) {}

    // Direct click interceptor for YouTube mobile Share buttons on /watch and /shorts/
    document.addEventListener(
      "click",
      (event) => {
        if (videoOnlyMode) return;
        const isVideoPage = location.pathname === "/watch" || location.pathname.startsWith("/shorts/");
        if (!isVideoPage) return;
        const target = event.target;
        if (!target || typeof target.closest !== "function") return;

        const btn = target.closest('button, a[role="button"], ytm-button-renderer');
        if (!btn || btn.closest("ytm-mobile-topbar-renderer, ytm-pivot-bar-renderer")) return;

        const aria = (btn.getAttribute("aria-label") || "").trim().toLowerCase();
        const title = (btn.getAttribute("title") || "").trim().toLowerCase();
        const txt = (btn.textContent || "").trim().toLowerCase();
        const isShareBtn =
          aria === "공유" ||
          aria === "share" ||
          aria.includes("공유하기") ||
          aria.includes("동영상 공유") ||
          aria.includes("share video") ||
          title === "공유" ||
          title === "share" ||
          txt === "공유" ||
          txt === "share";

        if (isShareBtn) {
          event.preventDefault();
          event.stopPropagation();
          event.stopImmediatePropagation();
          requestNativeShare("", buildCanonicalShareUrl());
        }
      },
      true
    );
  }

  // ---------------------------------------------------------------------------
  // 2. Intercept YouTube Logo, Channel & Search Taps on /watch -> In-App Mini Player
  // ---------------------------------------------------------------------------
  function triggerMiniPlayerNavigation(targetUrl) {
    const video = getActiveVideo();
    if (!video) return false;
    const shouldKeepPlaying = !video.paused && !video.ended;
    if (shouldKeepPlaying) {
      miniTransitionProtectUntil = Date.now() + 2500;
      lastUserGestureTime = 0;
    }
    const absoluteUrl = targetUrl.startsWith("http") ? targetUrl : location.origin + targetUrl;
    browser.runtime.sendMessage({
      type: "REQUEST_MINI_PLAYER",
      targetUrl: absoluteUrl,
      wasPlaying: shouldKeepPlaying
    }).catch(() => {});
    if (shouldKeepPlaying) {
      setTimeout(() => {
        if (video.paused && !video.ended) video.play().catch(() => {});
      }, 180);
    }
    return true;
  }

  function findTopbarSearchButton(targetEl) {
    if (!targetEl || typeof targetEl.closest !== "function") return null;
    const direct = targetEl.closest(
      'ytm-mobile-topbar-renderer button[aria-label*="검색"], ytm-mobile-topbar-renderer button[aria-label*="Search"], header button[aria-label*="검색"], header button[aria-label*="Search"], ytm-mobile-topbar-renderer button.icon-button.search-icon, ytm-mobile-topbar-renderer .search-icon'
    );
    if (direct) return direct;
    const inHeaderBtn = targetEl.closest("ytm-mobile-topbar-renderer button, header button");
    if (!inHeaderBtn || inHeaderBtn.id === "ytb-native-settings-btn") return null;
    const label = (
      (inHeaderBtn.getAttribute("aria-label") || "") +
      " " +
      (inHeaderBtn.getAttribute("title") || "") +
      " " +
      (inHeaderBtn.querySelector("[aria-label]")?.getAttribute("aria-label") || "")
    ).toLowerCase();
    if (label.includes("검색") || label.includes("search")) {
      return inHeaderBtn;
    }
    return null;
  }

  function installLogoMiniPlayerInterceptor() {
    document.addEventListener(
      "click",
      (event) => {
        if (videoOnlyMode) return;
        if (location.pathname !== "/watch" && !location.pathname.startsWith("/shorts/")) return;

        const rawTarget = event.target;
        const target = rawTarget && rawTarget.nodeType === 1 ? rawTarget : rawTarget && rawTarget.parentElement;
        if (!target || typeof target.closest !== "function") return;

        // 2a. YouTube logo in mobile header -> open Home above mini player
        const logoEl = target.closest(
          'ytm-home-logo, a.mobile-topbar-header-endpoint, button.mobile-topbar-header-endpoint, a#logo, a[aria-label="YouTube 홈"], a[aria-label="YouTube Home"]'
        );
        if (logoEl) {
          if (triggerMiniPlayerNavigation("https://m.youtube.com")) {
            event.preventDefault();
            event.stopPropagation();
            event.stopImmediatePropagation();
          }
          return;
        }

        // 2a-2. Search button in /watch mobile header -> drop video to Mini Player & open Search cleanly on Home!
        const topbarSearchBtn = findTopbarSearchButton(target);
        if (topbarSearchBtn) {
          if (triggerMiniPlayerNavigation("https://m.youtube.com/?nbanbe_open_search=1")) {
            event.preventDefault();
            event.stopPropagation();
            event.stopImmediatePropagation();
          }
          return;
        }

        // 2b. Channel link or channel owner row under the video -> open Channel page above mini player
        //     Skip subscribe button inside the same row!
        if (target.closest("ytm-subscribe-button-renderer, subscribe-button-view-model, button[aria-label*='구독'], button[aria-label*='Subscribe']")) {
          return;
        }

        let channelHref = null;
        const CHANNEL_LINK_SELECTOR =
          'a[href^="/@"], a[href^="/channel/"], a[href^="/c/"], a[href^="/user/"], a[href*="youtube.com/@"], a[href*="youtube.com/channel/"]';
        const directChannelLink = target.closest(CHANNEL_LINK_SELECTOR);
        if (directChannelLink) {
          channelHref = directChannelLink.getAttribute("href");
        } else {
          const clickedAria = (
            (target.getAttribute && target.getAttribute("aria-label")) ||
            (target.closest("[aria-label]")?.getAttribute("aria-label") || "")
          ).toLowerCase();
          const ownerRow = target.closest(
            "ytm-slim-owner-renderer, ytm-video-owner-renderer, .slim-owner-icon-and-title, .slim-owner-channel-name, .slim-owner-bylinetext"
          );
          const isAvatarTrigger = !!target.closest(
            "yt-avatar-shape, ytm-channel-thumbnail-with-link-renderer, yt-decorated-avatar-view-model"
          );
          const isOwnerChannelTrigger =
            !!ownerRow ||
            ((isAvatarTrigger || clickedAria.includes("채널로 이동") || clickedAria.includes("go to channel")) &&
              !!target.closest("ytm-slim-video-metadata-section-renderer, ytm-reel-player-overlay-renderer"));

          if (isOwnerChannelTrigger) {
            const innerLink = ownerRow ? ownerRow.querySelector(CHANNEL_LINK_SELECTOR) : null;
            if (innerLink) {
              channelHref = innerLink.getAttribute("href");
            }
            if (!channelHref) {
              const curVid = extractVideoId();
              let cid = (curVid && channelIdByVideoId[curVid]) || "";
              if (!cid) {
                try {
                  const player = getUnwrappedPlayer();
                  const pr = player && typeof player.getPlayerResponse === "function" ? player.getPlayerResponse() : null;
                  const vd = pr && pr.videoDetails;
                  if (vd && (!curVid || vd.videoId === curVid) && typeof vd.channelId === "string" && vd.channelId) {
                    cid = vd.channelId;
                  }
                } catch (_) {}
              }
              if (!cid) {
                try {
                  const initVd =
                    window.wrappedJSObject &&
                    window.wrappedJSObject.ytInitialPlayerResponse &&
                    window.wrappedJSObject.ytInitialPlayerResponse.videoDetails;
                  if (initVd && (!curVid || initVd.videoId === curVid) && typeof initVd.channelId === "string" && initVd.channelId) {
                    cid = initVd.channelId;
                  }
                } catch (_) {}
              }
              if (cid) {
                channelHref = "/channel/" + cid;
              }
            }
          } else if (isAvatarTrigger || clickedAria.includes("채널로 이동") || clickedAria.includes("go to channel")) {
            const itemContainer = target.closest(
              "ytm-channel-thumbnail-with-link-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-comment-thread-renderer"
            );
            const itemLink = itemContainer ? itemContainer.querySelector(CHANNEL_LINK_SELECTOR) : null;
            if (itemLink) {
              channelHref = itemLink.getAttribute("href");
            }
          }
        }

        if (channelHref && !target.closest("#player-container-id, ytm-pivot-bar-renderer")) {
          const video = getActiveVideo();
          if (!video) return;
          const shouldKeepPlaying = !video.paused && !video.ended;
          if (shouldKeepPlaying) {
            miniTransitionProtectUntil = Date.now() + 2500;
            lastUserGestureTime = 0;
          }
          const absoluteUrl = channelHref.startsWith("http") ? channelHref : location.origin + channelHref;
          event.preventDefault();
          event.stopPropagation();
          event.stopImmediatePropagation();
          browser.runtime.sendMessage({
            type: "REQUEST_MINI_PLAYER",
            targetUrl: absoluteUrl,
            wasPlaying: shouldKeepPlaying
          }).catch(() => {});
          if (shouldKeepPlaying) {
            setTimeout(() => {
              if (video.paused && !video.ended) video.play().catch(() => {});
            }, 180);
          }
        }
      },
      true
    );
  }

  // ---------------------------------------------------------------------------
  // 3. CSP-Proof Quality Pinning (localStorage + wrappedJSObject movie_player API)
  // ---------------------------------------------------------------------------
  const QUALITY_ORDER = [
    "highres",
    "hd2160",
    "hd1440",
    "hd1080",
    "hd720",
    "large",
    "medium",
    "small",
    "tiny"
  ];

  const PREF_TO_YT = {
    "2160p": { label: "hd2160", pixels: 2160 },
    "1440p": { label: "hd1440", pixels: 1440 },
    "1080p": { label: "hd1080", pixels: 1080 },
    "720p": { label: "hd720", pixels: 720 },
    "480p": { label: "large", pixels: 480 }
  };

  function persistYouTubeQualityPreference(pref) {
    try {
      if (!pref || pref === "auto") {
        localStorage.removeItem("yt-player-quality");
        return;
      }
      const mapping = PREF_TO_YT[pref];
      if (!mapping) return;
      const now = Date.now();
      const payload = {
        data: JSON.stringify({
          quality: mapping.pixels,
          previousQuality: mapping.pixels
        }),
        expiration: now + 30 * 24 * 60 * 60 * 1000,
        creation: now
      };
      localStorage.setItem("yt-player-quality", JSON.stringify(payload));
    } catch (_) {}
  }

  function pickBestQuality(available, targetYtQuality) {
    if (!available || available.length === 0) return null;
    const list = Array.from(available);
    if (list.includes(targetYtQuality)) return targetYtQuality;

    const targetIdx = QUALITY_ORDER.indexOf(targetYtQuality);
    if (targetIdx === -1) return null;

    for (let i = targetIdx + 1; i < QUALITY_ORDER.length; i++) {
      if (list.includes(QUALITY_ORDER[i])) return QUALITY_ORDER[i];
    }
    for (let i = targetIdx - 1; i >= 0; i--) {
      if (list.includes(QUALITY_ORDER[i])) return QUALITY_ORDER[i];
    }
    return list[0];
  }

  function getUnwrappedPlayer() {
    const raw =
      (location.pathname.startsWith("/shorts/") ? document.getElementById("shorts-player") : null) ||
      document.getElementById("movie_player") ||
      document.querySelector(".html5-video-player") ||
      document.querySelector("ytm-player");
    if (!raw) return null;
    return raw.wrappedJSObject || raw;
  }

  function applyPreferredQuality(attempt) {
    const isShorts = location.pathname.startsWith("/shorts/");
    const pref = isShorts
      ? (settings.preferredShortsQuality || "auto")
      : (settings.preferredQuality || "auto");
    if (!isShorts) {
      persistYouTubeQualityPreference(pref);
    }
    if (pref === "auto") return;

    const mapping = PREF_TO_YT[pref];
    if (!mapping) return;

    try {
      const player = getUnwrappedPlayer();
      if (player && typeof player.getAvailableQualityLevels === "function") {
        const available = player.getAvailableQualityLevels();
        if (available && available.length > 0) {
          const chosen = pickBestQuality(available, mapping.label);
          if (chosen) {
            // Avoid flushing the DASH buffer if the player is already on the target quality!
            const currentQuality =
              typeof player.getPlaybackQuality === "function" ? player.getPlaybackQuality() : null;
            if (currentQuality !== chosen) {
              if (typeof player.setPlaybackQualityRange === "function") {
                player.setPlaybackQualityRange(chosen, chosen);
              }
              if (typeof player.setPlaybackQuality === "function") {
                player.setPlaybackQuality(chosen);
              }
            }
            return;
          }
        }
      }
    } catch (_) {}

    if (attempt < 12) {
      clearTimeout(qualityRetryTimer);
      qualityRetryTimer = setTimeout(() => applyPreferredQuality(attempt + 1), 650);
    }
  }

  // ---------------------------------------------------------------------------
  // 4. Page Type Detection, Root Attributes & Shorts Redirect
  // ---------------------------------------------------------------------------
  function detectPageType() {
    const path = location.pathname || "/";
    if (path === "/" || path === "") return "home";
    if (path.startsWith("/results")) return "search";
    if (path.startsWith("/feed/subscriptions")) return "subscriptions";
    if (
      path.startsWith("/@") ||
      path.startsWith("/channel/") ||
      path.startsWith("/c/") ||
      path.startsWith("/user/")
    ) {
      return "channel";
    }
    if (path.startsWith("/watch")) return "watch";
    if (path.startsWith("/post/")) return "post";
    return "other";
  }

  function setRootAttrIfChanged(root, name, value) {
    if (root.getAttribute(name) !== value) {
      root.setAttribute(name, value);
    }
  }

  function applyRootAttributes() {
    const root = document.documentElement;
    if (!root) return;
    setRootAttrIfChanged(root, "data-ytb-page", detectPageType());
    setRootAttrIfChanged(root, "data-ytb-video-only", String(!!videoOnlyMode));

    setRootAttrIfChanged(root, "data-ytb-show-shorts-nav", String(!!settings.showShortsBottomBar));
    setRootAttrIfChanged(root, "data-ytb-show-shorts-home", String(!!settings.showShortsHome));
    setRootAttrIfChanged(root, "data-ytb-show-shorts-search", String(!!settings.showShortsSearch));
    setRootAttrIfChanged(root, "data-ytb-show-shorts-channel", String(!!settings.showShortsChannel));
    setRootAttrIfChanged(root, "data-ytb-show-shorts-subs", String(!!settings.showShortsSubscriptions));

    setRootAttrIfChanged(root, "data-ytb-show-posts-home", String(!!settings.showPostsHome));
    setRootAttrIfChanged(root, "data-ytb-show-posts-subs", String(!!settings.showPostsSubscriptions));
    setRootAttrIfChanged(root, "data-ytb-show-posts-search", String(!!settings.showPostsSearch));
    setRootAttrIfChanged(root, "data-ytb-show-posts-channel", String(!!settings.showPostsChannel));

    setRootAttrIfChanged(root, "data-ytb-hide-comments", String(!!settings.hideComments));
    setRootAttrIfChanged(root, "data-ytb-hide-ai", String(!!settings.hideAiFeatures));
    setRootAttrIfChanged(root, "data-ytb-hide-popups-shopping", String(!!settings.hidePopupsAndShopping));
    setRootAttrIfChanged(root, "data-ytb-show-ad-videos", String(!!settings.showAdVideos));
    setRootAttrIfChanged(root, "data-ytb-has-app-update", String(!!settings.hasAppUpdate));
  }

  function applyDefaultPlaybackSpeed(video, force) {
    if (!video || location.pathname !== "/watch") return;
    const vid = extractVideoId() || "";
    if (!vid) return;
    if (!force && (lastAppliedSpeedVideoId === vid || userOverrodeSpeedVideoId === vid)) return;
    const targetSpeed = Number(settings.defaultPlaybackSpeed) || 1.0;
    if (!force && Math.abs(targetSpeed - 1.0) < 0.01) {
      lastAppliedSpeedVideoId = vid;
      return;
    }
    lastAppliedSpeedVideoId = vid;
    try {
      isApplyingDefaultSpeed = true;
      if (Math.abs((video.playbackRate || 1.0) - targetSpeed) > 0.01) {
        video.playbackRate = targetSpeed;
      }
      const player = getUnwrappedPlayer();
      if (player && typeof player.setPlaybackRate === "function") {
        player.setPlaybackRate(targetSpeed);
      }
    } catch (_) {
    } finally {
      setTimeout(() => {
        isApplyingDefaultSpeed = false;
      }, 200);
    }
  }

  function applySingleVideoLoop(video) {
    if (!video) return;
    if (location.pathname === "/watch") {
      try {
        video.loop = !!settings.loopSingleVideo;
      } catch (_) {}
    }
  }

  function checkShortsRedirect() {
    if (!settings.redirectShortsToWatch) return false;
    const match = location.pathname.match(/^\/shorts\/([a-zA-Z0-9_-]{6,})/);
    if (match && match[1]) {
      const targetUrl = location.origin + "/watch?v=" + match[1] + location.search;
      location.replace(targetUrl);
      return true;
    }
    return false;
  }

  function extractVideoId() {
    if (location.pathname === "/watch") {
      return new URLSearchParams(location.search).get("v");
    }
    const shortsMatch = location.pathname.match(/^\/shorts\/([a-zA-Z0-9_-]{6,})/);
    if (shortsMatch && shortsMatch[1]) {
      return shortsMatch[1];
    }
    return null;
  }

  // ---------------------------------------------------------------------------
  // 4b. SponsorBlock Auto-Skip & Safe Home Search Auto-Open
  // ---------------------------------------------------------------------------
  let sponsorVideoId = "";
  let sponsorSegments = [];
  let sponsorSkippedIds = new Set();
  let sponsorToastTimer = null;
  let lastSkippedSponsorSegment = null;
  let pendingHomeSearchHandled = false;

  const SPONSOR_CATEGORY_TITLES = {
    sponsor: "영상 자체 광고 건너뜀",
    selfpromo: "영상 자체 홍보 건너뜀",
    interaction: "구독/좋아요 멘트 건너뜀",
    intro: "인트로 구간 건너뜀",
    outro: "아웃트로 구간 건너뜀"
  };

  function isSponsorCategoryEnabled(category) {
    const enabled = Array.isArray(settings.sponsorBlockCategories)
      ? settings.sponsorBlockCategories
      : DEFAULT_SETTINGS.sponsorBlockCategories;
    return enabled.indexOf(category) !== -1;
  }

  function getOverlayPlayerHost() {
    return document.fullscreenElement || document.getElementById("player-container-id");
  }

  function showSponsorToast(category, skippedSegment) {
    try {
      const playerHost = getOverlayPlayerHost();
      const targetParent = playerHost || document.body || document.documentElement;
      if (!targetParent) return;
      lastSkippedSponsorSegment = skippedSegment || null;
      let toast = document.getElementById("ytb-sb-toast");
      if (!toast) {
        toast = document.createElement("div");
        toast.id = "ytb-sb-toast";
        toast.setAttribute("role", "status");
        toast.setAttribute("aria-live", "polite");

        const textWrap = document.createElement("div");
        textWrap.id = "ytb-sb-text";
        const titleEl = document.createElement("div");
        titleEl.id = "ytb-sb-title";
        const subEl = document.createElement("div");
        subEl.id = "ytb-sb-sub";
        textWrap.appendChild(titleEl);
        textWrap.appendChild(subEl);

        const undoBtn = document.createElement("button");
        undoBtn.id = "ytb-sb-undo";
        undoBtn.type = "button";
        undoBtn.textContent = "되돌리기";
        const stopTouch = (e) => e.stopPropagation();
        undoBtn.addEventListener("pointerdown", stopTouch, true);
        undoBtn.addEventListener("touchstart", stopTouch, true);
        undoBtn.addEventListener(
          "click",
          (e) => {
            e.preventDefault();
            e.stopPropagation();
            e.stopImmediatePropagation();
            const seg = lastSkippedSponsorSegment;
            const video = getActiveVideo();
            if (seg && video && isFinite(seg.start)) {
              try {
                video.currentTime = Math.max(0, seg.start);
                reportVideoState(video);
              } catch (_) {}
            }
            toast.setAttribute("data-ytb-visible", "false");
            clearTimeout(sponsorToastTimer);
          },
          true
        );

        toast.appendChild(textWrap);
        toast.appendChild(undoBtn);
      }
      if (toast.parentElement !== targetParent) {
        targetParent.appendChild(toast);
      }
      toast.setAttribute("data-ytb-host", playerHost ? "player" : "body");
      const titleEl = toast.querySelector("#ytb-sb-title");
      const subEl = toast.querySelector("#ytb-sb-sub");
      if (titleEl && subEl) {
        titleEl.textContent = SPONSOR_CATEGORY_TITLES[category] || "영상 자체 광고 건너뜀";
        subEl.textContent = "SponsorBlock 자동 스킵";
      }
      toast.setAttribute("data-ytb-visible", "true");
      clearTimeout(sponsorToastTimer);
      sponsorToastTimer = setTimeout(() => {
        if (toast) toast.setAttribute("data-ytb-visible", "false");
      }, 4200);
    } catch (_) {}
  }

  function fetchSponsorSegmentsForCurrentVideo() {
    if (!settings.sponsorBlockEnabled) return;
    if (location.pathname !== "/watch") return;
    const vid = extractVideoId();
    if (!vid || vid === sponsorVideoId) return;
    sponsorVideoId = vid;
    sponsorSegments = [];
    sponsorSkippedIds = new Set();
    lastSkippedSponsorSegment = null;
    browser.runtime
      .sendMessage({ type: "FETCH_SPONSOR_SEGMENTS", videoId: vid })
      .then((res) => {
        if (sponsorVideoId !== vid) return;
        sponsorSegments = res && Array.isArray(res.segments) ? res.segments : [];
        if (sponsorSegments.length > 0) {
          sendDebugEvent(
            "INFO",
            "SB",
            "SponsorBlock 구간 " + sponsorSegments.length + "개 로드됨",
            "",
            false
          );
        }
      })
      .catch(() => {});
  }

  function checkSponsorBlockSkip(video) {
    if (!settings.sponsorBlockEnabled || !video || !sponsorSegments.length) return;
    if (location.pathname !== "/watch") return;
    const t = video.currentTime;
    if (!isFinite(t)) return;
    for (let i = 0; i < sponsorSegments.length; i++) {
      const seg = sponsorSegments[i];
      if (sponsorSkippedIds.has(seg.uuid)) continue;
      if (!isSponsorCategoryEnabled(seg.category)) continue;
      if (seg.category === "outro" && settings.showEndScreenCards) continue;
      if (t >= seg.start && t < seg.end - 0.5) {
        sponsorSkippedIds.add(seg.uuid);
        try {
          video.currentTime = seg.end;
          showSponsorToast(seg.category, seg);
          sendDebugEvent(
            "STAGE",
            "SB",
            "SponsorBlock 스킵 (" + seg.category + " " + seg.start.toFixed(1) + "s→" + seg.end.toFixed(1) + "s)",
            "",
            false
          );
        } catch (_) {}
        break;
      }
    }
  }

  // ---------------------------------------------------------------------------
  // 4c. Desktop-Parity End Screen Cards Overlay (Local PlayerResponse first,
  //     lazy desktop HTML fallback ONLY in final 45s to save mobile data!)
  // ---------------------------------------------------------------------------
  let endScreenVideoId = "";
  let endScreenRemoteRequestedVideoId = "";
  let endScreenElements = [];
  let infoCardElements = [];
  let endScreenDismissedForVideo = false;
  let dismissedInfoCardIds = new Set();
  let endScreenRenderedKey = "";
  let infoCardRenderedId = "";

  function readLocalYtText(obj) {
    if (!obj || typeof obj !== "object") return "";
    if (typeof obj.simpleText === "string") return obj.simpleText;
    if (obj.runs && typeof obj.runs.length === "number") {
      let out = "";
      for (let i = 0; i < obj.runs.length; i++) {
        if (obj.runs[i] && typeof obj.runs[i].text === "string") out += obj.runs[i].text;
      }
      return out;
    }
    return "";
  }

  function resolveLocalEndScreenUrl(endpoint) {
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
    if (typeof webUrl === "string" && webUrl) return webUrl;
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

  function extractLocalEndScreenAndCards(vid) {
    let pr = null;
    try {
      const player = getUnwrappedPlayer();
      const candidate = player && typeof player.getPlayerResponse === "function" ? player.getPlayerResponse() : null;
      if (candidate && candidate.videoDetails && candidate.videoDetails.videoId === vid) {
        pr = candidate;
      }
    } catch (_) {}
    if (!pr) {
      try {
        const init = window.wrappedJSObject && window.wrappedJSObject.ytInitialPlayerResponse;
        if (init && init.videoDetails && init.videoDetails.videoId === vid) {
          pr = init;
        }
      } catch (_) {}
    }
    if (!pr) return { elements: [], cards: [] };

    const elements = [];
    const cards = [];
    try {
      const rawEls = pr.endscreen && pr.endscreen.endscreenRenderer && pr.endscreen.endscreenRenderer.elements;
      if (rawEls && rawEls.length) {
        for (let i = 0; i < rawEls.length; i++) {
          const er = rawEls[i] && rawEls[i].endscreenElementRenderer;
          if (!er) continue;
          const style = String(er.style || "").toUpperCase();
          const left = Number(er.left);
          const top = Number(er.top);
          const width = Number(er.width);
          const aspectRatio = Number(er.aspectRatio) || (style === "CHANNEL" ? 1 : 16 / 9);
          const startSec = Number(er.startMs) / 1000;
          const endSec = Number(er.endMs) / 1000;
          const targetUrl = resolveLocalEndScreenUrl(er.endpoint);
          const thumbs = er.image && er.image.thumbnails;
          let thumbnail = "";
          if (thumbs && thumbs.length) {
            for (let t = 0; t < thumbs.length; t++) {
              if (thumbs[t] && Number(thumbs[t].width) >= 240 && thumbs[t].url) {
                thumbnail = String(thumbs[t].url);
                break;
              }
            }
            if (!thumbnail && thumbs[thumbs.length - 1] && thumbs[thumbs.length - 1].url) {
              thumbnail = String(thumbs[thumbs.length - 1].url);
            }
          }
          const title = readLocalYtText(er.title);
          if (
            isFinite(left) &&
            isFinite(top) &&
            isFinite(width) &&
            width > 0 &&
            isFinite(startSec) &&
            isFinite(endSec) &&
            endSec > startSec &&
            targetUrl
          ) {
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
    } catch (_) {}

    try {
      const rawCards = pr.cards && pr.cards.cardCollectionRenderer && pr.cards.cardCollectionRenderer.cards;
      if (rawCards && rawCards.length) {
        for (let i = 0; i < rawCards.length; i++) {
          const cr = rawCards[i] && rawCards[i].cardRenderer;
          if (!cr) continue;
          const teaser = cr.teaser && cr.teaser.simpleCardTeaserRenderer;
          const teaserMsg = readLocalYtText(teaser && teaser.message);
          const content = cr.content;
          const item =
            content &&
            (content.videoInfoCardContentRenderer ||
              content.playlistInfoCardContentRenderer ||
              content.channelInfoCardContentRenderer ||
              content.linkInfoCardContentRenderer ||
              content.collaboratorInfoCardContentRenderer);
          const itemTitle = item
            ? readLocalYtText(item.videoTitle || item.playlistTitle || item.channelName || item.title)
            : "";
          const label = teaserMsg || itemTitle;
          const targetUrl =
            resolveLocalEndScreenUrl(item && (item.action || item.navigationEndpoint || item.endpoint || item.command)) ||
            resolveLocalEndScreenUrl(teaser && teaser.onTapCommand);
          if (!label || !targetUrl) continue;
          const ranges = cr.cueRanges;
          if (!ranges || !ranges.length) continue;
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
      }
    } catch (_) {}

    return { elements, cards };
  }

  function hideInfoCardBanner() {
    const banner = document.getElementById("ytb-infocard-banner");
    if (banner) {
      banner.setAttribute("data-ytb-visible", "false");
    }
  }

  function hideEndScreenOverlay() {
    const overlay = document.getElementById("ytb-endscreen-overlay");
    if (overlay) {
      overlay.setAttribute("data-ytb-visible", "false");
    }
    hideInfoCardBanner();
  }

  function resetEndScreenState() {
    endScreenVideoId = "";
    endScreenRemoteRequestedVideoId = "";
    endScreenElements = [];
    infoCardElements = [];
    endScreenDismissedForVideo = false;
    dismissedInfoCardIds = new Set();
    endScreenRenderedKey = "";
    infoCardRenderedId = "";
    const overlay = document.getElementById("ytb-endscreen-overlay");
    if (overlay) {
      overlay.setAttribute("data-ytb-visible", "false");
      overlay.textContent = "";
    }
    const banner = document.getElementById("ytb-infocard-banner");
    if (banner) {
      banner.setAttribute("data-ytb-visible", "false");
      banner.textContent = "";
    }
  }

  function fetchEndScreenForCurrentVideo(allowRemoteFallback) {
    if (!settings.showEndScreenCards || location.pathname !== "/watch") return;
    const vid = extractVideoId();
    if (!vid) return;

    if (vid !== endScreenVideoId) {
      endScreenVideoId = vid;
      endScreenRemoteRequestedVideoId = "";
      endScreenElements = [];
      infoCardElements = [];
      endScreenDismissedForVideo = false;
      dismissedInfoCardIds = new Set();
      endScreenRenderedKey = "";
      infoCardRenderedId = "";
      hideEndScreenOverlay();

      // Try 0-byte local PlayerResponse extraction first
      const local = extractLocalEndScreenAndCards(vid);
      if (local.elements.length > 0 || local.cards.length > 0) {
        endScreenElements = local.elements;
        infoCardElements = local.cards;
        sendDebugEvent(
          "INFO",
          "ES",
          "로컬 최종 화면 " + endScreenElements.length + "개 / 정보 카드 " + infoCardElements.length + "개 로드",
          "",
          false
        );
        updateEndScreenOverlay(getActiveVideo());
        if (endScreenElements.length > 0) {
          endScreenRemoteRequestedVideoId = vid;
          return;
        }
      }
    }

    // Only request desktop HTML lazily when near end of video (saves ~1.2MB per skipped video!)
    if (!allowRemoteFallback || endScreenRemoteRequestedVideoId === vid) return;
    endScreenRemoteRequestedVideoId = vid;
    browser.runtime
      .sendMessage({ type: "FETCH_ENDSCREEN", videoId: vid })
      .then((res) => {
        if (endScreenVideoId !== vid) return;
        if (res && Array.isArray(res.elements) && res.elements.length > 0) {
          endScreenElements = res.elements;
        }
        if (res && Array.isArray(res.cards) && res.cards.length > 0) {
          infoCardElements = res.cards;
        }
        if (endScreenElements.length > 0 || infoCardElements.length > 0) {
          sendDebugEvent(
            "INFO",
            "ES",
            "최종 화면 " + endScreenElements.length + "개 / 정보 카드 " + infoCardElements.length + "개 로드됨",
            "",
            false
          );
          updateEndScreenOverlay(getActiveVideo());
        }
      })
      .catch(() => {});
  }

  // ---------------------------------------------------------------------------
  // 4c-2. Optional Return YouTube Dislike Counter (Disabled by default)
  // ---------------------------------------------------------------------------
  let rydVideoId = "";
  let rydDislikeCount = null;

  function formatCompactDislikes(n) {
    if (typeof n !== "number" || !isFinite(n) || n < 0) return "";
    if (n >= 100000000) return (n / 100000000).toFixed(1).replace(/\.0$/, "") + "억";
    if (n >= 10000) return (n / 10000).toFixed(1).replace(/\.0$/, "") + "만";
    if (n >= 1000) return (n / 1000).toFixed(1).replace(/\.0$/, "") + "천";
    return String(n);
  }

  function clearDislikeCountBadge() {
    const existing = document.getElementById("ytb-ryd-count");
    if (existing && existing.parentElement) {
      existing.parentElement.removeChild(existing);
    }
  }

  function renderDislikeCountBadge() {
    if (!settings.returnYoutubeDislikeEnabled || location.pathname !== "/watch" || rydDislikeCount === null) {
      clearDislikeCountBadge();
      return;
    }
    const dislikeBtn = document.querySelector(
      'dislike-button-view-model button, ytm-segmented-like-dislike-button-renderer button[aria-label*="싫어"], ytm-segmented-like-dislike-button-renderer button[aria-label*="Dislike"], button[aria-label*="싫어요"], button[aria-label*="Dislike this video"]'
    );
    if (!dislikeBtn) return;
    let span = document.getElementById("ytb-ryd-count");
    if (!span) {
      span = document.createElement("span");
      span.id = "ytb-ryd-count";
    }
    if (span.parentElement !== dislikeBtn) {
      dislikeBtn.appendChild(span);
    }
    const formatted = formatCompactDislikes(rydDislikeCount);
    if (span.textContent !== formatted) {
      span.textContent = formatted;
    }
  }

  function fetchDislikesForCurrentVideo() {
    if (!settings.returnYoutubeDislikeEnabled || location.pathname !== "/watch") {
      rydVideoId = "";
      rydDislikeCount = null;
      clearDislikeCountBadge();
      return;
    }
    const vid = extractVideoId();
    if (!vid) return;
    if (vid === rydVideoId) {
      renderDislikeCountBadge();
      return;
    }
    rydVideoId = vid;
    rydDislikeCount = null;
    clearDislikeCountBadge();
    browser.runtime
      .sendMessage({ type: "FETCH_DISLIKES", videoId: vid })
      .then((res) => {
        if (rydVideoId !== vid || !settings.returnYoutubeDislikeEnabled) return;
        if (res && typeof res.dislikes === "number") {
          rydDislikeCount = res.dislikes;
          renderDislikeCountBadge();
        }
      })
      .catch(() => {});
  }

  function invalidateContentBoxCache() {
    cachedContentBoxKey = "";
    cachedContentBox = null;
  }

  function computeVideoContentBox(video, hostEl) {
    const cacheKey =
      window.innerWidth +
      "x" +
      window.innerHeight +
      "|" +
      (document.fullscreenElement ? "fs" : "n") +
      "|" +
      (video.videoWidth || 0) +
      "x" +
      (video.videoHeight || 0) +
      "|" +
      (hostEl.id || hostEl.tagName);
    if (cachedContentBox && cachedContentBoxKey === cacheKey) {
      return cachedContentBox;
    }
    const hostRect = hostEl.getBoundingClientRect();
    if (!hostRect || hostRect.width <= 0 || hostRect.height <= 0) return null;
    const vidRect = video.getBoundingClientRect();
    const boxW = vidRect && vidRect.width > 20 ? vidRect.width : hostRect.width;
    const boxH = vidRect && vidRect.height > 20 ? vidRect.height : hostRect.height;
    const boxLeft = vidRect && vidRect.width > 20 ? vidRect.left - hostRect.left : 0;
    const boxTop = vidRect && vidRect.height > 20 ? vidRect.top - hostRect.top : 0;

    const aspect =
      video.videoWidth > 0 && video.videoHeight > 0
        ? video.videoWidth / video.videoHeight
        : 16 / 9;
    let renderW = boxW;
    let renderH = boxH;
    if (boxW / boxH > aspect) {
      renderW = boxH * aspect;
    } else {
      renderH = boxW / aspect;
    }
    const left = boxLeft + (boxW - renderW) / 2;
    const top = boxTop + (boxH - renderH) / 2;
    cachedContentBoxKey = cacheKey;
    cachedContentBox = { left, top, width: renderW, height: renderH };
    return cachedContentBox;
  }

  function createHideEyeSvg() {
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns, "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("width", "14");
    svg.setAttribute("height", "14");
    svg.setAttribute("fill", "currentColor");
    svg.setAttribute("aria-hidden", "true");
    const path = document.createElementNS(ns, "path");
    path.setAttribute(
      "d",
      "M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46C3.08 8.3 1.78 10.02 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78l3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z"
    );
    svg.appendChild(path);
    return svg;
  }

  function updateInfoCardBanner(video, hostEl) {
    if (
      !settings.showEndScreenCards ||
      videoOnlyMode ||
      location.pathname !== "/watch" ||
      !infoCardElements.length ||
      !video ||
      !hostEl
    ) {
      hideInfoCardBanner();
      return;
    }

    const curVid = extractVideoId() || "";
    if (!curVid || curVid !== endScreenVideoId) {
      hideInfoCardBanner();
      return;
    }

    const t = video.currentTime;
    if (!isFinite(t)) {
      hideInfoCardBanner();
      return;
    }

    let activeCard = null;
    for (let i = 0; i < infoCardElements.length; i++) {
      const card = infoCardElements[i];
      if (dismissedInfoCardIds.has(card.id)) continue;
      if (t >= card.startSec && t <= card.endSec) {
        activeCard = card;
        break;
      }
    }

    if (!activeCard) {
      hideInfoCardBanner();
      return;
    }

    let banner = document.getElementById("ytb-infocard-banner");
    if (!banner) {
      banner = document.createElement("div");
      banner.id = "ytb-infocard-banner";
    }
    if (banner.parentElement !== hostEl) {
      hostEl.appendChild(banner);
    }
    banner.setAttribute("data-ytb-visible", "true");

    if (infoCardRenderedId === activeCard.id && banner.childNodes.length > 0) {
      return;
    }
    infoCardRenderedId = activeCard.id;
    banner.textContent = "";

    const stopTouch = (e) => {
      e.stopPropagation();
    };
    const targetHref = activeCard.url.startsWith("http")
      ? activeCard.url
      : location.origin + activeCard.url;

    const link = document.createElement("a");
    link.id = "ytb-ic-link";
    link.href = targetHref;

    const badge = document.createElement("span");
    badge.id = "ytb-ic-icon";
    badge.textContent = "i";
    link.appendChild(badge);

    const textEl = document.createElement("span");
    textEl.id = "ytb-ic-text";
    textEl.textContent = activeCard.label;
    link.appendChild(textEl);

    link.addEventListener("pointerdown", stopTouch, true);
    link.addEventListener("touchstart", stopTouch, true);
    link.addEventListener(
      "click",
      (e) => {
        e.preventDefault();
        e.stopPropagation();
        e.stopImmediatePropagation();
        location.assign(targetHref);
      },
      true
    );

    const closeBtn = document.createElement("button");
    closeBtn.id = "ytb-ic-close";
    closeBtn.type = "button";
    closeBtn.setAttribute("aria-label", "정보 카드 닫기");
    closeBtn.textContent = "×";
    closeBtn.addEventListener("pointerdown", stopTouch, true);
    closeBtn.addEventListener("touchstart", stopTouch, true);
    closeBtn.addEventListener(
      "click",
      (e) => {
        e.preventDefault();
        e.stopPropagation();
        e.stopImmediatePropagation();
        dismissedInfoCardIds.add(activeCard.id);
        hideInfoCardBanner();
      },
      true
    );

    banner.appendChild(link);
    banner.appendChild(closeBtn);
  }

  function updateEndScreenOverlay(video) {
    if (
      !settings.showEndScreenCards ||
      videoOnlyMode ||
      backgroundMode ||
      autonavActive ||
      location.pathname !== "/watch" ||
      !video
    ) {
      hideEndScreenOverlay();
      return;
    }

    const hostEl =
      document.fullscreenElement ||
      document.getElementById("player-container-id") ||
      document.getElementById("movie_player") ||
      document.querySelector(".html5-video-player");
    if (!hostEl) return;

    const t = video.currentTime;
    const dur = video.duration;
    if (isFinite(t) && isFinite(dur) && dur > 10 && dur - t <= 45) {
      fetchEndScreenForCurrentVideo(true);
    }

    updateInfoCardBanner(video, hostEl);

    if (endScreenDismissedForVideo || !endScreenElements.length) {
      const overlay = document.getElementById("ytb-endscreen-overlay");
      if (overlay) overlay.setAttribute("data-ytb-visible", "false");
      return;
    }

    const curVid = extractVideoId() || "";
    if (!curVid || curVid !== endScreenVideoId) {
      const overlay = document.getElementById("ytb-endscreen-overlay");
      if (overlay) overlay.setAttribute("data-ytb-visible", "false");
      return;
    }

    if (!isFinite(t)) {
      const overlay = document.getElementById("ytb-endscreen-overlay");
      if (overlay) overlay.setAttribute("data-ytb-visible", "false");
      return;
    }

    const activeItems = [];
    for (let i = 0; i < endScreenElements.length; i++) {
      const item = endScreenElements[i];
      if (t >= item.startSec && (t <= item.endSec + 1.0 || video.ended)) {
        activeItems.push(item);
      }
    }

    if (activeItems.length === 0) {
      const overlay = document.getElementById("ytb-endscreen-overlay");
      if (overlay) overlay.setAttribute("data-ytb-visible", "false");
      return;
    }

    const box = computeVideoContentBox(video, hostEl);
    if (!box || box.width < 120 || box.height < 80) {
      const overlay = document.getElementById("ytb-endscreen-overlay");
      if (overlay) overlay.setAttribute("data-ytb-visible", "false");
      return;
    }

    let overlay = document.getElementById("ytb-endscreen-overlay");
    if (!overlay) {
      overlay = document.createElement("div");
      overlay.id = "ytb-endscreen-overlay";
    }
    if (overlay.parentElement !== hostEl) {
      hostEl.appendChild(overlay);
    }

    overlay.style.left = box.left.toFixed(1) + "px";
    overlay.style.top = box.top.toFixed(1) + "px";
    overlay.style.width = box.width.toFixed(1) + "px";
    overlay.style.height = box.height.toFixed(1) + "px";
    overlay.setAttribute("data-ytb-visible", "true");

    const renderKey =
      curVid +
      "|" +
      Math.round(box.width) +
      "x" +
      Math.round(box.height) +
      "|" +
      activeItems.map((it) => it.id).join(",");

    if (renderKey === endScreenRenderedKey) return;
    endScreenRenderedKey = renderKey;
    overlay.textContent = "";

    const hideBtn = document.createElement("button");
    hideBtn.id = "ytb-es-hide-btn";
    hideBtn.type = "button";
    hideBtn.appendChild(createHideEyeSvg());
    const hideLabel = document.createElement("span");
    hideLabel.textContent = "숨기기";
    hideBtn.appendChild(hideLabel);
    const stopPlayerTouch = (e) => {
      e.stopPropagation();
    };
    hideBtn.addEventListener("pointerdown", stopPlayerTouch, true);
    hideBtn.addEventListener("touchstart", stopPlayerTouch, true);
    hideBtn.addEventListener(
      "click",
      (e) => {
        e.preventDefault();
        e.stopPropagation();
        e.stopImmediatePropagation();
        endScreenDismissedForVideo = true;
        hideEndScreenOverlay();
      },
      true
    );
    overlay.appendChild(hideBtn);

    for (let i = 0; i < activeItems.length; i++) {
      const item = activeItems[i];
      const isChannel = item.style === "CHANNEL";
      const card = document.createElement("a");
      card.className = isChannel ? "ytb-es-card ytb-es-card--channel" : "ytb-es-card ytb-es-card--video";
      const targetHref = item.url.startsWith("http") ? item.url : location.origin + item.url;
      card.href = targetHref;
      card.setAttribute("aria-label", item.title || (isChannel ? "채널" : "추천 영상"));

      const cardW = item.width * box.width;
      const cardH = cardW / (item.aspectRatio || (isChannel ? 1 : 16 / 9));
      card.style.left = (item.left * 100).toFixed(3) + "%";
      card.style.top = (item.top * 100).toFixed(3) + "%";
      card.style.width = (item.width * 100).toFixed(3) + "%";
      card.style.height = ((cardH / box.height) * 100).toFixed(3) + "%";

      if (item.thumbnail) {
        const img = document.createElement("img");
        img.className = "ytb-es-thumb";
        img.src = item.thumbnail;
        img.alt = "";
        img.loading = "eager";
        card.appendChild(img);
      }

      if (!isChannel && item.title) {
        const titleBox = document.createElement("div");
        titleBox.className = "ytb-es-title";
        titleBox.textContent = item.title;
        card.appendChild(titleBox);
      }

      card.addEventListener("pointerdown", stopPlayerTouch, true);
      card.addEventListener("touchstart", stopPlayerTouch, true);
      card.addEventListener(
        "click",
        (e) => {
          e.preventDefault();
          e.stopPropagation();
          e.stopImmediatePropagation();
          location.assign(targetHref);
        },
        true
      );

      overlay.appendChild(card);
    }
  }

  function tryOpenHomeSearchIfRequested(attempt) {
    if (pendingHomeSearchHandled) return;
    if (location.search.indexOf("nbanbe_open_search=1") === -1) return;
    const searchBtn =
      document.querySelector(
        'ytm-mobile-topbar-renderer button[aria-label*="검색"], ytm-mobile-topbar-renderer button[aria-label*="Search"], header button[aria-label*="검색"], header button[aria-label*="Search"], ytm-mobile-topbar-renderer button.icon-button.search-icon'
      ) ||
      Array.from(document.querySelectorAll("ytm-mobile-topbar-renderer button, header button")).find((b) => {
        if (b.id === "ytb-native-settings-btn") return false;
        const lbl = ((b.getAttribute("aria-label") || "") + " " + (b.getAttribute("title") || "")).toLowerCase();
        return lbl.includes("검색") || lbl.includes("search");
      });
    if (searchBtn && typeof searchBtn.click === "function") {
      pendingHomeSearchHandled = true;
      try {
        window.history.replaceState(null, "", "/");
      } catch (_) {}
      searchBtn.click();
      return;
    }
    if ((attempt || 0) < 25) {
      setTimeout(() => tryOpenHomeSearchIfRequested((attempt || 0) + 1), 180);
    }
  }

  // ---------------------------------------------------------------------------
  // 4d. Caption Auto-Translate Picker & Player API Fix for m.youtube.com
  //     Fixes GeckoView/mobile-web bug where selecting "자동 번역" / "Auto-translate"
  //     fails to open the language list or fails to apply tlang to the player.
  // ---------------------------------------------------------------------------
  const FALLBACK_TRANSLATION_LANGUAGES = [
    { languageCode: "ko", languageName: "한국어" },
    { languageCode: "en", languageName: "영어 (English)" },
    { languageCode: "ja", languageName: "일본어 (日本語)" },
    { languageCode: "zh-Hans", languageName: "중국어(간체)" },
    { languageCode: "zh-Hant", languageName: "중국어(번체)" },
    { languageCode: "es", languageName: "스페인어 (Español)" },
    { languageCode: "fr", languageName: "프랑스어 (Français)" },
    { languageCode: "de", languageName: "독일어 (Deutsch)" },
    { languageCode: "vi", languageName: "베트남어 (Tiếng Việt)" },
    { languageCode: "th", languageName: "태국어 (ไทย)" },
    { languageCode: "id", languageName: "인도네시아어 (Bahasa Indonesia)" },
    { languageCode: "ru", languageName: "러시아어 (Русский)" },
    { languageCode: "pt", languageName: "포르투갈어 (Português)" },
    { languageCode: "it", languageName: "이탈리아어 (Italiano)" },
    { languageCode: "ar", languageName: "아랍어 (العربية)" },
    { languageCode: "hi", languageName: "힌디어 (हिन्दी)" }
  ];

  let captionToastTimer = null;
  let lastAutoTranslateTriggerAt = 0;

  function readCaptionText(obj) {
    if (!obj) return "";
    if (typeof obj === "string") return obj;
    if (typeof obj.simpleText === "string") return obj.simpleText;
    if (obj.runs && typeof obj.runs.length === "number") {
      let out = "";
      for (let i = 0; i < obj.runs.length; i++) {
        if (obj.runs[i] && typeof obj.runs[i].text === "string") out += obj.runs[i].text;
      }
      return out;
    }
    return "";
  }

  function getPlayerCaptionRenderer() {
    const curVid = extractVideoId() || "";
    try {
      const player = getUnwrappedPlayer();
      const pr = player && typeof player.getPlayerResponse === "function" ? player.getPlayerResponse() : null;
      const vd = pr && pr.videoDetails;
      if (pr && (!curVid || !vd || vd.videoId === curVid)) {
        const renderer = pr.captions && pr.captions.playerCaptionsTracklistRenderer;
        if (renderer) return renderer;
      }
    } catch (_) {}
    try {
      const initResp = window.wrappedJSObject && window.wrappedJSObject.ytInitialPlayerResponse;
      const vd = initResp && initResp.videoDetails;
      if (initResp && (!curVid || !vd || vd.videoId === curVid)) {
        const renderer = initResp.captions && initResp.captions.playerCaptionsTracklistRenderer;
        if (renderer) return renderer;
      }
    } catch (_) {}
    return null;
  }

  function getAvailableCaptionTracks(player) {
    const tracks = [];
    const seen = new Set();
    const pushTrack = (t) => {
      if (!t || typeof t !== "object") return;
      const code = typeof t.languageCode === "string" ? t.languageCode : "";
      if (!code) return;
      const vssId = typeof t.vssId === "string" ? t.vssId : "";
      const kind = typeof t.kind === "string" ? t.kind : "";
      const key = code + "|" + vssId + "|" + kind;
      if (seen.has(key)) return;
      seen.add(key);
      tracks.push({
        languageCode: code,
        vssId: vssId,
        kind: kind,
        name: readCaptionText(t.name) || t.displayName || code,
        isTranslatable: t.isTranslatable !== false
      });
    };
    try {
      if (player && typeof player.getOption === "function") {
        const list = player.getOption("captions", "tracklist");
        if (list && list.length) {
          for (let i = 0; i < list.length; i++) pushTrack(list[i]);
        }
      }
    } catch (_) {}
    try {
      const renderer = getPlayerCaptionRenderer();
      const rawTracks = renderer && renderer.captionTracks;
      if (rawTracks && rawTracks.length) {
        for (let i = 0; i < rawTracks.length; i++) pushTrack(rawTracks[i]);
      }
    } catch (_) {}
    return tracks;
  }

  function getAvailableTranslationLanguages(player) {
    const langs = [];
    const seen = new Set();
    const pushLang = (code, name) => {
      if (!code || seen.has(code)) return;
      seen.add(code);
      langs.push({ languageCode: String(code), languageName: String(name || code) });
    };
    try {
      if (player && typeof player.getOption === "function") {
        const list = player.getOption("captions", "translationLanguages");
        if (list && list.length) {
          for (let i = 0; i < list.length; i++) {
            const item = list[i];
            if (item && item.languageCode) {
              pushLang(item.languageCode, readCaptionText(item.languageName) || item.languageName);
            }
          }
        }
      }
    } catch (_) {}
    if (langs.length === 0) {
      try {
        const renderer = getPlayerCaptionRenderer();
        const list = renderer && renderer.translationLanguages;
        if (list && list.length) {
          for (let i = 0; i < list.length; i++) {
            const item = list[i];
            if (item && item.languageCode) {
              pushLang(item.languageCode, readCaptionText(item.languageName) || item.languageName);
            }
          }
        }
      } catch (_) {}
    }
    if (langs.length === 0) {
      for (let i = 0; i < FALLBACK_TRANSLATION_LANGUAGES.length; i++) {
        const item = FALLBACK_TRANSLATION_LANGUAGES[i];
        pushLang(item.languageCode, item.languageName);
      }
    }
    // Pin Korean first, then English & Japanese for quick selection
    const priority = { ko: 0, en: 1, ja: 2, "zh-Hans": 3, "zh-Hant": 4 };
    langs.sort((a, b) => {
      const pa = a.languageCode in priority ? priority[a.languageCode] : 99;
      const pb = b.languageCode in priority ? priority[b.languageCode] : 99;
      if (pa !== pb) return pa - pb;
      return a.languageName.localeCompare(b.languageName);
    });
    return langs;
  }

  function showCaptionToast(text) {
    try {
      const playerHost = getOverlayPlayerHost();
      const targetParent = playerHost || document.body || document.documentElement;
      if (!targetParent) return;
      let toast = document.getElementById("ytb-caption-toast");
      if (!toast) {
        toast = document.createElement("div");
        toast.id = "ytb-caption-toast";
        toast.setAttribute("role", "status");
        toast.setAttribute("aria-live", "polite");
      }
      if (toast.parentElement !== targetParent) {
        targetParent.appendChild(toast);
      }
      toast.setAttribute("data-ytb-host", playerHost ? "player" : "body");
      toast.textContent = text;
      toast.setAttribute("data-ytb-visible", "true");
      clearTimeout(captionToastTimer);
      captionToastTimer = setTimeout(() => {
        if (toast) toast.setAttribute("data-ytb-visible", "false");
      }, 2400);
    } catch (_) {}
  }

  function closeYouTubeSettingsDialogs() {
    try {
      const closeBtn = document.querySelector(
        'ytm-dialog button[aria-label*="닫기"], ytm-dialog button[aria-label*="Close"], ytm-dialog .dialog-buttons button, ytm-bottom-sheet-renderer button[aria-label*="닫기"], ytm-bottom-sheet-renderer button[aria-label*="Close"]'
      );
      if (closeBtn && typeof closeBtn.click === "function") {
        closeBtn.click();
        return;
      }
      const backdrop = document.querySelector("c3-overlay, .dialog-backdrop, tp-yt-iron-overlay-backdrop");
      if (backdrop && typeof backdrop.click === "function") {
        backdrop.click();
      }
    } catch (_) {}
  }

  function closeCaptionTranslateModal() {
    const modal = document.getElementById("ytb-caption-translate-modal");
    if (modal) {
      modal.setAttribute("data-ytb-visible", "false");
    }
  }

  function applyCaptionAutoTranslate(targetLang) {
    const player = getUnwrappedPlayer();
    if (!player) {
      showCaptionToast("플레이어를 찾을 수 없습니다");
      return false;
    }

    try {
      if (typeof player.loadModule === "function") {
        player.loadModule("captions");
      }
      if (typeof player.toggleSubtitlesOn === "function") {
        player.toggleSubtitlesOn();
      }
    } catch (_) {}

    const tracks = getAvailableCaptionTracks(player);
    let currentTrack = null;
    try {
      if (typeof player.getOption === "function") {
        const active = player.getOption("captions", "track");
        if (active && active.languageCode) {
          currentTrack = {
            languageCode: String(active.languageCode),
            vssId: typeof active.vssId === "string" ? active.vssId : "",
            kind: typeof active.kind === "string" ? active.kind : ""
          };
        }
      }
    } catch (_) {}

    const baseTrack =
      currentTrack ||
      tracks.find((t) => t.isTranslatable && t.kind !== "asr") ||
      tracks.find((t) => t.isTranslatable) ||
      tracks[0] ||
      null;

    if (!baseTrack) {
      showCaptionToast("이 영상에는 번역할 원본 자막이 없습니다");
      return false;
    }

    const directNativeTrack = tracks.find(
      (t) => t.languageCode === targetLang.languageCode && t.kind !== "asr"
    );

    const buildTrackPayload = () => {
      const spec = directNativeTrack
        ? { languageCode: directNativeTrack.languageCode }
        : {
            languageCode: baseTrack.languageCode,
            translationLanguage: {
              languageCode: targetLang.languageCode,
              languageName: targetLang.languageName
            }
          };
      if (directNativeTrack) {
        if (directNativeTrack.vssId) spec.vssId = directNativeTrack.vssId;
      } else {
        if (baseTrack.vssId) spec.vssId = baseTrack.vssId;
        if (baseTrack.kind) spec.kind = baseTrack.kind;
      }
      return typeof cloneInto === "function" && window.wrappedJSObject
        ? cloneInto(spec, window.wrappedJSObject)
        : spec;
    };

    const applyOnce = () => {
      try {
        if (typeof player.loadModule === "function") {
          player.loadModule("captions");
        }
        if (typeof player.toggleSubtitlesOn === "function") {
          player.toggleSubtitlesOn();
        }
        if (typeof player.setOption === "function") {
          player.setOption("captions", "track", buildTrackPayload());
        }
      } catch (_) {}
    };

    for (let i = 0; i < captionApplyTimers.length; i++) {
      clearTimeout(captionApplyTimers[i]);
    }
    captionApplyTimers = [];

    applyOnce();
    captionApplyTimers.push(setTimeout(applyOnce, 220));
    captionApplyTimers.push(setTimeout(applyOnce, 600));

    closeCaptionTranslateModal();
    closeYouTubeSettingsDialogs();
    showCaptionToast("자막 자동 번역 · " + targetLang.languageName);
    sendDebugEvent(
      "STAGE",
      "CC",
      "자막 자동 번역 적용 (" + baseTrack.languageCode + " → " + targetLang.languageCode + ")",
      "",
      false
    );
    return true;
  }

  function openCaptionTranslateModal(sourceSelect) {
    const now = Date.now();
    if (now - lastAutoTranslateTriggerAt < 300) return;
    lastAutoTranslateTriggerAt = now;

    const player = getUnwrappedPlayer();
    const tracks = getAvailableCaptionTracks(player);
    if (tracks.length === 0) {
      showCaptionToast("이 영상에는 원본 자막이 없어 자동 번역을 사용할 수 없습니다");
      return;
    }
    const languages = getAvailableTranslationLanguages(player);

    let modal = document.getElementById("ytb-caption-translate-modal");
    if (!modal) {
      modal = document.createElement("div");
      modal.id = "ytb-caption-translate-modal";
      modal.setAttribute("role", "dialog");
      modal.setAttribute("aria-modal", "true");
      modal.setAttribute("aria-label", "자막 자동 번역 언어 선택");

      const sheet = document.createElement("div");
      sheet.id = "ytb-ct-sheet";

      const header = document.createElement("div");
      header.id = "ytb-ct-header";

      const title = document.createElement("div");
      title.id = "ytb-ct-title";
      title.textContent = "자막 자동 번역";

      const closeBtn = document.createElement("button");
      closeBtn.id = "ytb-ct-close";
      closeBtn.type = "button";
      closeBtn.setAttribute("aria-label", "닫기");
      closeBtn.textContent = "×";
      closeBtn.addEventListener("click", (e) => {
        e.preventDefault();
        e.stopPropagation();
        closeCaptionTranslateModal();
      });

      header.appendChild(title);
      header.appendChild(closeBtn);

      const searchInput = document.createElement("input");
      searchInput.id = "ytb-ct-search";
      searchInput.type = "search";
      searchInput.placeholder = "언어 검색 (예: 한국어, 영어, 일본어)";
      searchInput.autocomplete = "off";

      const listEl = document.createElement("div");
      listEl.id = "ytb-ct-list";

      sheet.appendChild(header);
      sheet.appendChild(searchInput);
      sheet.appendChild(listEl);
      modal.appendChild(sheet);

      modal.addEventListener("click", (e) => {
        if (e.target === modal) {
          closeCaptionTranslateModal();
        }
      });

      const modalHost = document.fullscreenElement || document.body || document.documentElement;
      modalHost.appendChild(modal);
    } else {
      const modalHost = document.fullscreenElement || document.body || document.documentElement;
      if (modalHost && modal.parentElement !== modalHost) {
        modalHost.appendChild(modal);
      }
    }

    const searchInput = modal.querySelector("#ytb-ct-search");
    const listEl = modal.querySelector("#ytb-ct-list");

    const renderList = (query) => {
      const q = (query || "").trim().toLowerCase();
      listEl.textContent = "";
      let count = 0;
      for (let i = 0; i < languages.length; i++) {
        const lang = languages[i];
        if (
          q &&
          lang.languageName.toLowerCase().indexOf(q) === -1 &&
          lang.languageCode.toLowerCase().indexOf(q) === -1
        ) {
          continue;
        }
        count++;
        const btn = document.createElement("button");
        btn.type = "button";
        btn.className = "ytb-ct-item";
        btn.textContent = lang.languageName;
        btn.addEventListener("click", (e) => {
          e.preventDefault();
          e.stopPropagation();
          applyCaptionAutoTranslate(lang);
        });
        listEl.appendChild(btn);
      }
      if (count === 0) {
        const empty = document.createElement("div");
        empty.className = "ytb-ct-empty";
        empty.textContent = "일치하는 언어가 없습니다";
        listEl.appendChild(empty);
      }
    };

    if (searchInput) {
      searchInput.value = "";
      searchInput.oninput = () => renderList(searchInput.value);
    }
    renderList("");
    modal.setAttribute("data-ytb-visible", "true");

    // Reset the source <select> away from the stuck auto-translate option if needed
    // so re-selecting "자동 번역" later always fires a fresh change event.
    if (sourceSelect && sourceSelect.tagName === "SELECT") {
      setTimeout(() => {
        try {
          if (sourceSelect.selectedIndex >= 0) {
            const opt = sourceSelect.options[sourceSelect.selectedIndex];
            const txt = ((opt && opt.textContent) || "").trim().toLowerCase();
            if (txt.includes("자동 번역") || txt.includes("auto-translate")) {
              const fallbackIdx = Array.from(sourceSelect.options).findIndex((o) => {
                const t = (o.textContent || "").trim().toLowerCase();
                return t && !t.includes("자동 번역") && !t.includes("auto-translate") && !t.includes("사용 안") && t !== "off";
              });
              if (fallbackIdx >= 0) {
                sourceSelect.selectedIndex = fallbackIdx;
              }
            }
          }
        } catch (_) {}
      }, 150);
    }
  }

  function isAutoTranslateLabel(text) {
    if (!text) return false;
    const normalized = text.trim().toLowerCase();
    return (
      normalized === "자동 번역" ||
      normalized.startsWith("자동 번역") ||
      normalized === "auto-translate" ||
      normalized.startsWith("auto-translate")
    );
  }

  function installCaptionAutoTranslateFix() {
    // 1. Intercept <select> change when user chooses "자동 번역" / "Auto-translate" in m.youtube.com settings
    document.addEventListener(
      "change",
      (event) => {
        if (videoOnlyMode || location.pathname !== "/watch") return;
        const sel = event.target;
        if (!sel || sel.tagName !== "SELECT") return;
        const selectedOpt = sel.options && sel.selectedIndex >= 0 ? sel.options[sel.selectedIndex] : null;
        const optText = selectedOpt ? (selectedOpt.textContent || "").trim() : "";
        const optVal = (sel.value || "").toLowerCase();
        if (isAutoTranslateLabel(optText) || optVal === "auto-translate" || optVal === "autotranslate") {
          event.stopImmediatePropagation();
          openCaptionTranslateModal(sel);
        }
      },
      true
    );

    // 2. Intercept custom bottom-sheet / menu item click on "자동 번역" / "Auto-translate"
    document.addEventListener(
      "click",
      (event) => {
        if (videoOnlyMode || location.pathname !== "/watch") return;
        const rawTarget = event.target;
        const target = rawTarget && rawTarget.nodeType === 1 ? rawTarget : rawTarget && rawTarget.parentElement;
        if (!target || typeof target.closest !== "function") return;
        if (target.closest("#ytb-caption-translate-modal")) return;

        const menuItem = target.closest(
          'ytm-menu-service-item-renderer, ytm-menu-item, yt-list-item-view-model, [role="menuitem"], [role="option"], ytm-bottom-sheet-renderer button, ytm-dialog button, .ytp-menuitem'
        );
        if (!menuItem) return;
        const text = (menuItem.textContent || "").trim();
        if (text.length <= 40 && isAutoTranslateLabel(text)) {
          event.preventDefault();
          event.stopPropagation();
          event.stopImmediatePropagation();
          openCaptionTranslateModal(null);
        }
      },
      true
    );
  }

  // ---------------------------------------------------------------------------
  // 5. Dynamic DOM Tagging (Localized Shorts, Posts, Channel Tabs, Gemini/AI)
  // ---------------------------------------------------------------------------
  function matchesAiText(text) {
    if (!text) return false;
    const normalized = text.trim().toLowerCase();
    return (
      /\bask\b/i.test(normalized) ||
      normalized.includes("질문하기") ||
      normalized === "질문" ||
      normalized.includes("gemini") ||
      normalized.includes("ai 요약") ||
      normalized.includes("ai summary") ||
      normalized.includes("ask about this video")
    );
  }

  function isElementVisible(el) {
    if (!el || el.hidden) return false;
    try {
      const style = window.getComputedStyle(el);
      if (style.display === "none" || style.visibility === "hidden" || style.opacity === "0") {
        return false;
      }
      const rect = el.getBoundingClientRect();
      return rect.width > 0 && rect.height > 0;
    } catch (_) {
      return false;
    }
  }

  function updateSearchOverlayState() {
    const root = document.documentElement;
    if (!root) return;
    const activeEl = document.activeElement;
    const isSearchInputFocused =
      activeEl &&
      activeEl.tagName === "INPUT" &&
      (activeEl.classList.contains("searchbox-input") ||
        activeEl.getAttribute("name") === "search_query" ||
        !!activeEl.closest("ytm-searchbox, form[action*='/results']"));
    let hasVisibleSuggestions = false;
    if (!isSearchInputFocused) {
      const dropdowns = document.querySelectorAll(".searchbox-dropdown, ytm-searchbox-suggestions");
      for (let i = 0; i < dropdowns.length; i++) {
        const el = dropdowns[i];
        if (el.childElementCount > 0 && isElementVisible(el)) {
          hasVisibleSuggestions = true;
          break;
        }
      }
    }
    const isSearchResultsPage = location.pathname.startsWith("/results");
    const hasSearchingTopbar =
      !isSearchResultsPage &&
      !!document.querySelector('ytm-mobile-topbar-renderer[mode="searching"]');
    setRootAttrIfChanged(
      root,
      "data-ytb-searching",
      String(!!(isSearchInputFocused || hasVisibleSuggestions || hasSearchingTopbar))
    );
  }

  // ---------------------------------------------------------------------------
  // 5b. Fullscreen Autonav Endscreen Overlap Guard
  //     Prevents the fullscreen related-videos list / video-title header & close 'X'
  //     from overlapping "N초 후 다음 동영상 재생" when a video finishes in fullscreen.
  // ---------------------------------------------------------------------------
  const AUTONAV_COUNTDOWN_RE =
    /(?:\d+\s*초\s*후\s*다음|다음\s*동영상\s*재생|up\s*next\s*in\s*\d+|next\s*video\s*in\s*\d+)/i;

  function rectsOverlap(a, b, minOverlapPx) {
    const pad = minOverlapPx || 4;
    const xOverlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
    const yOverlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
    return xOverlap > pad && yOverlap > pad;
  }

  function clearFullscreenAutonavState() {
    if (autonavActive) {
      autonavActive = false;
      const root = document.documentElement;
      if (root) setRootAttrIfChanged(root, "data-ytb-autonav-active", "false");
    }
    const tagged = document.querySelectorAll('[data-ytb-autonav-conflict="1"]');
    for (let i = 0; i < tagged.length; i++) {
      tagged[i].removeAttribute("data-ytb-autonav-conflict");
    }
  }

  function isProtectedPlayerAncestor(el, video) {
    if (!el || el === document.documentElement || el === document.body) return true;
    if (el === document.fullscreenElement) return true;
    if (video && (el === video || el.contains(video))) return true;
    const id = el.id || "";
    if (id === "player-container-id" || id === "movie_player" || id === "player") return true;
    const tag = (el.tagName || "").toLowerCase();
    if (tag === "ytm-player" || tag === "ytm-watch") return true;
    if (el.classList && el.classList.contains("html5-video-player")) return true;
    return false;
  }

  function findVisibleAutonavOverlay(searchRoot, video) {
    const knownSelectors =
      'ytm-autonav-bar, .ytm-autonav-endscreen-overlay, .autonav-endscreen-overlay, .autonav-endscreen-container, .ytm-autonav-endscreen, .player-autonav-overlay, .ytp-autonav-endscreen-upnext-container, [class*="autonav-endscreen"], [class*="autonav-overlay"]';
    const knownMatches = searchRoot.querySelectorAll(knownSelectors);
    let autonavRoot = null;
    for (let i = 0; i < knownMatches.length; i++) {
      const candidate = knownMatches[i];
      if (!isProtectedPlayerAncestor(candidate, video) && isElementVisible(candidate)) {
        const rect = candidate.getBoundingClientRect();
        if (rect.width > 120 && rect.height > 80) {
          autonavRoot = candidate;
          break;
        }
      }
    }

    // Find the visible countdown text element near the top of the viewport
    let countdownEl = null;
    let countdownRect = null;
    const textRoot = autonavRoot || searchRoot;
    const textNodes = textRoot.querySelectorAll("h1, h2, h3, h4, span, div, p");
    for (let i = 0; i < textNodes.length; i++) {
      const el = textNodes[i];
      if (el.childElementCount > 2) continue;
      const txt = (el.textContent || "").trim();
      if (txt.length < 6 || txt.length > 60) continue;
      if (!AUTONAV_COUNTDOWN_RE.test(txt)) continue;
      if (!isElementVisible(el)) continue;
      const r = el.getBoundingClientRect();
      if (r.top >= -10 && r.top < 140 && r.height > 8 && r.height < 110) {
        countdownEl = el;
        countdownRect = r;
        break;
      }
    }

    // If known selector didn't match, climb from countdownEl to locate the autonav overlay container
    if (!autonavRoot && countdownEl) {
      let cur = countdownEl.parentElement;
      const minOverlayH = Math.max(120, window.innerHeight * 0.4);
      while (cur && !isProtectedPlayerAncestor(cur, video)) {
        const r = cur.getBoundingClientRect();
        if (r.height >= minOverlayH && r.width >= window.innerWidth * 0.5) {
          const btns = cur.querySelectorAll("button, a[role='button']");
          let hasActionBtn = false;
          for (let b = 0; b < btns.length; b++) {
            const label = ((btns[b].textContent || "") + " " + (btns[b].getAttribute("aria-label") || "")).toLowerCase();
            if (
              label.includes("지금 재생") ||
              label.includes("play now") ||
              label.includes("취소") ||
              label.includes("cancel")
            ) {
              hasActionBtn = true;
              break;
            }
          }
          if (hasActionBtn) {
            autonavRoot = cur;
            break;
          }
        }
        cur = cur.parentElement;
      }
    }

    if (!autonavRoot && !countdownEl) return null;
    if (!autonavRoot && countdownEl) {
      autonavRoot = countdownEl.parentElement || countdownEl;
    }
    return { autonavRoot, countdownEl, countdownRect };
  }

  function syncFullscreenAutonavOverlap() {
    if (videoOnlyMode || location.pathname !== "/watch") {
      clearFullscreenAutonavState();
      return;
    }
    const isFullscreenOrLandscape = !!document.fullscreenElement || window.innerWidth > window.innerHeight;
    const video = getActiveVideo();
    const isAtVideoEnd = !!(
      video &&
      (video.ended ||
        (video.paused && isFinite(video.duration) && video.duration > 1 && video.currentTime >= video.duration - 0.6))
    );

    if (!isFullscreenOrLandscape || !isAtVideoEnd) {
      clearFullscreenAutonavState();
      return;
    }

    const searchRoot = document.fullscreenElement || document.getElementById("player-container-id") || document.body;
    if (!searchRoot) return;

    const found = findVisibleAutonavOverlay(searchRoot, video);
    if (!found || !found.autonavRoot) {
      clearFullscreenAutonavState();
      return;
    }

    const { autonavRoot, countdownRect } = found;
    autonavActive = true;
    const root = document.documentElement;
    if (root) setRootAttrIfChanged(root, "data-ytb-autonav-active", "true");
    hideEndScreenOverlay();

    const vidKey = (extractVideoId() || "") + "@" + Math.round(video.duration || 0);

    const markConflict = (el) => {
      if (!el || el === autonavRoot || el.contains(autonavRoot) || autonavRoot.contains(el)) return;
      if (isProtectedPlayerAncestor(el, video)) return;
      if (el.getAttribute("data-ytb-autonav-conflict") !== "1") {
        el.setAttribute("data-ytb-autonav-conflict", "1");
      }
    };

    // 1. Dismiss/hide known fullscreen related-videos overlays & player top controls
    const knownConflicts = searchRoot.querySelectorAll(
      '.fullscreen-more-videos-overlay, ytm-fullscreen-related-videos-overlay, ytm-fullscreen-related-videos-entry-point, [class*="fullscreen-related"], [class*="related-videos-overlay"], [class*="more-videos-overlay"], ytm-engagement-panel-section-list-renderer, .player-controls-top, .fullscreen-header, .ytm-fullscreen-header'
    );
    for (let i = 0; i < knownConflicts.length; i++) {
      const el = knownConflicts[i];
      if (el === autonavRoot || el.contains(autonavRoot) || autonavRoot.contains(el)) continue;
      if (isProtectedPlayerAncestor(el, video)) continue;
      if (!isElementVisible(el)) continue;
      // Cleanly close an open related-videos / engagement drawer once so YouTube resets its internal state
      if (autonavDrawerDismissedKey !== vidKey && !el.classList.contains("player-controls-top")) {
        const closeBtn = el.querySelector('button[aria-label*="닫기"], button[aria-label*="Close"]');
        if (closeBtn && !autonavRoot.contains(closeBtn) && typeof closeBtn.click === "function") {
          autonavDrawerDismissedKey = vidKey;
          try {
            closeBtn.click();
          } catch (_) {}
        }
      }
      markConflict(el);
    }

    // 2. Geometric & semantic catch-all for any overlapping top-left title bar or duplicate top-right 'X'
    const topHeaderBand = countdownRect || {
      left: 0,
      top: 0,
      right: window.innerWidth * 0.65,
      bottom: 88
    };

    // Find autonav's own top-right close button (if any) for geometric duplicate-'X' detection
    let autonavCloseRect = null;
    const autonavButtons = autonavRoot.querySelectorAll("button, a[role='button']");
    for (let i = 0; i < autonavButtons.length; i++) {
      const r = autonavButtons[i].getBoundingClientRect();
      if (r.top < 110 && r.right > window.innerWidth * 0.75 && r.width > 0 && r.width <= 84 && r.height <= 84) {
        autonavCloseRect = r;
        break;
      }
    }

    const candidates = searchRoot.querySelectorAll("h1, h2, h3, span, div, button");
    for (let i = 0; i < candidates.length; i++) {
      const el = candidates[i];
      if (el === autonavRoot || el.contains(autonavRoot) || autonavRoot.contains(el)) continue;
      if (el.getAttribute("data-ytb-autonav-conflict") === "1" || el.closest('[data-ytb-autonav-conflict="1"]')) continue;
      if (isProtectedPlayerAncestor(el, video)) continue;

      const isBtn = el.tagName === "BUTTON";
      if (!isBtn && el.childElementCount > 3) continue;

      const rect = el.getBoundingClientRect();
      if (rect.width <= 0 || rect.height <= 0 || rect.top > 125 || rect.height > 125) continue;

      let conflicts = false;
      if (isBtn) {
        const isTopRightClose =
          rect.right > window.innerWidth * 0.72 &&
          rect.width <= 84 &&
          rect.height <= 84 &&
          (autonavCloseRect
            ? Math.abs(rect.top - autonavCloseRect.top) < 40 && Math.abs(rect.right - autonavCloseRect.right) < 90
            : ((el.getAttribute("aria-label") || "").toLowerCase().includes("닫기") ||
                (el.getAttribute("aria-label") || "").toLowerCase().includes("close")));
        if (isTopRightClose && isElementVisible(el)) {
          if (autonavDrawerDismissedKey !== vidKey) {
            autonavDrawerDismissedKey = vidKey;
            try {
              el.click();
            } catch (_) {}
          }
          conflicts = true;
        }
      } else {
        const txt = (el.textContent || "").trim();
        if (txt.length >= 2 && rectsOverlap(rect, topHeaderBand, 4) && isElementVisible(el)) {
          conflicts = true;
        }
      }

      if (conflicts) {
        // Climb up to the header bar container (height < 130px) without ever touching autonavRoot or player root
        let target = el;
        let cur = el.parentElement;
        for (let d = 0; d < 4 && cur; d++) {
          if (cur === autonavRoot || cur.contains(autonavRoot) || isProtectedPlayerAncestor(cur, video)) break;
          const pr = cur.getBoundingClientRect();
          if (pr.height > 135) break;
          target = cur;
          cur = cur.parentElement;
        }
        markConflict(target);
      }
    }
  }

  function scheduleFullscreenAutonavCheck() {
    clearTimeout(autonavCheckTimer);
    autonavCheckTimer = setTimeout(syncFullscreenAutonavOverlap, 60);
  }

  function safeButtonWrapper(btn) {
    const candidate = btn.closest("yt-button-view-model, ytm-button-renderer, button-view-model");
    if (!candidate) return btn;
    return candidate.querySelectorAll("button").length <= 1 ? candidate : btn;
  }

  function findCommentTeaserCard(startEl) {
    let cur = startEl;
    let best = null;
    for (let depth = 0; depth < 7 && cur && cur !== document.body; depth++) {
      const tag = (cur.tagName || "").toLowerCase();
      // NEVER climb into the watch metadata container that holds Subscribe / Action Bar!
      if (
        tag === "ytm-slim-video-metadata-section-renderer" ||
        tag === "ytm-item-section-renderer" ||
        tag === "ytm-single-column-watch-next-results-renderer" ||
        tag === "main" ||
        cur.querySelector("ytm-slim-video-action-bar-renderer, ytm-subscribe-button-renderer, video")
      ) {
        break;
      }
      if (
        tag.includes("comment") ||
        tag.includes("carousel") ||
        tag.includes("teaser") ||
        tag === "ytm-engagement-panel-section-list-renderer"
      ) {
        best = cur;
      }
      cur = cur.parentElement;
    }
    return best;
  }

  let adMutedForSkip = false;

  function skipResidualAdIfAny() {
    if (settings.showAdVideos) return;
    try {
      const playerEl = document.getElementById("movie_player") || document.querySelector(".html5-video-player");
      if (!playerEl) return;
      const isAd =
        playerEl.classList.contains("ad-showing") ||
        playerEl.classList.contains("ad-interrupting");
      if (!isAd) {
        if (adMutedForSkip) {
          const video = getActiveVideo();
          if (video) {
            video.muted = false;
          }
          adMutedForSkip = false;
        }
        return;
      }
      markAdPrunedForVideo(extractVideoId() || "");
      sendDebugEvent("WARN", "AD", "광고 슬롯 감지 → 즉시 스킵 시도", "ad_skip", false);

      const skipBtn = document.querySelector(
        ".ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, button.ytp-ad-skip-button-modern"
      );
      if (skipBtn && typeof skipBtn.click === "function") {
        skipBtn.click();
      }
      const video = getActiveVideo();
      if (video && isFinite(video.duration) && video.duration > 0 && video.currentTime < video.duration - 0.1) {
        if (!video.muted) {
          video.muted = true;
          adMutedForSkip = true;
        }
        video.currentTime = video.duration;
      }
    } catch (_) {}
  }

  function scanAndTagDom() {
    domScanScheduled = false;
    applyRootAttributes();
    updateSearchOverlayState();
    injectTopbarSettingsButton();
    skipResidualAdIfAny();
    bindVideoElement();
    if (document.fullscreenElement || window.innerWidth > window.innerHeight) {
      syncFullscreenAutonavOverlap();
    }

    const pageType = detectPageType();
    // While a watch video is still buffering its first frames, defer heavy full-page DOM scans
    // so YouTube's MSE/DASH player gets full main-thread priority!
    const watchVideo = pageType === "watch" ? document.querySelector("video") : null;
    const isInitialVideoBuffering = !!(watchVideo && watchVideo.readyState < 3 && watchVideo.currentTime < 0.5);

    if (pageType !== "watch") {
      document.querySelectorAll("ytm-pivot-bar-item-renderer").forEach((item) => {
        if (item.dataset.ytbNavScanned === "1") return;
        item.dataset.ytbNavScanned = "1";
        const text = (item.textContent || "").trim().toLowerCase();
        if (text === "shorts" || text === "쇼츠") {
          item.setAttribute("data-ytb-shorts-nav", "1");
        }
      });

      // Use persistent data-ytb-shorts="1" attribute (YouTube's Polymer/Lit engine resets className,
      // which caused Shorts to disappear & reappear repeatedly in Search results!)
      document
        .querySelectorAll('a[href*="/shorts/"], ytm-shorts-lockup-view-model, ytm-shorts-lockup-view-model-v2')
        .forEach((node) => {
          if (node.dataset.ytbShortScanned === "1") return;
          node.dataset.ytbShortScanned = "1";
          // Never hide community posts that happen to embed or link to a Short
          if (
            node.closest(
              "ytm-backstage-post-thread-renderer, ytm-backstage-post-renderer, ytm-shared-post-renderer, ytm-post-shelf-renderer"
            )
          ) {
            return;
          }
          const container = node.closest(
            "ytm-reel-shelf-renderer, reel-shelf-renderer, ytm-rich-section-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer, ytm-rich-item-renderer, grid-shelf-view-model"
          );
          if (container) {
            if (
              container.querySelector(
                "ytm-backstage-post-thread-renderer, ytm-backstage-post-renderer, ytm-shared-post-renderer, ytm-post-shelf-renderer"
              )
            ) {
              return;
            }
            if (container.getAttribute("data-ytb-shorts") !== "1") {
              container.setAttribute("data-ytb-shorts", "1");
            }
          }
        });

      // Only hide the post card itself (NEVER hide parent ytm-item-section-renderer containing normal videos!)
      document.querySelectorAll("ytm-backstage-post-thread-renderer, ytm-backstage-post-renderer, ytm-post-shelf-renderer").forEach((post) => {
        if (post.dataset.ytbPostScanned === "1") return;
        post.dataset.ytbPostScanned = "1";
        const container = post.closest("ytm-rich-item-renderer") || post;
        if (container.getAttribute("data-ytb-post") !== "1") {
          container.setAttribute("data-ytb-post", "1");
        }
      });
    }

    if (pageType === "channel") {
      document.querySelectorAll("yt-tab-shape, a.scbrr-tab, tp-yt-paper-tab, [role='tab']").forEach((tab) => {
        if (tab.dataset.ytbTabScanned === "1") return;
        tab.dataset.ytbTabScanned = "1";
        const text = (tab.textContent || "").trim().toLowerCase();
        if (text === "shorts" || text === "쇼츠") {
          tab.setAttribute("data-ytb-channel-shorts-tab", "1");
        } else if (text === "게시물" || text === "커뮤니티" || text === "posts" || text === "community") {
          tab.setAttribute("data-ytb-channel-posts-tab", "1");
        }
      });
    }

    // 5d. Fast & tag-agnostic Comments teaser / carousel hiding on /watch page
    if (settings.hideComments && pageType === "watch") {
      document.querySelectorAll(
        "ytm-comments-entry-point-teaser-renderer, ytm-comments-entry-point-header-renderer, ytm-comment-section-renderer"
      ).forEach((el) => {
        if (el.dataset.ytbCommentScanned === "1") return;
        el.dataset.ytbCommentScanned = "1";
        el.classList.add("ytb-hidden-comments");
        const card = findCommentTeaserCard(el);
        if (card) card.classList.add("ytb-hidden-comments");
      });

      // Scan ONLY unchecked headings & attributed-string spans (<0.5ms) to catch any new YouTube carousel/card wrapper
      const watchRoot =
        document.querySelector("ytm-single-column-watch-next-results-renderer") ||
        document.querySelector("ytm-watch");
      if (watchRoot) {
        watchRoot.querySelectorAll("h2, h3, span.yt-core-attributed-string").forEach((el) => {
          if (el.dataset.ytbCommentChecked === "1") return;
          el.dataset.ytbCommentChecked = "1";
          if (el.closest(".ytb-hidden-comments")) return;
          const text = (el.textContent || "").trim();
          if (!/^(댓글|Comments)(\s*[\d.,만천억KM]+)?$/i.test(text)) return;
          const card = findCommentTeaserCard(el);
          if (card) {
            card.classList.add("ytb-hidden-comments");
          } else {
            // Walk up 3 levels max as safe fallback without touching action bar or subscribe button
            let p = el.parentElement;
            for (let i = 0; i < 4 && p && p !== watchRoot; i++) {
              if (p.querySelector("ytm-subscribe-button-renderer, ytm-slim-video-action-bar-renderer, video")) break;
              if (p.parentElement && p.parentElement.tagName.toLowerCase() === "ytm-item-section-renderer") {
                p.classList.add("ytb-hidden-comments");
                break;
              }
              p = p.parentElement;
            }
          }
        });
      }
    }

    // 5d-2. Hide Shorts right-side comment button (+ its count label wrapper) when hideComments is ON
    if (settings.hideComments && location.pathname.startsWith("/shorts/")) {
      document
        .querySelectorAll(
          'ytm-reel-player-overlay-renderer button, reel-player-overlay-renderer button, reel-action-bar-view-model button, .reel-player-overlay-actions button, .reel-player-overlay-actions a[role="button"]'
        )
        .forEach((btn) => {
          const aria = (btn.getAttribute("aria-label") || "").trim().toLowerCase();
          const title = (btn.getAttribute("title") || "").trim().toLowerCase();
          if (!aria.includes("댓글") && !aria.includes("comment") && !title.includes("댓글") && !title.includes("comment")) {
            return;
          }
          const wrapper =
            btn.closest("#comments-button") ||
            btn.closest("yt-button-view-model, ytm-button-renderer, button-view-model, label") ||
            btn;
          if (wrapper && wrapper.querySelectorAll("button").length <= 1) {
            wrapper.setAttribute("data-ytb-hidden-comment", "1");
          } else {
            btn.setAttribute("data-ytb-hidden-comment", "1");
          }
        });
    }

    // 5e. Gemini / AI button hiding on /watch page (scoped to metadata/action bar for speed!)
    if (!isInitialVideoBuffering && settings.hideAiFeatures && pageType === "watch") {
      const aiScope =
        document.querySelector("ytm-slim-video-metadata-section-renderer") ||
        document.querySelector("ytm-single-column-watch-next-results-renderer");
      if (aiScope) {
        aiScope.querySelectorAll('button, a[role="button"]').forEach((btn) => {
          if (btn.dataset.ytbAiChecked === "1") return;
          btn.dataset.ytbAiChecked = "1";
          if (
            btn.closest(
              "ytm-subscribe-button-renderer, like-button-view-model, dislike-button-view-model, ytm-segmented-like-dislike-button-renderer, segmented-like-dislike-button-view-model"
            )
          ) {
            return;
          }
          const ownAria = (btn.getAttribute("aria-label") || "").trim();
          const title = (btn.getAttribute("title") || "").trim();
          const rawText = (btn.textContent || "").trim();
          const shortText = rawText.length <= 24 ? rawText : "";
          const label = (ownAria + " " + title + " " + shortText).trim().toLowerCase();
          if (
            !label ||
            label.includes("좋아") ||
            label.includes("마음에") ||
            label.includes("싫어") ||
            label.includes("공유") ||
            label.includes("구독") ||
            label.includes("옵션") ||
            label.includes("더보기") ||
            /\b(like|dislike|share|subscribe|more)\b/.test(label)
          ) {
            return;
          }
          if (matchesAiText(label)) {
            safeButtonWrapper(btn).classList.add("ytb-hidden-ai");
          }
        });
      }
    }

    if (settings.hideAiFeatures) {
      document.querySelectorAll(
        "ytm-expandable-metadata-renderer, ytm-structured-description-content-renderer ytm-video-description-infocards-section-renderer"
      ).forEach((card) => {
        if (card.dataset.ytbAiCardScanned === "1") return;
        card.dataset.ytbAiCardScanned = "1";
        const text = (card.textContent || "").toLowerCase();
        if (text.includes("ai 요약") || text.includes("ai summary") || text.includes("gemini")) {
          card.classList.add("ytb-hidden-ai");
        }
      });
    }

    if (settings.hidePopupsAndShopping) {
      // Dismiss YouTube Premium trial popups & tag shopping/product shelves
      document.querySelectorAll("ytm-mealbar-promo-renderer, ytm-upsell-dialog-renderer, yt-mealbar-promo-renderer").forEach((promo) => {
        if (promo.getAttribute("data-ytb-promo-popup") !== "1") {
          promo.setAttribute("data-ytb-promo-popup", "1");
        }
      });
      document.querySelectorAll("ytm-dialog, tp-yt-paper-dialog").forEach((dlg) => {
        if (dlg.dataset.ytbPromoChecked === "1") return;
        const txt = (dlg.textContent || "").toLowerCase();
        if (
          (txt.includes("youtube premium") || txt.includes("프리미엄")) &&
          (txt.includes("무료") || txt.includes("체험") || txt.includes("try it free") || txt.includes("month free") || txt.includes("광고 없이"))
        ) {
          dlg.dataset.ytbPromoChecked = "1";
          const btns = dlg.querySelectorAll("button, a[role='button']");
          let dismissed = false;
          for (let i = 0; i < btns.length; i++) {
            const b = btns[i];
            const label = ((b.getAttribute("aria-label") || "") + " " + (b.textContent || "")).trim().toLowerCase();
            if (
              label.length <= 32 &&
              (label.includes("닫기") ||
                label.includes("아니요") ||
                label.includes("나중에") ||
                label.includes("건너뛰기") ||
                label.includes("no thanks") ||
                label.includes("not now") ||
                label.includes("dismiss") ||
                label.includes("close"))
            ) {
              try {
                b.click();
                dismissed = true;
              } catch (_) {}
              break;
            }
          }
          // Only hide dialog directly if dismissal succeeded (never orphan a fullscreen modal backdrop)
          if (dismissed) {
            dlg.setAttribute("data-ytb-promo-popup", "1");
          }
        }
      });
      if (pageType === "watch") {
        document.querySelectorAll(
          "ytm-product-carousel-renderer, ytm-merch-shelf-renderer, ytm-shopping-carousel-renderer, ytm-product-details-unit-renderer"
        ).forEach((shop) => {
          if (shop.getAttribute("data-ytb-shopping") !== "1") {
            shop.setAttribute("data-ytb-shopping", "1");
          }
        });
      }
    }

    fetchSponsorSegmentsForCurrentVideo();
    if (pageType === "watch") {
      fetchDislikesForCurrentVideo();
    }
    tryOpenHomeSearchIfRequested(0);
  }

  // ---------------------------------------------------------------------------
  // 5f. Real-Time Video Loading & Error Debug Telemetry (Active only when enabled)
  // ---------------------------------------------------------------------------
  let debugLoadStartTime = performance.now();
  let debugTracedVideoId = "";
  let debugStatsTimer = null;
  let debugResourceObserver = null;
  let debugVideoPlaybackCountForTrace = 0;

  // Guard against delayed-load (~5-10s SABR/ad backoff) causing video to start at ~10s instead of 0:00
  let delayedStartVideoId = "";
  let delayedStartNavAt = 0;
  let delayedStartHandled = false;
  let userSeekedCurrentVideo = false;

  // ---------------------------------------------------------------------------
  // 5g. Ad-Block Delay / Loading Wait Indicator Badge (Option A)
  //     Shows a subtle pill badge on the player when /watch takes >= 1.5s to start
  //     so the user immediately knows ad-block backoff vs. normal buffering.
  // ---------------------------------------------------------------------------
  let adWaitVideoId = "";
  let adWaitStartAt = 0;
  let adWaitTimer = null;
  let adWaitResolved = false;

  function ensureAdWaitBadgeElement() {
    let badge = document.getElementById("ytb-ad-wait-badge");
    const playerHost = getOverlayPlayerHost();
    const targetParent = playerHost || document.body || document.documentElement;
    if (!targetParent) return null;
    if (!badge) {
      badge = document.createElement("div");
      badge.id = "ytb-ad-wait-badge";
      badge.setAttribute("role", "status");
      badge.setAttribute("aria-live", "polite");
      badge.setAttribute("data-ytb-visible", "false");
      const titleLine = document.createElement("div");
      titleLine.id = "ytb-ad-wait-title";
      const subLine = document.createElement("div");
      subLine.id = "ytb-ad-wait-sub";
      badge.appendChild(titleLine);
      badge.appendChild(subLine);
    }
    if (badge.parentElement !== targetParent) {
      targetParent.appendChild(badge);
    }
    badge.setAttribute("data-ytb-host", playerHost ? "player" : "body");
    return badge;
  }

  function hideAdWaitBadge() {
    try {
      const badge = document.getElementById("ytb-ad-wait-badge");
      if (badge) {
        badge.setAttribute("data-ytb-visible", "false");
      }
    } catch (_) {}
  }

  function stopAdDelayMonitor() {
    adWaitResolved = true;
    if (adWaitTimer) {
      clearInterval(adWaitTimer);
      adWaitTimer = null;
    }
    hideAdWaitBadge();
  }

  function isAdPrunedForVideo(vid) {
    if (vid && adPrunedVideoIds.has(vid)) return true;
    if (lastAdPrunedAt > 0 && Math.abs(adWaitStartAt - lastAdPrunedAt) < 4500) return true;
    return false;
  }

  function updateAdWaitBadge() {
    if (adWaitResolved || videoOnlyMode || location.pathname !== "/watch" || settings.showAdVideos || !settings.showAdWaitBadge) {
      stopAdDelayMonitor();
      return;
    }
    const curVid = extractVideoId() || "";
    if (!curVid || (adWaitVideoId && curVid !== adWaitVideoId)) {
      stopAdDelayMonitor();
      return;
    }
    const video = getActiveVideo();
    if (video && !video.paused && !video.ended && video.readyState >= 3 && video.currentTime > 0.05) {
      stopAdDelayMonitor();
      return;
    }
    const elapsedSec = (performance.now() - adWaitStartAt) / 1000;
    if (elapsedSec > 35) {
      // Safety cap (e.g. autoplay blocked or user never started playback)
      stopAdDelayMonitor();
      return;
    }
    if (elapsedSec < 1.5) {
      return;
    }
    const badge = ensureAdWaitBadgeElement();
    if (!badge) return;
    const displaySec = Math.max(1, Math.floor(elapsedSec));
    const isAdWait = isAdPrunedForVideo(curVid);
    badge.setAttribute("data-ytb-wait-kind", isAdWait ? "ad" : "load");
    const titleEl = badge.querySelector("#ytb-ad-wait-title");
    const subEl = badge.querySelector("#ytb-ad-wait-sub");
    if (titleEl && subEl) {
      titleEl.textContent = isAdWait
        ? "광고 차단 중 · " + displaySec + "초"
        : "불러오는 중 · " + displaySec + "초";
      subEl.textContent = isAdWait
        ? (displaySec <= 10 ? "최대 15~20초 소요" : "긴 광고 건너뛰는 중...")
        : "";
    }
    badge.setAttribute("data-ytb-visible", "true");
  }

  function startAdDelayMonitor(vid) {
    if (location.pathname !== "/watch" || !vid || settings.showAdVideos || !settings.showAdWaitBadge) {
      stopAdDelayMonitor();
      return;
    }
    const existingVideo = getActiveVideo();
    if (
      existingVideo &&
      !existingVideo.paused &&
      !existingVideo.ended &&
      existingVideo.readyState >= 3 &&
      existingVideo.currentTime > 0.05 &&
      adWaitVideoId === vid
    ) {
      stopAdDelayMonitor();
      return;
    }
    if (adWaitVideoId === vid && adWaitTimer && !adWaitResolved) {
      return;
    }
    stopAdDelayMonitor();
    adWaitVideoId = vid;
    adWaitStartAt = performance.now();
    adWaitResolved = false;
    adWaitTimer = setInterval(updateAdWaitBadge, 250);
  }

  function hasExplicitStartTimeInUrl() {
    try {
      const params = new URLSearchParams(location.search);
      const t = params.get("t") || params.get("start");
      if (t && parseFloat(t) > 0) return true;
      if (location.hash && /t=\d+/i.test(location.hash)) return true;
    } catch (_) {}
    return false;
  }

  function resetDelayedStartTracker(vid) {
    if (!vid) return;
    delayedStartVideoId = vid;
    delayedStartNavAt = performance.now();
    delayedStartHandled = false;
    userSeekedCurrentVideo = false;
  }

  function fixDelayedStartOffsetIfNeeded(video) {
    if (!video || delayedStartHandled || location.pathname !== "/watch") return;
    const vid = extractVideoId() || "";
    if (!vid || vid !== delayedStartVideoId) return;
    if (hasExplicitStartTimeInUrl() || userSeekedCurrentVideo || sponsorSkippedIds.size > 0) {
      delayedStartHandled = true;
      return;
    }
    // Only reset start offset when an ad was actually pruned for this video so
    // legitimate logged-in watch-history resume positions are preserved.
    if (!isAdPrunedForVideo(vid)) {
      delayedStartHandled = true;
      return;
    }
    const elapsedMs = performance.now() - delayedStartNavAt;
    const cur = video.currentTime;
    const dur = video.duration;
    if (elapsedMs >= 3000 && isFinite(cur) && cur >= 2.0 && cur <= 30.0 && (!isFinite(dur) || dur > 35)) {
      delayedStartHandled = true;
      try {
        video.currentTime = 0;
        sendDebugEvent(
          "STAGE",
          "FIX",
          "지연 로딩 후 0:00 시작 보정 (" + cur.toFixed(1) + "s → 0.0s)",
          "",
          false
        );
      } catch (_) {}
    } else if (isFinite(cur) && cur < 2.0) {
      delayedStartHandled = true;
    }
  }

  function getDebugElapsedMs() {
    return Math.max(0, Math.round(performance.now() - debugLoadStartTime));
  }

  function sendDebugEvent(level, tag, message, stage, resetTimeline) {
    if (!settings.debugOverlayEnabled) return;
    try {
      browser.runtime.sendMessage({
        type: "DEBUG_EVENT",
        level: level || "INFO",
        tag: tag || "JS",
        message: String(message || ""),
        stage: stage || "",
        elapsedMs: getDebugElapsedMs(),
        videoId: extractVideoId() || "",
        resetTimeline: !!resetTimeline
      }).catch(() => {});
    } catch (_) {}
  }

  function startVideoLoadTrace(reason) {
    const vid = extractVideoId() || "";
    if (!vid) return;
    debugLoadStartTime = performance.now();
    debugTracedVideoId = vid;
    debugVideoPlaybackCountForTrace = 0;
    resetDelayedStartTracker(vid);
    startAdDelayMonitor(vid);
    sendDebugEvent(
      "STAGE",
      "LOAD",
      "영상 로딩 시작 (" + reason + ") id=" + vid,
      "nav_start",
      true
    );
  }

  function sendDebugStatsSnapshot() {
    if (!settings.debugOverlayEnabled) return;
    try {
      const video = getActiveVideo();
      const playerEl = document.getElementById("movie_player") || document.querySelector(".html5-video-player");
      const isAd = !!(playerEl && (playerEl.classList.contains("ad-showing") || playerEl.classList.contains("ad-interrupting")));
      let bufferedSec = 0;
      if (video && video.buffered && video.buffered.length > 0) {
        const cur = video.currentTime || 0;
        for (let i = 0; i < video.buffered.length; i++) {
          if (video.buffered.start(i) <= cur + 0.5 && video.buffered.end(i) >= cur) {
            bufferedSec = Math.max(0, video.buffered.end(i) - cur);
            break;
          }
        }
      }
      const res =
        video && video.videoWidth > 0 && video.videoHeight > 0
          ? video.videoWidth + "x" + video.videoHeight
          : "-";
      browser.runtime.sendMessage({
        type: "DEBUG_STATS",
        videoId: extractVideoId() || "",
        resolution: res,
        readyState: video ? video.readyState : 0,
        networkState: video ? video.networkState : 0,
        bufferedSeconds: Number(bufferedSec.toFixed(1)),
        isAdShowing: isAd
      }).catch(() => {});
    } catch (_) {}
  }

  function syncDebugStatsPolling() {
    if (settings.debugOverlayEnabled) {
      if (!debugStatsTimer) {
        debugStatsTimer = setInterval(sendDebugStatsSnapshot, 1000);
      }
      if (!debugResourceObserver && typeof PerformanceObserver === "function") {
        try {
          debugResourceObserver = new PerformanceObserver((list) => {
            if (!settings.debugOverlayEnabled) return;
            const entries = list.getEntries();
            for (let i = 0; i < entries.length; i++) {
              const entry = entries[i];
              const name = entry && entry.name ? entry.name : "";
              if (!name) continue;
              const dur = Math.round(entry.duration || 0);
              if (name.indexOf("/youtubei/v1/player") !== -1) {
                sendDebugEvent("INFO", "NET", "API player 응답 " + dur + "ms", "", false);
              } else if (name.indexOf("/youtubei/v1/get_watch") !== -1) {
                sendDebugEvent("INFO", "NET", "API get_watch 응답 " + dur + "ms", "", false);
              } else if (
                name.indexOf("googlevideo.com/videoplayback") !== -1 &&
                debugVideoPlaybackCountForTrace < 3
              ) {
                debugVideoPlaybackCountForTrace++;
                const isAudio = name.indexOf("mime=audio") !== -1 ? "audio" : "video";
                const status = typeof entry.responseStatus === "number" ? entry.responseStatus : -1;
                const bytes = typeof entry.transferSize === "number" ? entry.transferSize : -1;
                const flags = [];
                if (name.indexOf("oad=") !== -1) flags.push("oad");
                if (name.indexOf("sabr=") !== -1) flags.push("sabr");
                if (name.indexOf("adformat=") !== -1) flags.push("adformat");
                const ctierMatch = name.match(/[?&]ctier=([^&]+)/);
                if (ctierMatch) flags.push("ctier=" + ctierMatch[1]);
                const rnMatch = name.match(/[?&]rn=([^&]+)/);
                if (rnMatch) flags.push("rn=" + rnMatch[1]);
                const itagMatch = name.match(/[?&]itag=([^&]+)/);
                if (itagMatch) flags.push("itag=" + itagMatch[1]);
                const flagStr = flags.length > 0 ? " [" + flags.join(",") + "]" : "";
                sendDebugEvent(
                  "INFO",
                  "NET",
                  "스트림(" + isAudio + ") " + dur + "ms st=" + status + " b=" + bytes + flagStr,
                  "",
                  false
                );
              }
            }
          });
          debugResourceObserver.observe({ entryTypes: ["resource"] });
        } catch (_) {}
      }
      sendDebugStatsSnapshot();
    } else {
      if (debugStatsTimer) {
        clearInterval(debugStatsTimer);
        debugStatsTimer = null;
      }
      if (debugResourceObserver) {
        try {
          debugResourceObserver.disconnect();
        } catch (_) {}
        debugResourceObserver = null;
      }
    }
  }

  function installDebugErrorHooks() {
    window.addEventListener("error", (ev) => {
      if (!settings.debugOverlayEnabled) return;
      const msg = (ev && ev.message) ? ev.message : "Unknown JS error";
      sendDebugEvent("ERROR", "JS_ERR", msg.slice(0, 140), "", false);
    });
    window.addEventListener("unhandledrejection", (ev) => {
      if (!settings.debugOverlayEnabled) return;
      const reason = ev && ev.reason ? (ev.reason.message || String(ev.reason)) : "Unhandled rejection";
      sendDebugEvent("ERROR", "PROMISE", reason.slice(0, 140), "", false);
    });
  }

  function scheduleDomScan() {
    if (domScanScheduled) return;
    domScanScheduled = true;
    const watchVideo = location.pathname === "/watch" ? document.querySelector("video") : null;
    const delay = watchVideo && watchVideo.readyState < 3 ? 750 : 450;
    setTimeout(scanAndTagDom, delay);
  }

  // ---------------------------------------------------------------------------
  // 6. Video Element Hooks & Native Commands (NO pause/play fighting loop!)
  // ---------------------------------------------------------------------------
  function getActiveVideo() {
    const videos = Array.from(document.querySelectorAll("video"));
    if (videos.length === 0) return null;
    const playing = videos.find((v) => !v.paused && !v.ended && v.readyState >= 2);
    if (playing) return playing;
    return videos.find((v) => v.src || v.currentSrc) || videos[0];
  }

  function reportVideoState(video) {
    try {
      const activeVideo = video || getActiveVideo();
      const isShorts = location.pathname.startsWith("/shorts/");
      const isWatch = location.pathname === "/watch" || isShorts;
      const titleEl =
        document.querySelector("h2.slim-video-information-title") ||
        document.querySelector(".slim-video-metadata-header h2") ||
        document.querySelector(".reel-player-header-renderer h2") ||
        document.querySelector("h1.ytd-watch-metadata");
      const title = titleEl ? titleEl.textContent.trim() : document.title.replace(/ - YouTube$/, "");
      browser.runtime.sendMessage({
        type: "VIDEO_STATE",
        isWatchPage: isWatch,
        isShortsPage: isShorts,
        isPlaying: activeVideo ? !activeVideo.paused && !activeVideo.ended : false,
        explicitlyPausedByUser: !!explicitlyPausedByUser,
        title: title,
        videoId: extractVideoId() || "",
        durationSeconds: activeVideo && isFinite(activeVideo.duration) ? activeVideo.duration : 0,
        positionSeconds: activeVideo && isFinite(activeVideo.currentTime) ? activeVideo.currentTime : 0,
        url: location.href
      }).catch(() => {});
    } catch (_) {}
  }

  let lastShortsAutoNextAt = 0;
  let lastShortsAutoNextVideoId = "";
  let lastShortsTimeByVideo = {};

  function advanceToNextShort() {
    const now = Date.now();
    const vid = extractVideoId() || location.pathname;
    if (now - lastShortsAutoNextAt < 1400) return;
    if (lastShortsAutoNextVideoId === vid && now - lastShortsAutoNextAt < 4000) return;
    lastShortsAutoNextAt = now;
    lastShortsAutoNextVideoId = vid;

    try {
      // 1. Try YouTube's built-in next-short button if present
      const nextBtn = document.querySelector(
        '#navigation-button-down button, button[aria-label*="다음 동영상"], button[aria-label*="Next video"]'
      );
      if (nextBtn && typeof nextBtn.click === "function") {
        nextBtn.click();
        return;
      }

      // 2. Scroll the vertical Shorts reel container by one full viewport height
      const activeVideo = getActiveVideo();
      let scroller =
        document.getElementById("shorts-container") ||
        document.querySelector("ytm-shorts-page-renderer, ytm-shorts, .reel-video-in-sequence")?.parentElement ||
        null;

      if (activeVideo && !scroller) {
        let cur = activeVideo.parentElement;
        while (cur && cur !== document.body) {
          if (cur.scrollHeight > cur.clientHeight + 80) {
            scroller = cur;
            break;
          }
          cur = cur.parentElement;
        }
      }

      if (scroller && typeof scroller.scrollBy === "function" && scroller.scrollHeight > scroller.clientHeight + 50) {
        scroller.scrollBy({ top: scroller.clientHeight || window.innerHeight, behavior: "smooth" });
      } else {
        window.scrollBy({ top: window.innerHeight, behavior: "smooth" });
      }

      // 3. Also dispatch ArrowDown as a lightweight fallback for Shorts keyboard navigation
      window.dispatchEvent(
        new KeyboardEvent("keydown", {
          key: "ArrowDown",
          code: "ArrowDown",
          keyCode: 40,
          which: 40,
          bubbles: true
        })
      );
    } catch (_) {}
  }

  function checkShortsAutoNext(video) {
    if (!settings.autoNextShorts || videoOnlyMode) return;
    if (!location.pathname.startsWith("/shorts/")) return;
    if (!video || video.paused || !isFinite(video.duration) || video.duration < 1.5) return;

    const vid = extractVideoId() || location.pathname;
    if (Object.keys(lastShortsTimeByVideo).length > 50) {
      lastShortsTimeByVideo = {};
    }
    const prevTime = lastShortsTimeByVideo[vid] || 0;
    const curTime = video.currentTime;
    lastShortsTimeByVideo[vid] = curTime;

    const reachedEnd = curTime >= video.duration - 0.25;
    const justLooped = prevTime >= video.duration - 1.2 && curTime < 0.8;
    if (reachedEnd || justLooped) {
      advanceToNextShort();
    }
  }

  function bindVideoElement() {
    document.querySelectorAll("video").forEach((video) => {
      if (video.dataset.ytbBound === "true") return;
      video.dataset.ytbBound = "true";
      sendDebugEvent("STAGE", "VIDEO", "<video> 요소 마운트 (ready=" + video.readyState + ")", "video_mount", false);

      const triggerQuality = () => {
        const vid = extractVideoId();
        if (vid && vid !== lastAppliedVideoId) {
          lastAppliedVideoId = vid;
          applyPreferredQuality(0);
        }
      };

      video.addEventListener("loadstart", () => {
        explicitlyPausedByUser = false;
        transitionAutoResumeCount = 0;
        clearFullscreenAutonavState();
        autonavDrawerDismissedKey = "";
        invalidateContentBoxCache();
        const vid = extractVideoId() || "";
        if (vid && vid !== debugTracedVideoId) {
          startVideoLoadTrace("loadstart");
        }
        sendDebugEvent("STAGE", "VIDEO", "스트림 요청 시작 (loadstart)", "loadstart", false);
      });
      video.addEventListener("loadedmetadata", () => {
        invalidateContentBoxCache();
        triggerQuality();
        applyDefaultPlaybackSpeed(video, false);
        applySingleVideoLoop(video);
        reportVideoState(video);
        fetchEndScreenForCurrentVideo(false);
        fetchDislikesForCurrentVideo();
        const res = video.videoWidth + "x" + video.videoHeight;
        sendDebugEvent("STAGE", "VIDEO", "메타데이터 수신 (" + res + ")", "loadedmetadata", false);
        sendDebugStatsSnapshot();
      });
      video.addEventListener("loadeddata", () => {
        sendDebugEvent("STAGE", "VIDEO", "첫 프레임 디코딩 완료 (loadeddata)", "loadeddata", false);
        fixDelayedStartOffsetIfNeeded(video);
      });
      video.addEventListener("durationchange", () => reportVideoState(video));
      video.addEventListener("seeking", () => {
        if (Date.now() - lastUserGestureTime < 1500) {
          userSeekedCurrentVideo = true;
        }
      });
      video.addEventListener("seeked", () => reportVideoState(video));
      video.addEventListener("canplay", () => {
        triggerQuality();
        sendDebugEvent("STAGE", "VIDEO", "재생 준비 완료 (canplay)", "canplay", false);
        // When YouTube auto-advances to the next video while in PiP / Mini Player / Background Audio,
        // unfocused autoplay policy can leave the new video paused on a black frame.
        const guardActive = videoOnlyMode || (backgroundMode && settings.backgroundPlayEnabled);
        if (
          guardActive &&
          !explicitlyPausedByUser &&
          !allowExplicitPause &&
          video.paused &&
          !video.ended &&
          video.currentTime < 1.5
        ) {
          video.play().catch(() => {});
        }
      });
      video.addEventListener("playing", () => {
        explicitlyPausedByUser = false;
        transitionAutoResumeCount = 0;
        clearFullscreenAutonavState();
        autonavDrawerDismissedKey = "";
        stopAdDelayMonitor();
        fixDelayedStartOffsetIfNeeded(video);
        triggerQuality();
        applyDefaultPlaybackSpeed(video, false);
        applySingleVideoLoop(video);
        reportVideoState(video);
        fetchEndScreenForCurrentVideo(false);
        updateEndScreenOverlay(video);
        sendDebugEvent("STAGE", "VIDEO", "재생 시작 (playing)", "playing", false);
        sendDebugStatsSnapshot();
        // Once video starts playing smoothly, run deferred DOM scan
        scheduleDomScan();
      });
      video.addEventListener("waiting", () => {
        sendDebugEvent("WARN", "BUF", "버퍼링 대기 중 (waiting)", "", false);
      });
      video.addEventListener("stalled", () => {
        sendDebugEvent("WARN", "BUF", "네트워크 정체 (stalled)", "", false);
      });
      video.addEventListener("error", () => {
        stopAdDelayMonitor();
        const err = video.error;
        const msg = err ? ("code=" + err.code + " " + (err.message || "")) : "unknown media error";
        sendDebugEvent("ERROR", "VIDEO_ERR", "미디어 오류: " + msg, "", false);
      });
      video.addEventListener("timeupdate", () => {
        if (
          settings.loopSingleVideo &&
          location.pathname === "/watch" &&
          !video.paused &&
          isFinite(video.duration) &&
          video.duration > 2.5 &&
          video.currentTime >= video.duration - 0.25
        ) {
          try {
            video.currentTime = 0;
            return;
          } catch (_) {}
        }
        checkSponsorBlockSkip(video);
        checkShortsAutoNext(video);
        updateEndScreenOverlay(video);
      });
      video.addEventListener("pause", () => {
        const now = Date.now();
        const guardActive = videoOnlyMode || (backgroundMode && settings.backgroundPlayEnabled);
        if (
          !guardActive &&
          now >= miniTransitionProtectUntil &&
          now - lastUserGestureTime < 1500 &&
          !video.ended
        ) {
          explicitlyPausedByUser = true;
        }
        reportVideoState(video);
        // If GeckoView/YouTube bypassed the JS pause() wrapper (e.g. C++ MediaSession or
        // fullscreen exit) during a PiP/background transition, immediately recover playback.
        if (
          (guardActive || now < miniTransitionProtectUntil) &&
          !allowExplicitPause &&
          !explicitlyPausedByUser &&
          !video.ended &&
          now < miniTransitionProtectUntil &&
          transitionAutoResumeCount < 4
        ) {
          transitionAutoResumeCount++;
          const attemptResume = () => {
            const active = getActiveVideo() || video;
            if (
              active &&
              active.paused &&
              !active.ended &&
              !explicitlyPausedByUser &&
              !allowExplicitPause &&
              (videoOnlyMode || (backgroundMode && settings.backgroundPlayEnabled) || Date.now() < miniTransitionProtectUntil)
            ) {
              active.play().catch(() => {
                try {
                  const player = getUnwrappedPlayer();
                  if (player && typeof player.playVideo === "function") {
                    player.playVideo();
                  }
                } catch (_) {}
              });
            }
          };
          setTimeout(attemptResume, 80);
          setTimeout(attemptResume, 280);
        }
      });
      video.addEventListener("ended", () => {
        if (settings.loopSingleVideo && location.pathname === "/watch") {
          try {
            video.currentTime = 0;
            video.play().catch(() => {});
            return;
          } catch (_) {}
        }
        reportVideoState(video);
        syncFullscreenAutonavOverlap();
        setTimeout(syncFullscreenAutonavOverlap, 120);
        setTimeout(syncFullscreenAutonavOverlap, 360);
        setTimeout(syncFullscreenAutonavOverlap, 750);
        updateEndScreenOverlay(video);
        if (settings.autoNextShorts && location.pathname.startsWith("/shorts/")) {
          advanceToNextShort();
        }
      });
    });
  }

  function triggerVideoOnlyRelayout() {
    if (!videoOnlyMode) return;
    try {
      window.dispatchEvent(new Event("resize"));
      const player = getUnwrappedPlayer();
      if (player && typeof player.setSize === "function") {
        player.setSize();
      }
    } catch (_) {}
  }

  function triggerPlayerRelayout(attempt) {
    if (videoOnlyMode) return;
    // Wait until GeckoView finishes resizing back from tiny mini-player/PiP width
    if (window.innerWidth < 250 && attempt < 10) {
      setTimeout(() => triggerPlayerRelayout(attempt + 1), 100);
      return;
    }
    try {
      // Do NOT remove YouTube's native inline width/height on <video> (would collapse to 0px!).
      // Simply dispatch resize + player.setSize() so YouTube recalculates full-width dimensions natively.
      window.dispatchEvent(new Event("resize"));
      const player = getUnwrappedPlayer();
      if (player && typeof player.setSize === "function") {
        player.setSize();
      }
    } catch (_) {}
  }

  function syncPlayerUiState() {
    try {
      const video = getActiveVideo();
      if (video && !video.paused && !video.ended) {
        const player = getUnwrappedPlayer();
        if (player && typeof player.playVideo === "function") {
          player.playVideo();
        }
        // Tell YouTube UI controls that <video> is actively playing (clears stale paused-mode ▶ icon)
        video.dispatchEvent(new Event("play"));
        video.dispatchEvent(new Event("playing"));
      }
    } catch (_) {}
  }

  function stopPlaybackGuardWatchdog() {
    if (playbackGuardWatchdogTimer) {
      clearInterval(playbackGuardWatchdogTimer);
      playbackGuardWatchdogTimer = null;
    }
  }

  function syncPlaybackGuardWatchdog() {
    const shouldRun = videoOnlyMode || (backgroundMode && settings.backgroundPlayEnabled);
    if (!shouldRun) {
      stopPlaybackGuardWatchdog();
      return;
    }
    if (playbackGuardWatchdogTimer) return;
    playbackGuardWatchdogTimer = setInterval(() => {
      if (!videoOnlyMode && !(backgroundMode && settings.backgroundPlayEnabled)) {
        stopPlaybackGuardWatchdog();
        return;
      }
      try {
        bindVideoElement();
        skipResidualAdIfAny();
        // Auto-dismiss YouTube's "Video paused. Continue watching?" idle dialog in PiP / Background
        const confirmBtn = document.querySelector(
          "yt-confirm-dialog-renderer #confirm-button button, ytm-confirm-dialog-renderer .dialog-buttons button:last-child"
        );
        if (confirmBtn && typeof confirmBtn.click === "function") {
          const dlgText = (confirmBtn.closest("yt-confirm-dialog-renderer, ytm-confirm-dialog-renderer")?.textContent || "").toLowerCase();
          if (dlgText.includes("계속") || dlgText.includes("continue") || dlgText.includes("시청")) {
            confirmBtn.click();
          }
        }
        const video = getActiveVideo();
        if (
          video &&
          video.paused &&
          !video.ended &&
          !explicitlyPausedByUser &&
          !allowExplicitPause
        ) {
          video.play().catch(() => {
            try {
              const player = getUnwrappedPlayer();
              if (player && typeof player.playVideo === "function") {
                player.playVideo();
              }
            } catch (_) {}
          });
        }
      } catch (_) {}
    }, 1800);
  }

  function cancelHoldSpeedGesture() {
    const targets = [
      document.getElementById("shorts-player"),
      document.querySelector(".html5-video-player"),
      document.querySelector("ytm-shorts-player-controls"),
      document.querySelector("ytm-reel-video-renderer[is-active]"),
      document.activeElement,
      document
    ].filter(Boolean);

    const seen = new Set();
    for (const el of targets) {
      if (seen.has(el)) continue;
      seen.add(el);
      try {
        if (typeof PointerEvent === "function") {
          el.dispatchEvent(new PointerEvent("pointercancel", { bubbles: true, cancelable: true, isPrimary: true }));
          el.dispatchEvent(new PointerEvent("pointerup", { bubbles: true, cancelable: true, isPrimary: true }));
        }
      } catch (_) {}
      try {
        el.dispatchEvent(new Event("touchcancel", { bubbles: true, cancelable: true }));
        el.dispatchEvent(new Event("touchend", { bubbles: true, cancelable: true }));
      } catch (_) {}
      try {
        el.dispatchEvent(new MouseEvent("mouseup", { bubbles: true, cancelable: true }));
      } catch (_) {}
    }
  }

  function enforceShortsMiniNormalSpeed(targetVideo) {
    if (!videoOnlyMode || !location.pathname.startsWith("/shorts/")) return;
    try {
      const video = targetVideo || getActiveVideo();
      if (video && Math.abs((video.playbackRate || 1) - 1) > 0.05) {
        video.playbackRate = 1;
        const player = getUnwrappedPlayer();
        if (player && typeof player.setPlaybackRate === "function") {
          player.setPlaybackRate(1);
        }
      }
    } catch (_) {}
  }

  function handleVideoOnlyMode(message) {
    videoOnlyMode = !!message.enabled;
    applyRootAttributes();

    const tryResumeProtectedVideo = () => {
      const video = getActiveVideo();
      if (video && video.paused && !video.ended && !explicitlyPausedByUser && !allowExplicitPause) {
        video.play().catch(() => {
          try {
            const player = getUnwrappedPlayer();
            if (player && typeof player.playVideo === "function") {
              player.playVideo();
            }
          } catch (_) {}
        });
      }
    };

    if (videoOnlyMode) {
      if (message.resumeIfPlaying) {
        explicitlyPausedByUser = false;
        transitionAutoResumeCount = 0;
        miniTransitionProtectUntil = Date.now() + 3500;
        lastUserGestureTime = 0;
      }
      if (document.fullscreenElement && typeof document.exitFullscreen === "function") {
        if (message.resumeIfPlaying) {
          miniTransitionProtectUntil = Date.now() + 3500;
          lastUserGestureTime = 0;
        }
        document.exitFullscreen().catch(() => {});
        setTimeout(() => {
          if (videoOnlyMode) {
            triggerVideoOnlyRelayout();
            if (message.resumeIfPlaying) tryResumeProtectedVideo();
          }
        }, 120);
        setTimeout(() => {
          if (videoOnlyMode) {
            triggerVideoOnlyRelayout();
            if (message.resumeIfPlaying) tryResumeProtectedVideo();
          }
        }, 360);
      }
      if (location.pathname.startsWith("/shorts/")) {
        cancelHoldSpeedGesture();
        enforceShortsMiniNormalSpeed();
        setTimeout(() => {
          if (videoOnlyMode) {
            cancelHoldSpeedGesture();
            enforceShortsMiniNormalSpeed();
          }
        }, 150);
        setTimeout(() => {
          if (videoOnlyMode) {
            cancelHoldSpeedGesture();
            enforceShortsMiniNormalSpeed();
          }
        }, 400);
        setTimeout(() => {
          if (videoOnlyMode) {
            enforceShortsMiniNormalSpeed();
          }
        }, 750);
      }
      syncPlaybackGuardWatchdog();
    } else {
      if (!backgroundMode) {
        explicitlyPausedByUser = false;
      }
      syncPlaybackGuardWatchdog();
    }

    if (videoOnlyMode && message.resumeIfPlaying) {
      tryResumeProtectedVideo();
      setTimeout(() => {
        if (videoOnlyMode) {
          triggerVideoOnlyRelayout();
          tryResumeProtectedVideo();
        }
      }, 200);
      setTimeout(() => {
        if (videoOnlyMode) {
          tryResumeProtectedVideo();
        }
      }, 480);
      setTimeout(() => {
        if (videoOnlyMode) {
          triggerVideoOnlyRelayout();
          tryResumeProtectedVideo();
        }
      }, 900);
    } else if (!videoOnlyMode) {
      if (message.resumeIfPlaying) {
        // Protect against unsolicited YouTube resize-pause while returning from PiP or Mini Player
        explicitlyPausedByUser = false;
        transitionAutoResumeCount = 0;
        miniTransitionProtectUntil = Date.now() + 2500;
        lastUserGestureTime = 0;
      }
      triggerPlayerRelayout(0);
      setTimeout(() => triggerPlayerRelayout(5), 250);
      setTimeout(syncPlayerUiState, 180);
      setTimeout(syncPlayerUiState, 500);
      if (message.resumeIfPlaying) {
        setTimeout(() => {
          const video = getActiveVideo();
          if (video && video.paused && !video.ended && !explicitlyPausedByUser) {
            video.play().catch(() => {});
          }
          syncPlayerUiState();
        }, 180);
        setTimeout(() => {
          const video = getActiveVideo();
          if (video && video.paused && !video.ended && !explicitlyPausedByUser) {
            video.play().catch(() => {});
          }
          syncPlayerUiState();
        }, 480);
      }
    }
  }

  function handleBackgroundMode(message) {
    backgroundMode = !!message.enabled;
    if (backgroundMode && message.resumeIfPlaying && settings.backgroundPlayEnabled) {
      explicitlyPausedByUser = false;
      transitionAutoResumeCount = 0;
      miniTransitionProtectUntil = Date.now() + 3500;
      lastUserGestureTime = 0;
      const tryResumeBg = () => {
        const video = getActiveVideo();
        if (backgroundMode && video && video.paused && !video.ended && !explicitlyPausedByUser && !allowExplicitPause) {
          video.play().catch(() => {
            try {
              const player = getUnwrappedPlayer();
              if (player && typeof player.playVideo === "function") {
                player.playVideo();
              }
            } catch (_) {}
          });
        }
      };
      tryResumeBg();
      setTimeout(tryResumeBg, 220);
      setTimeout(tryResumeBg, 600);
    } else if (!backgroundMode && !videoOnlyMode) {
      explicitlyPausedByUser = false;
    }
    syncPlaybackGuardWatchdog();
  }

  function explicitPauseVideo(video) {
    allowExplicitPause = true;
    explicitlyPausedByUser = true;
    try {
      if (origMediaPause) {
        origMediaPause.call(video.wrappedJSObject || video);
      } else {
        video.pause();
      }
    } finally {
      allowExplicitPause = false;
    }
    reportVideoState(video);
  }

  function explicitPlayVideo(video) {
    explicitlyPausedByUser = false;
    if (video.ended) {
      try {
        video.currentTime = 0;
      } catch (_) {}
    }
    const playPromise = video.play();
    if (playPromise && typeof playPromise.catch === "function") {
      playPromise.catch(() => {
        try {
          const player = getUnwrappedPlayer();
          if (player && typeof player.playVideo === "function") {
            player.playVideo();
          }
        } catch (_) {}
      });
    } else {
      try {
        const player = getUnwrappedPlayer();
        if (player && typeof player.playVideo === "function") {
          player.playVideo();
        }
      } catch (_) {}
    }
    reportVideoState(video);
    setTimeout(() => reportVideoState(getActiveVideo() || video), 150);
  }

  function handleMediaCommand(message) {
    const video = getActiveVideo();
    if (!video) return;

    switch (message.command) {
      case "play":
        explicitPlayVideo(video);
        break;
      case "pause":
        explicitPauseVideo(video);
        break;
      case "toggle":
        if (video.paused || video.ended) {
          explicitPlayVideo(video);
        } else {
          explicitPauseVideo(video);
        }
        break;
      case "seekBy":
        if (typeof message.deltaSeconds === "number") {
          video.currentTime = Math.max(0, Math.min(video.duration || Infinity, video.currentTime + message.deltaSeconds));
          reportVideoState(video);
        }
        break;
      case "seekTo":
        if (typeof message.positionSeconds === "number") {
          video.currentTime = Math.max(0, message.positionSeconds);
          reportVideoState(video);
        }
        break;
      case "next": {
        if (location.pathname.startsWith("/shorts/")) {
          advanceToNextShort();
          break;
        }
        const player = getUnwrappedPlayer();
        if (player && typeof player.nextVideo === "function") {
          try { player.nextVideo(); } catch (_) {}
        } else {
          const nextBtn = document.querySelector(".ytp-next-button, button[aria-label*='다음'], button[aria-label*='Next']");
          if (nextBtn) nextBtn.click();
        }
        break;
      }
      case "previous": {
        if (video.currentTime > 4) {
          video.currentTime = 0;
          reportVideoState(video);
        } else {
          const player = getUnwrappedPlayer();
          if (player && typeof player.previousVideo === "function") {
            try { player.previousVideo(); } catch (_) {}
          } else {
            history.back();
          }
        }
        break;
      }
      case "applyQuality":
        applyPreferredQuality(0);
        break;
    }
  }

  // ---------------------------------------------------------------------------
  // 6b. Inject Native-Looking Settings Gear Button into YouTube Mobile Topbar
  // ---------------------------------------------------------------------------
  function createSettingsGearSvg() {
    const ns = "http://www.w3.org/2000/svg";
    const svg = document.createElementNS(ns, "svg");
    svg.setAttribute("viewBox", "0 0 24 24");
    svg.setAttribute("width", "22");
    svg.setAttribute("height", "22");
    svg.setAttribute("fill", "currentColor");
    svg.setAttribute("aria-hidden", "true");
    const path = document.createElementNS(ns, "path");
    path.setAttribute(
      "d",
      "M19.14,12.94c0.04-0.3,0.06-0.61,0.06-0.94c0-0.32-0.02-0.64-0.07-0.94l2.03-1.58c0.18-0.14,0.23-0.41,0.12-0.61 l-1.92-3.32c-0.12-0.22-0.37-0.29-0.59-0.22l-2.39,0.96c-0.5-0.38-1.03-0.7-1.62-0.94L14.4,2.81c-0.04-0.24-0.24-0.41-0.48-0.41 h-3.84c-0.24,0-0.43,0.17-0.47,0.41L9.25,5.35C8.66,5.59,8.12,5.92,7.63,6.29L5.24,5.33c-0.22-0.08-0.47,0-0.59,0.22L2.74,8.87 C2.62,9.08,2.66,9.34,2.86,9.48l2.03,1.58C4.84,11.36,4.8,11.69,4.8,12s0.02,0.64,0.07,0.94l-2.03,1.58 c-0.18,0.14-0.23,0.41-0.12,0.61l1.92,3.32c0.12,0.22,0.37,0.29,0.59,0.22l2.39-0.96c0.5,0.38,1.03,0.7,1.62,0.94l0.36,2.54 c0.05,0.24,0.24,0.41,0.48,0.41h3.84c0.24,0,0.44-0.17,0.47-0.41l0.36-2.54c0.59-0.24,1.13-0.56,1.62-0.94l2.39,0.96 c0.22,0.08,0.47,0,0.59-0.22l1.92-3.32c0.12-0.22,0.07-0.47-0.12-0.61L19.14,12.94z M12,15.6c-1.98,0-3.6-1.62-3.6-3.6 s1.62-3.6,3.6-3.6s3.6,1.62,3.6,3.6S13.98,15.6,12,15.6z"
    );
    svg.appendChild(path);
    return svg;
  }

  function injectTopbarSettingsButton() {
    if (videoOnlyMode) return;
    const topbar = document.querySelector("ytm-mobile-topbar-renderer");
    if (!topbar) return;
    const host =
      topbar.querySelector(".mobile-topbar-header-content") ||
      topbar.querySelector("header") ||
      topbar;
    if (!host) return;

    let btn = document.getElementById("ytb-native-settings-btn");
    if (btn && btn.parentElement === host) return;

    if (!btn) {
      btn = document.createElement("button");
      btn.id = "ytb-native-settings-btn";
      btn.type = "button";
      btn.setAttribute("aria-label", "nbanbe 설정");
      btn.setAttribute("title", "nbanbe 설정");
      btn.appendChild(createSettingsGearSvg());
      btn.addEventListener(
        "click",
        (e) => {
          e.preventDefault();
          e.stopPropagation();
          e.stopImmediatePropagation();
          browser.runtime.sendMessage({ type: "OPEN_SETTINGS" }).catch(() => {});
        },
        true
      );
    }
    host.appendChild(btn);
  }

  // ---------------------------------------------------------------------------
  // 7. SPA Navigation Detection & Settings Sync
  // ---------------------------------------------------------------------------
  function onUrlChanged() {
    if (location.href === lastUrl) return;
    lastUrl = location.href;
    clearFullscreenAutonavState();
    autonavDrawerDismissedKey = "";
    lastAppliedSpeedVideoId = "";
    userOverrodeSpeedVideoId = "";
    invalidateContentBoxCache();
    closeCaptionTranslateModal();
    if (adMutedForSkip) {
      const activeVideo = getActiveVideo();
      if (activeVideo) {
        activeVideo.muted = false;
      }
      adMutedForSkip = false;
    }
    if (checkShortsRedirect()) return;
    lastAppliedVideoId = null;
    if (location.pathname === "/watch" || location.pathname.startsWith("/shorts/")) {
      startVideoLoadTrace("spa_nav");
      fetchSponsorSegmentsForCurrentVideo();
      if (location.pathname === "/watch") {
        resetEndScreenState();
      }
    } else {
      stopAdDelayMonitor();
      resetEndScreenState();
    }
    applyRootAttributes();
    injectTopbarSettingsButton();
    scheduleDomScan();
    applyPreferredQuality(0);
    reportVideoState(document.querySelector("video"));
  }

  function hookHistoryApi() {
    try {
      // Observe page-world History.prototype.pushState/replaceState for SPA URL change detection ONLY.
      // NEVER swallow/block pushState here — blocking pushState does NOT stop YouTube's SPA router
      // from replacing the /watch DOM with a channel page, which caused expanding Mini Player to show
      // the channel page instead of the video!
      if (typeof exportFunction === "function" && window.wrappedJSObject && window.wrappedJSObject.History) {
        const histProto = window.wrappedJSObject.History.prototype;
        const origPagePush = histProto.pushState;
        const origPageReplace = histProto.replaceState;
        if (typeof origPagePush === "function") {
          const wrappedPush = exportFunction(function (state, title, url) {
            const res = origPagePush.call(this, state, title, url);
            setTimeout(onUrlChanged, 0);
            return res;
          }, window);
          Object.defineProperty(histProto, "pushState", {
            configurable: true,
            writable: true,
            value: wrappedPush
          });
        }
        if (typeof origPageReplace === "function") {
          const wrappedReplace = exportFunction(function (state, title, url) {
            const res = origPageReplace.call(this, state, title, url);
            setTimeout(onUrlChanged, 0);
            return res;
          }, window);
          Object.defineProperty(histProto, "replaceState", {
            configurable: true,
            writable: true,
            value: wrappedReplace
          });
        }
      }
    } catch (_) {}
    window.addEventListener("popstate", onUrlChanged);
    window.addEventListener("yt-navigate-finish", onUrlChanged);
  }

  function applySettings(newSettings, forceQuality) {
    const qualityChanged =
      settings.preferredQuality !== newSettings.preferredQuality ||
      settings.preferredShortsQuality !== newSettings.preferredShortsQuality;
    const speedChanged =
      Math.abs((Number(settings.defaultPlaybackSpeed) || 1.0) - (Number(newSettings.defaultPlaybackSpeed) || 1.0)) > 0.01;
    settings = Object.assign({}, DEFAULT_SETTINGS, newSettings);
    applyRootAttributes();
    syncDebugStatsPolling();
    if (settings.showAdVideos || !settings.showAdWaitBadge) {
      stopAdDelayMonitor();
    }
    const activeVideo = getActiveVideo();
    if (activeVideo) {
      applySingleVideoLoop(activeVideo);
      if (speedChanged) {
        userOverrodeSpeedVideoId = "";
        applyDefaultPlaybackSpeed(activeVideo, true);
      }
    }
    if (!settings.showEndScreenCards) {
      hideEndScreenOverlay();
    } else if (location.pathname === "/watch") {
      fetchEndScreenForCurrentVideo(false);
      updateEndScreenOverlay(activeVideo);
    }
    if (settings.returnYoutubeDislikeEnabled && location.pathname === "/watch") {
      fetchDislikesForCurrentVideo();
    } else {
      clearDislikeCountBadge();
    }
    if (qualityChanged || forceQuality) {
      applyPreferredQuality(0);
    }
    if (!checkShortsRedirect()) {
      scheduleDomScan();
    }
  }

  browser.runtime.onMessage.addListener((message) => {
    if (!message || typeof message !== "object") return;
    if (message.type === "SETTINGS_UPDATED" && message.settings) {
      applySettings(message.settings, true);
    } else if (message.type === "MEDIA_COMMAND") {
      handleMediaCommand(message);
    } else if (message.type === "SET_VIDEO_ONLY_MODE") {
      handleVideoOnlyMode(message);
    } else if (message.type === "SET_BACKGROUND_MODE") {
      handleBackgroundMode(message);
    }
  });

  function injectPreconnectHints() {
    const inject = () => {
      const head = document.head || document.documentElement;
      if (!head || head.dataset.ytbPreconnected === "true") return;
      head.dataset.ytbPreconnected = "true";
      const origins = [
        "https://s.ytimg.com",
        "https://i.ytimg.com",
        "https://yt3.ggpht.com",
        "https://jnn-pa.googleapis.com"
      ];
      origins.forEach((href) => {
        const link = document.createElement("link");
        link.rel = "preconnect";
        link.href = href;
        link.crossOrigin = "anonymous";
        head.appendChild(link);
      });
    };
    if (document.head) {
      inject();
    } else {
      window.addEventListener("DOMContentLoaded", inject, { once: true });
    }
  }

  // Bootstrap at document_start
  injectPreconnectHints();
  installInitialPlayerAdPruner();
  installDebugErrorHooks();
  installNativeShareBridge();
  installMediaPauseGuard();
  installVisibilityBypass();
  installLogoMiniPlayerInterceptor();
  installCaptionAutoTranslateFix();
  window.addEventListener("DOMContentLoaded", () => {
    injectTopbarSettingsButton();
    tryOpenHomeSearchIfRequested(0);
    fetchSponsorSegmentsForCurrentVideo();
    if (location.pathname === "/watch") {
      const initVid = extractVideoId() || "";
      if (initVid) startVideoLoadTrace("initial");
    }
  }, { once: true });
  document.addEventListener("ratechange", (event) => {
    const v = event.target;
    if (!v || v.tagName !== "VIDEO") return;
    if (videoOnlyMode && location.pathname.startsWith("/shorts/")) {
      if (Math.abs((v.playbackRate || 1) - 1) > 0.05) {
        cancelHoldSpeedGesture();
        enforceShortsMiniNormalSpeed(v);
      }
      return;
    }
    if (!isApplyingDefaultSpeed && location.pathname === "/watch" && Date.now() - lastUserGestureTime < 2000) {
      const vid = extractVideoId() || "";
      if (vid) userOverrodeSpeedVideoId = vid;
    }
  }, true);
  document.addEventListener("focusin", updateSearchOverlayState, true);
  document.addEventListener("focusout", () => setTimeout(updateSearchOverlayState, 120), true);
  document.addEventListener("fullscreenchange", () => {
    applyRootAttributes();
    invalidateContentBoxCache();
    endScreenRenderedKey = "";
    syncFullscreenAutonavOverlap();
    setTimeout(() => {
      syncFullscreenAutonavOverlap();
      updateEndScreenOverlay(getActiveVideo());
    }, 120);
  });
  window.addEventListener("resize", () => {
    invalidateContentBoxCache();
    endScreenRenderedKey = "";
    if (autonavActive || document.fullscreenElement) {
      scheduleFullscreenAutonavCheck();
    }
    updateEndScreenOverlay(getActiveVideo());
  });
  applyRootAttributes();
  hookHistoryApi();

  browser.storage.local.get("ytb_settings").then((stored) => {
    if (stored && stored.ytb_settings) {
      applySettings(stored.ytb_settings, false);
    }
  }).catch(() => {});

  browser.runtime.sendMessage({ type: "GET_SETTINGS" }).then((response) => {
    if (response && response.settings) {
      applySettings(response.settings, true);
    }
  }).catch(() => {});

  const observer = new MutationObserver(() => {
    if (location.href !== lastUrl) {
      onUrlChanged();
    } else if (!videoOnlyMode) {
      if (document.fullscreenElement) {
        const v = getActiveVideo();
        if (v && (v.ended || (v.paused && isFinite(v.duration) && v.duration > 1 && v.currentTime >= v.duration - 0.6))) {
          scheduleFullscreenAutonavCheck();
        } else if (autonavActive) {
          scheduleFullscreenAutonavCheck();
        }
        return;
      }
      if (autonavActive) {
        scheduleFullscreenAutonavCheck();
      }
      scheduleDomScan();
    }
  });

  if (document.documentElement) {
    observer.observe(document.documentElement, { childList: true, subtree: true });
  } else {
    window.addEventListener("DOMContentLoaded", () => {
      observer.observe(document.documentElement, { childList: true, subtree: true });
      scheduleDomScan();
    }, { once: true });
  }
})();
