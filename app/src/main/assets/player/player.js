// Unchuko HTML5 video player. Talks to Kotlin only through the `unchuko` web message listener object
// (WebViewCompat.addWebMessageListener); Kotlin talks back via window.unchukoReceive(<json>).
(function () {
  "use strict";

  var POSITION_INTERVAL_MS = 5000;
  var HIDE_AFTER_MS = 3000;
  var DOUBLE_TAP_MS = 280;
  var SEEK_STEP_S = 10;
  var SPEEDS = [1, 1.25, 1.5, 2, 0.5, 0.75];

  var $ = function (id) { return document.getElementById(id); };
  var video = $("video");
  var stage = $("stage");
  var overlay = $("overlay");
  var fill = $("fill");
  var knob = $("knob");
  var scrubber = $("scrubber");

  var state = {
    chapters: [],
    hasSubtitles: false,
    startMs: 0,
    started: false,
    scrubbing: false,
    hideTimer: null,
    tapTimer: null,
    lastTapAt: 0,
    speedIndex: 0,
    lastSentMs: -1
  };

  // ---- Messaging ----

  function post(message) {
    var channel = window.unchuko;
    if (channel && typeof channel.postMessage === "function") {
      try { channel.postMessage(JSON.stringify(message)); } catch (e) { /* host gone */ }
    }
  }

  function currentMs() { return Math.max(0, Math.round((video.currentTime || 0) * 1000)); }

  function postPosition() {
    if (!state.started) return;
    var ms = currentMs();
    state.lastSentMs = ms;
    post({ type: "position", ms: ms });
  }

  window.unchukoReceive = function (message) {
    if (!message || typeof message.type !== "string") return;
    switch (message.type) {
      case "load": load(message); break;
      case "pip": document.body.classList.toggle("pip", !!message.active); if (!message.active) showControls(); break;
      case "pause": video.pause(); break;
      default: break;
    }
  };

  // ---- Load ----

  function applyColors(colors) {
    if (!colors) return;
    Object.keys(colors).forEach(function (key) {
      if (/^[a-zA-Z0-9]+$/.test(key) && /^#[0-9a-fA-F]{6,8}$/.test(colors[key])) {
        document.documentElement.style.setProperty("--" + key, colors[key]);
      }
    });
  }

  function load(message) {
    applyColors(message.colors);
    $("title").textContent = message.title || "";
    $("meta").textContent = message.meta || "";
    state.startMs = Math.max(0, Number(message.startMs) || 0);
    state.chapters = Array.isArray(message.chapters) ? message.chapters.slice().sort(function (a, b) { return a.startMs - b.startMs; }) : [];
    renderChapters();

    Array.prototype.slice.call(video.querySelectorAll("track")).forEach(function (t) { t.remove(); });
    var subs = Array.isArray(message.subtitles) ? message.subtitles : [];
    // Only our own /subs/<id>/<lang> endpoint (served from filesDir/subs).
    subs = subs.filter(function (s) {
      return typeof s.src === "string" && /^https:\/\/appassets\.androidplatform\.net\/subs\/\d+\/[A-Za-z0-9_-]+$/.test(s.src);
    });
    subs.forEach(function (s) {
      var track = document.createElement("track");
      track.kind = "subtitles";
      track.label = s.label || s.lang || "Subtitles";
      if (s.lang) track.srclang = s.lang;
      track.src = s.src;
      video.appendChild(track);
    });
    state.hasSubtitles = subs.length > 0;
    $("act-cc").classList.toggle("unavailable", !state.hasSubtitles);

    // Only our own media endpoint is ever loaded.
    if (typeof message.src === "string" && /^https:\/\/appassets\.androidplatform\.net\/media\/\d+$/.test(message.src)) {
      video.src = message.src;
      video.load();
    }
  }

  video.addEventListener("loadedmetadata", function () {
    var dur = video.duration;
    if (state.startMs > 0 && isFinite(dur) && state.startMs / 1000 < dur) video.currentTime = state.startMs / 1000;
    $("time-total").textContent = fmt(dur);
    Array.prototype.forEach.call(video.textTracks, function (t) { t.mode = "hidden"; });
    var p = video.play();
    if (p && p.catch) p.catch(function () { setPlayingIcon(); });
  });

  // ---- Playback state ----

  function setPlayingIcon() {
    var playing = !video.paused && !video.ended;
    // SVG elements have no .hidden property (HTMLElement only): toggle the attribute, hidden by player.css.
    $("icon-pause").toggleAttribute("hidden", !playing);
    $("icon-play").toggleAttribute("hidden", playing);
  }

  video.addEventListener("playing", function () { state.started = true; setPlayingIcon(); scheduleHide(); });
  video.addEventListener("play", setPlayingIcon);
  video.addEventListener("pause", function () {
    setPlayingIcon();
    showControls(true);
    if (!video.ended) { postPosition(); post({ type: "paused" }); }
  });
  video.addEventListener("ended", function () { setPlayingIcon(); showControls(true); post({ type: "ended" }); });
  video.addEventListener("timeupdate", function () { if (!state.scrubbing) renderProgress(video.currentTime); highlightChapter(); });
  video.addEventListener("durationchange", function () { $("time-total").textContent = fmt(video.duration); });

  setInterval(function () { if (!video.paused && !video.ended) postPosition(); }, POSITION_INTERVAL_MS);
  document.addEventListener("visibilitychange", function () { if (document.hidden) postPosition(); });
  window.addEventListener("pagehide", postPosition);

  function togglePlay() {
    if (video.paused || video.ended) {
      var p = video.play();
      if (p && p.catch) p.catch(function () {});
    } else {
      video.pause();
    }
  }

  function seekTo(seconds) {
    var dur = isFinite(video.duration) ? video.duration : 0;
    var t = Math.max(0, dur ? Math.min(seconds, dur - 0.1) : seconds);
    video.currentTime = t;
    renderProgress(t);
  }

  function seekBy(delta) { seekTo((video.currentTime || 0) + delta); }

  // ---- Controls visibility ----

  function showControls(stay) {
    overlay.classList.add("visible");
    if (stay) clearTimeout(state.hideTimer); else scheduleHide();
  }

  function hideControls() { if (!video.paused && !state.scrubbing) overlay.classList.remove("visible"); }

  function scheduleHide() {
    clearTimeout(state.hideTimer);
    state.hideTimer = setTimeout(hideControls, HIDE_AFTER_MS);
  }

  // Tap toggles controls; double-tap on the left/right half seeks ±10 s.
  stage.addEventListener("click", function (e) {
    if (e.target.closest("button") || e.target.closest(".scrubber")) return;
    var now = Date.now();
    var rect = stage.getBoundingClientRect();
    var leftHalf = (e.clientX - rect.left) < rect.width / 2;
    if (now - state.lastTapAt < DOUBLE_TAP_MS) {
      clearTimeout(state.tapTimer);
      state.lastTapAt = 0;
      seekBy(leftHalf ? -SEEK_STEP_S : SEEK_STEP_S);
      flash(leftHalf ? "seek-left" : "seek-right");
      return;
    }
    state.lastTapAt = now;
    state.tapTimer = setTimeout(function () {
      if (overlay.classList.contains("visible")) { clearTimeout(state.hideTimer); overlay.classList.remove("visible"); }
      else showControls();
    }, DOUBLE_TAP_MS);
  });

  function flash(id) {
    var el = $(id);
    el.classList.add("show");
    setTimeout(function () { el.classList.remove("show"); }, 500);
  }

  $("playpause").addEventListener("click", function () { togglePlay(); showControls(); });
  $("prev").addEventListener("click", function () { jumpChapter(-1); showControls(); });
  $("next").addEventListener("click", function () { jumpChapter(1); showControls(); });

  // Prev/next move between chapters when there are any, otherwise step ±10 s.
  function jumpChapter(dir) {
    var t = video.currentTime || 0;
    if (!state.chapters.length) { seekBy(dir * SEEK_STEP_S); return; }
    var starts = state.chapters.map(function (c) { return c.startMs / 1000; });
    if (dir > 0) {
      for (var i = 0; i < starts.length; i++) if (starts[i] > t + 0.5) { seekTo(starts[i]); return; }
    } else {
      for (var j = starts.length - 1; j >= 0; j--) if (starts[j] < t - 2) { seekTo(starts[j]); return; }
      seekTo(0);
    }
  }

  // ---- Scrubber ----

  function renderProgress(seconds) {
    var dur = video.duration;
    var frac = isFinite(dur) && dur > 0 ? Math.min(1, Math.max(0, seconds / dur)) : 0;
    fill.style.width = (frac * 100) + "%";
    knob.style.left = (frac * 100) + "%";
    $("time-current").textContent = fmt(seconds);
  }

  function fracAt(clientX) {
    var rect = scrubber.getBoundingClientRect();
    return Math.min(1, Math.max(0, (clientX - rect.left) / rect.width));
  }

  scrubber.addEventListener("pointerdown", function (e) {
    if (!isFinite(video.duration)) return;
    state.scrubbing = true;
    scrubber.setPointerCapture(e.pointerId);
    renderProgress(fracAt(e.clientX) * video.duration);
    showControls(true);
  });
  scrubber.addEventListener("pointermove", function (e) {
    if (state.scrubbing) renderProgress(fracAt(e.clientX) * video.duration);
  });
  function endScrub(e) {
    if (!state.scrubbing) return;
    state.scrubbing = false;
    seekTo(fracAt(e.clientX) * video.duration);
    scheduleHide();
  }
  scrubber.addEventListener("pointerup", endScrub);
  scrubber.addEventListener("pointercancel", function () { state.scrubbing = false; scheduleHide(); });

  // ---- Actions row ----

  $("act-pip").addEventListener("click", function () { post({ type: "requestPip" }); });

  $("act-cc").addEventListener("click", function () {
    if (!state.hasSubtitles || !video.textTracks.length) { toast("No subtitles for this video"); return; }
    // Cycle: off → each language → off.
    var tracks = video.textTracks;
    var current = -1;
    for (var i = 0; i < tracks.length; i++) if (tracks[i].mode === "showing") current = i;
    var next = current + 1 < tracks.length ? current + 1 : -1;
    for (var j = 0; j < tracks.length; j++) tracks[j].mode = j === next ? "showing" : "hidden";
    $("act-cc").classList.toggle("on", next >= 0);
    if (next >= 0) toast(tracks[next].label || "Subtitles on"); else toast("Subtitles off");
  });

  $("act-speed").addEventListener("click", function () {
    state.speedIndex = (state.speedIndex + 1) % SPEEDS.length;
    var rate = SPEEDS[state.speedIndex];
    video.playbackRate = rate;
    $("speed-label").textContent = (rate % 1 === 0 ? rate.toFixed(1) : String(rate)) + "×";
  });

  $("act-audio").addEventListener("click", function () {
    postPosition();
    post({ type: "requestAudioOnly" });
  });

  $("act-tv").addEventListener("click", function () { toast("Coming in v2"); });

  var toastTimer = null;
  function toast(text) {
    var el = $("toast");
    el.textContent = text;
    el.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { el.classList.remove("show"); }, 1800);
  }

  // ---- Chapters ----

  function renderChapters() {
    var list = $("chapter-list");
    list.textContent = "";
    $("chapters").hidden = state.chapters.length === 0;
    state.chapters.forEach(function (c, i) {
      var row = document.createElement("button");
      row.className = "chapter";
      row.dataset.index = String(i);
      var time = document.createElement("span");
      time.className = "time";
      time.textContent = fmt(c.startMs / 1000);
      var name = document.createElement("span");
      name.className = "name";
      name.textContent = c.title || "";
      var now = document.createElementNS("http://www.w3.org/2000/svg", "svg");
      now.setAttribute("viewBox", "0 0 24 24");
      now.setAttribute("width", "16");
      now.setAttribute("height", "16");
      now.setAttribute("class", "now");
      var path = document.createElementNS("http://www.w3.org/2000/svg", "path");
      path.setAttribute("d", "M7 4.5v15l12.5-7.5z");
      now.appendChild(path);
      row.appendChild(time);
      row.appendChild(name);
      row.appendChild(now);
      row.addEventListener("click", function () { seekTo(c.startMs / 1000); if (video.paused) togglePlay(); });
      list.appendChild(row);
    });
  }

  function highlightChapter() {
    if (!state.chapters.length) return;
    var ms = currentMs();
    var current = -1;
    state.chapters.forEach(function (c, i) { if (c.startMs <= ms) current = i; });
    Array.prototype.forEach.call($("chapter-list").children, function (row, i) {
      row.classList.toggle("current", i === current);
    });
  }

  // ---- Utils ----

  function fmt(seconds) {
    if (!isFinite(seconds) || seconds < 0) seconds = 0;
    var s = Math.floor(seconds);
    var h = Math.floor(s / 3600);
    var m = Math.floor((s % 3600) / 60);
    var sec = s % 60;
    var mm = h > 0 ? String(m).padStart(2, "0") : String(m);
    return (h > 0 ? h + ":" : "") + mm + ":" + String(sec).padStart(2, "0");
  }
})();
