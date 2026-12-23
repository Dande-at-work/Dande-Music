(() => {
  'use strict';

  const STORAGE_KEY = 'dande_music_web_v1';
  const DEFAULT_SERVER = 'wss://metroserverx.meowery.eu/ws';
  const PIPED_INSTANCES = [
    'https://pipedapi.kavin.rocks',
    'https://pipedapi.adminforge.de',
    'https://pipedapi.tokhmi.xyz',
    'https://api.piped.private.coffee',
  ];
  const INVIDIOUS_INSTANCES = [
    'https://inv.nadeko.net',
    'https://invidious.nerdvpn.de',
    'https://iv.datura.network',
  ];
  const CORS_PROXIES = [
    (url) => `https://api.allorigins.win/raw?url=${encodeURIComponent(url)}`,
    (url) => `https://corsproxy.io/?url=${encodeURIComponent(url)}`,
  ];

  const isIosSafari = /iphone|ipad|ipod/i.test(navigator.userAgent) ||
    (/^((?!chrome|android).)*safari/i.test(navigator.userAgent));

  // Curated starter picks so Home is rich and playable immediately
  const QUICK_PICKS = [
    { id: '4NRXx6U8ABQ', title: 'Blinding Lights', artist: 'The Weeknd', duration: 202, thumbnail: 'https://i.ytimg.com/vi/4NRXx6U8ABQ/hqdefault.jpg' },
    { id: 'JGwWNGJdvx8', title: 'Shape of You', artist: 'Ed Sheeran', duration: 263, thumbnail: 'https://i.ytimg.com/vi/JGwWNGJdvx8/hqdefault.jpg' },
    { id: 'kTJczUoc26U', title: 'STAY', artist: 'The Kid LAROI & Justin Bieber', duration: 158, thumbnail: 'https://i.ytimg.com/vi/kTJczUoc26U/hqdefault.jpg' },
    { id: 'fJ9rUzIMcZQ', title: 'Bohemian Rhapsody', artist: 'Queen', duration: 355, thumbnail: 'https://i.ytimg.com/vi/fJ9rUzIMcZQ/hqdefault.jpg' },
    { id: 'jfKfPfyJRdk', title: 'lofi hip hop radio — beats to relax/study', artist: 'Lofi Girl', duration: 0, thumbnail: 'https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg' },
    { id: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up', artist: 'Rick Astley', duration: 213, thumbnail: 'https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg' },
  ];

  const defaultState = {
    liked: [],
    playlists: [],
    recent: [],
    spotifySeeds: [], // artists/tracks learned from Spotify imports
    username: '',
    serverUrl: DEFAULT_SERVER,
    iosBannerDismissed: false,
  };

  function loadState() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return { ...defaultState };
      const parsed = JSON.parse(raw);
      return { ...defaultState, ...parsed };
    } catch {
      return { ...defaultState };
    }
  }

  function saveState() {
    try {
      localStorage.setItem(STORAGE_KEY, JSON.stringify(app.saved));
    } catch {
      // Ignore storage quota errors
    }
  }

  const app = {
    saved: loadState(),
    bgAudio: null,
    ytPlayer: null,
    ytReady: false,
    playbackMode: 'none', // 'audio' (true background) | 'youtube' (fallback) | 'none'
    playRequestToken: 0,
    pendingTrack: null,
    pendingSeek: null,
    currentTrack: null,
    queue: [],
    queueIndex: -1,
    isPlaying: false,
    shuffle: false,
    repeat: false,
    progressTimer: null,
    lyrics: [],
    lastSearchResults: [],
    recommendations: [],
    // Listen Together room state (compatible with Android Protocol.kt)
    ws: null,
    wsPingTimer: null,
    room: {
      connected: false,
      code: '',
      userId: '',
      sessionToken: '',
      isHost: false,
      hostId: '',
      allowParticipantControl: false,
      users: [],
      pendingJoins: [],
      pendingSuggestions: [],
      messages: [],
    },
  };

  const $ = (id) => document.getElementById(id);

  function showToast(msg, ms = 2800) {
    const el = $('toast');
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(showToast._t);
    showToast._t = setTimeout(() => { el.hidden = true; }, ms);
  }

  function formatTime(sec) {
    sec = Math.max(0, Math.floor(sec || 0));
    const m = Math.floor(sec / 60);
    const s = sec % 60;
    return `${m}:${String(s).padStart(2, '0')}`;
  }

  function escapeHtml(str) {
    return String(str || '').replace(/[&<>"']/g, (c) => ({
      '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
    })[c]);
  }

  function extractYouTubeId(input) {
    if (!input) return null;
    const trimmed = input.trim();
    if (/^[a-zA-Z0-9_-]{11}$/.test(trimmed)) return trimmed;
    const patterns = [
      /[?&]v=([a-zA-Z0-9_-]{11})/,
      /youtu\.be\/([a-zA-Z0-9_-]{11})/,
      /youtube\.com\/embed\/([a-zA-Z0-9_-]{11})/,
      /youtube\.com\/shorts\/([a-zA-Z0-9_-]{11})/,
      /music\.youtube\.com\/watch\?v=([a-zA-Z0-9_-]{11})/,
    ];
    for (const re of patterns) {
      const m = trimmed.match(re);
      if (m) return m[1];
    }
    return null;
  }

  function isRealYouTubeId(id) {
    return typeof id === 'string' && /^[a-zA-Z0-9_-]{11}$/.test(id);
  }

  function thumbFor(track) {
    if (track?.thumbnail) return track.thumbnail;
    if (isRealYouTubeId(track?.id)) return `https://i.ytimg.com/vi/${track.id}/hqdefault.jpg`;
    return 'icons/icon-192.png';
  }

  function isLiked(id) {
    return app.saved.liked.some((t) => t.id === id);
  }

  function canControlRoom() {
    if (!app.room.connected) return true;
    return app.room.isHost || app.room.allowParticipantControl;
  }

  function getCurrentPosition() {
    if (app.playbackMode === 'audio' && app.bgAudio) {
      return Number(app.bgAudio.currentTime || 0);
    }
    if (app.playbackMode === 'youtube' && app.ytReady && app.ytPlayer?.getCurrentTime) {
      return Number(app.ytPlayer.getCurrentTime() || 0);
    }
    return 0;
  }

  function getCurrentDuration() {
    if (app.playbackMode === 'audio' && app.bgAudio && Number.isFinite(app.bgAudio.duration) && app.bgAudio.duration > 0) {
      return Number(app.bgAudio.duration);
    }
    if (app.playbackMode === 'youtube' && app.ytReady && app.ytPlayer?.getDuration) {
      const d = Number(app.ytPlayer.getDuration() || 0);
      if (d > 0) return d;
    }
    return Number(app.currentTrack?.duration || 0);
  }

  function seekToSeconds(sec) {
    const target = Math.max(0, Number(sec || 0));
    if (app.playbackMode === 'audio' && app.bgAudio) {
      try { app.bgAudio.currentTime = target; } catch {}
    } else if (app.playbackMode === 'youtube' && app.ytReady) {
      app.ytPlayer.seekTo(target, true);
    }
    updateMediaPositionState();
  }

  // ---------- Fetch with timeout ----------
  async function fetchWithTimeout(url, ms = 7000) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), ms);
    try {
      return await fetch(url, { signal: ctrl.signal });
    } finally {
      clearTimeout(timer);
    }
  }

  // ---------- Direct Audio Stream Resolver (True Background Playback!) ----------
  function pickBestAudioStream(streams) {
    if (!Array.isArray(streams) || !streams.length) return null;
    const usable = streams.filter((s) => s && s.url && (s.mimeType || '').startsWith('audio/'));
    if (!usable.length) return null;

    // On iOS Safari, audio/mp4 (AAC/m4a) is vastly more reliable in background & lock screen than webm/opus.
    const mp4 = usable.filter((s) => /audio\/(mp4|m4a)/i.test(s.mimeType || ''));
    const pool = (isIosSafari && mp4.length) ? mp4 : (mp4.length ? mp4 : usable);

    // Prefer ~96–192 kbps for fast startup & steady cellular playback
    pool.sort((a, b) => {
      const ba = Number(a.bitrate || 0);
      const bb = Number(b.bitrate || 0);
      const score = (br) => (br >= 96000 && br <= 192000 ? 1000000 + br : br);
      return score(bb) - score(ba);
    });
    return pool[0].url;
  }

  async function resolveAudioStreamUrl(videoId) {
    // 1. Try Piped API mirrors
    for (const base of PIPED_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/streams/${encodeURIComponent(videoId)}`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const url = pickBestAudioStream(data.audioStreams);
        if (url) return url;
      } catch {
        // Try next mirror
      }
    }
    // 2. Try Invidious API mirrors
    for (const base of INVIDIOUS_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/api/v1/videos/${encodeURIComponent(videoId)}?fields=adaptiveFormats`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const formats = (data.adaptiveFormats || []).map((f) => ({
          url: f.url,
          mimeType: f.type || '',
          bitrate: Number(f.bitrate || 0),
        }));
        const url = pickBestAudioStream(formats);
        if (url) return url;
      } catch {
        // Try next mirror
      }
    }
    return null;
  }

  // ---------- Resolve YouTube video ID for Spotify / iTunes tracks ----------
  async function resolveYouTubeMatch(track) {
    if (isRealYouTubeId(track.id)) return track.id;
    if (isRealYouTubeId(track.ytId)) return track.ytId;

    const query = `${track.title} ${track.artist}`.trim();
    for (const base of PIPED_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/search?q=${encodeURIComponent(query)}&filter=music_songs`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const first = (data.items || []).find((i) => extractYouTubeId(i.url || ''));
        if (first) {
          const id = extractYouTubeId(first.url);
          track.ytId = id;
          return id;
        }
      } catch {
        // Try next mirror
      }
    }
    for (const base of INVIDIOUS_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/api/v1/search?q=${encodeURIComponent(query)}&type=video`, 6500);
        if (!resp.ok) continue;
        const items = await resp.json();
        const first = Array.isArray(items) ? items.find((i) => isRealYouTubeId(i.videoId)) : null;
        if (first) {
          track.ytId = first.videoId;
          return first.videoId;
        }
      } catch {
        // Try next mirror
      }
    }
    return null;
  }

  // ---------- Navigation ----------
  function switchTab(tab) {
    document.querySelectorAll('.view').forEach((v) => v.classList.remove('active'));
    document.querySelectorAll('.nav-btn, .bnav-btn').forEach((b) => {
      b.classList.toggle('active', b.dataset.tab === tab);
    });
    const view = $(`view-${tab}`);
    if (view) view.classList.add('active');
    if (tab === 'search') setTimeout(() => $('searchInput')?.focus(), 80);
    if (tab === 'library') renderLibrary();
    window.scrollTo({ top: 0, behavior: 'instant' });
  }

  function setGreeting() {
    const h = new Date().getHours();
    let g = 'Good evening';
    if (h < 12) g = 'Good morning';
    else if (h < 18) g = 'Good afternoon';
    $('greetingText').textContent = g;
  }

  function setupIosBanner() {
    const isIos = /iphone|ipad|ipod/i.test(navigator.userAgent);
    const isStandalone = window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true;
    if (isIos && !isStandalone && !app.saved.iosBannerDismissed) {
      $('iosInstallBanner').hidden = false;
    }
    $('dismissIosBanner').addEventListener('click', () => {
      app.saved.iosBannerDismissed = true;
      saveState();
      $('iosInstallBanner').hidden = true;
    });
  }

  // ---------- Rendering ----------
  function trackRowHtml(track, opts = {}) {
    const playing = app.currentTrack?.id === track.id;
    const liked = isLiked(track.id);
    const inRoomGuest = app.room.connected && !canControlRoom();
    const secondaryAction = inRoomGuest
      ? `<button type="button" class="icon-btn" data-action="suggest" data-id="${escapeHtml(track.id)}" title="Suggest to room">📨</button>`
      : `<button type="button" class="icon-btn" data-action="queue" data-id="${escapeHtml(track.id)}" title="Add to queue">＋</button>`;

    return `
      <div class="track-row ${playing ? 'playing' : ''}" data-track-id="${escapeHtml(track.id)}">
        <button type="button" class="track-main" data-action="play" data-id="${escapeHtml(track.id)}">
          <img class="track-thumb" src="${escapeHtml(thumbFor(track))}" alt="" loading="lazy" />
          <div class="track-meta">
            <div class="track-title">${escapeHtml(track.title)}</div>
            <div class="track-artist">${escapeHtml(track.artist)}</div>
          </div>
          ${track.duration ? `<span class="track-duration">${formatTime(track.duration)}</span>` : ''}
        </button>
        <div class="track-actions">
          <button type="button" class="icon-btn ${liked ? 'liked' : ''}" data-action="like" data-id="${escapeHtml(track.id)}" title="Like">${liked ? '♥' : '♡'}</button>
          ${opts.removeFromQueue ? `<button type="button" class="icon-btn" data-action="remove-queue" data-idx="${opts.idx}" title="Remove">✕</button>` : secondaryAction}
        </div>
      </div>
    `;
  }

  function bindTrackList(container, tracks, isQueue = false) {
    container.onclick = (e) => {
      const btn = e.target.closest('button[data-action]');
      if (!btn) return;
      const action = btn.dataset.action;
      if (action === 'remove-queue') {
        const idx = Number(btn.dataset.idx);
        if (!Number.isNaN(idx)) {
          app.queue.splice(idx, 1);
          if (idx < app.queueIndex) app.queueIndex -= 1;
          renderQueue();
          if (app.room.connected && canControlRoom()) sendRoomPlayback('sync_queue', null, null, null, app.queue);
        }
        return;
      }
      const id = btn.dataset.id;
      const track = tracks.find((t) => t.id === id);
      if (!track) return;
      if (action === 'play') {
        if (isQueue) {
          const idx = tracks.findIndex((t) => t.id === id);
          playTrack(track, { fromQueueIndex: idx });
        } else if (app.room.connected && !canControlRoom()) {
          suggestTrackToRoom(track);
        } else {
          app.queue = [...tracks];
          app.queueIndex = tracks.findIndex((t) => t.id === id);
          playTrack(track, { fromQueueIndex: app.queueIndex });
        }
      } else if (action === 'like') {
        toggleLike(track);
        renderAllLists();
      } else if (action === 'queue') {
        app.queue.push(track);
        renderQueue();
        showToast(`Added "${track.title}" to queue`);
        if (app.room.connected && canControlRoom()) sendRoomPlayback('queue_add', track.ytId || track.id, 0, track);
      } else if (action === 'suggest') {
        suggestTrackToRoom(track);
      }
    };
  }

  function renderQuickPicks() {
    const el = $('quickPicksList');
    el.innerHTML = QUICK_PICKS.map((t) => trackRowHtml(t)).join('');
    bindTrackList(el, QUICK_PICKS);
  }

  function renderRecommendations() {
    const el = $('recsList');
    if (!app.recommendations.length) {
      el.innerHTML = '<p class="muted">Tap Refresh or import a Spotify playlist to load personalized recommendations.</p>';
      return;
    }
    el.innerHTML = app.recommendations.map((t) => trackRowHtml(t)).join('');
    bindTrackList(el, app.recommendations);
  }

  function renderRecent() {
    const sec = $('recentSection');
    const grid = $('recentGrid');
    if (!app.saved.recent.length) {
      sec.hidden = true;
      return;
    }
    sec.hidden = false;
    grid.innerHTML = app.saved.recent.slice(0, 8).map((t) => `
      <button type="button" class="media-card" data-id="${escapeHtml(t.id)}">
        <img src="${escapeHtml(thumbFor(t))}" alt="" loading="lazy" />
        <span class="media-card-title">${escapeHtml(t.title)}</span>
        <span class="media-card-sub">${escapeHtml(t.artist)}</span>
      </button>
    `).join('');
    grid.onclick = (e) => {
      const card = e.target.closest('.media-card');
      if (!card) return;
      const track = app.saved.recent.find((t) => t.id === card.dataset.id);
      if (track) playTrack(track);
    };
  }

  function renderSearchResults() {
    const el = $('searchResults');
    el.innerHTML = app.lastSearchResults.map((t) => trackRowHtml(t)).join('');
    bindTrackList(el, app.lastSearchResults);
  }

  function renderLibrary() {
    $('likedCount').textContent = String(app.saved.liked.length);
    const likedEl = $('likedList');
    if (!app.saved.liked.length) {
      likedEl.innerHTML = '<p class="muted">Tap ♡ on any song to save it here.</p>';
    } else {
      likedEl.innerHTML = app.saved.liked.map((t) => trackRowHtml(t)).join('');
      bindTrackList(likedEl, app.saved.liked);
    }

    const pg = $('playlistsGrid');
    if (!app.saved.playlists.length) {
      pg.innerHTML = '<p class="muted">No playlists yet. Create one or import a Spotify playlist above.</p>';
    } else {
      pg.innerHTML = app.saved.playlists.map((pl) => `
        <button type="button" class="media-card" data-pl-id="${escapeHtml(pl.id)}">
          <img src="${escapeHtml(pl.tracks[0] ? thumbFor(pl.tracks[0]) : 'icons/icon-192.png')}" alt="" />
          <span class="media-card-title">${escapeHtml(pl.name)}</span>
          <span class="media-card-sub">${pl.tracks.length} song${pl.tracks.length === 1 ? '' : 's'}${pl.source === 'spotify' ? ' · Spotify' : ''}</span>
        </button>
      `).join('');
      pg.onclick = (e) => {
        const card = e.target.closest('[data-pl-id]');
        if (!card) return;
        const pl = app.saved.playlists.find((p) => p.id === card.dataset.plId);
        if (!pl) return;
        if (!pl.tracks.length) {
          showToast(`"${pl.name}" is empty — tap + on a song to add it.`);
          return;
        }
        app.queue = [...pl.tracks];
        app.queueIndex = 0;
        playTrack(pl.tracks[0], { fromQueueIndex: 0 });
        showToast(`Playing "${pl.name}"`);
      };
    }
  }

  function renderQueue() {
    const el = $('queueList');
    if (!app.queue.length) {
      el.innerHTML = '<p class="muted">Queue is empty.</p>';
      return;
    }
    el.innerHTML = app.queue.map((t, idx) => trackRowHtml(t, { removeFromQueue: true, idx })).join('');
    bindTrackList(el, app.queue, true);
  }

  function renderAllLists() {
    renderQuickPicks();
    renderRecommendations();
    renderRecent();
    renderSearchResults();
    renderLibrary();
    renderQueue();
    updatePlayerUI();
  }

  function toggleLike(track) {
    if (!track) return;
    const idx = app.saved.liked.findIndex((t) => t.id === track.id);
    if (idx >= 0) {
      app.saved.liked.splice(idx, 1);
      showToast('Removed from Liked Songs');
    } else {
      app.saved.liked.unshift({ ...track });
      showToast('Saved to Liked Songs');
    }
    saveState();
    updatePlayerUI();
  }

  function pushRecent(track) {
    app.saved.recent = [track, ...app.saved.recent.filter((t) => t.id !== track.id)].slice(0, 20);
    saveState();
    renderRecent();
  }

  // ---------- Audio Engines (HTML5 <audio> Primary + YouTube IFrame Fallback) ----------
  function setupBgAudio() {
    const audio = $('bgAudio');
    app.bgAudio = audio;

    audio.addEventListener('play', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = true;
      updatePlayerUI();
      if (app.room.connected && app.currentTrack) {
        sendWs('buffer_ready', { track_id: app.currentTrack.ytId || app.currentTrack.id });
      }
    });
    audio.addEventListener('pause', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = false;
      updatePlayerUI();
    });
    audio.addEventListener('ended', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = false;
      if (app.repeat && app.currentTrack) {
        audio.currentTime = 0;
        audio.play().catch(() => {});
      } else {
        playNext(false);
      }
    });
    audio.addEventListener('loadedmetadata', () => updateMediaPositionState());
    audio.addEventListener('error', () => {
      // If direct stream drops mid-session, fall back smoothly to YouTube IFrame
      if (app.playbackMode === 'audio' && app.currentTrack && isRealYouTubeId(app.currentTrack.ytId || app.currentTrack.id)) {
        const vid = app.currentTrack.ytId || app.currentTrack.id;
        const pos = Number(audio.currentTime || 0);
        startYouTubeFallback(vid, pos);
      }
    });
  }

  window.onYouTubeIframeAPIReady = () => {
    app.ytPlayer = new YT.Player('ytPlayer', {
      height: '2',
      width: '2',
      playerVars: {
        autoplay: 1,
        controls: 0,
        playsinline: 1,
        rel: 0,
        modestbranding: 1,
      },
      events: {
        onReady: () => {
          app.ytReady = true;
          if (app.pendingTrack) {
            const vid = app.pendingTrack;
            const seek = app.pendingSeek || 0;
            app.pendingTrack = null;
            app.pendingSeek = null;
            app.ytPlayer.loadVideoById({ videoId: vid, startSeconds: seek });
          }
        },
        onStateChange: (ev) => {
          if (app.playbackMode !== 'youtube') return;
          if (ev.data === YT.PlayerState.PLAYING) {
            app.isPlaying = true;
            updatePlayerUI();
            if (app.room.connected && app.currentTrack) {
              sendWs('buffer_ready', { track_id: app.currentTrack.ytId || app.currentTrack.id });
            }
          } else if (ev.data === YT.PlayerState.PAUSED) {
            app.isPlaying = false;
            updatePlayerUI();
          } else if (ev.data === YT.PlayerState.ENDED) {
            app.isPlaying = false;
            if (app.repeat && app.currentTrack) {
              app.ytPlayer.seekTo(0, true);
              app.ytPlayer.playVideo();
            } else {
              playNext(false);
            }
          }
        },
        onError: () => {
          showToast('This track cannot play in browser — try another result.');
        },
      },
    });
  };

  function startYouTubeFallback(videoId, startSeconds = 0) {
    app.playbackMode = 'youtube';
    if (app.bgAudio) {
      app.bgAudio.pause();
      app.bgAudio.removeAttribute('src');
      app.bgAudio.load();
    }
    if (app.ytReady && app.ytPlayer?.loadVideoById) {
      app.ytPlayer.loadVideoById({ videoId, startSeconds });
    } else {
      app.pendingTrack = videoId;
      app.pendingSeek = startSeconds;
    }
    updatePlayerUI();
  }

  function startProgressLoop() {
    clearInterval(app.progressTimer);
    app.progressTimer = setInterval(() => {
      if (!app.currentTrack) return;
      const cur = getCurrentPosition();
      const dur = getCurrentDuration();
      if (dur > 0) {
        const pct = Math.min(100, (cur / dur) * 100);
        $('miniProgressFill').style.width = `${pct}%`;
        const seekBar = $('seekBar');
        if (document.activeElement !== seekBar) seekBar.value = String(pct);
        $('currentTime').textContent = formatTime(cur);
        $('totalTime').textContent = formatTime(dur);
      }
      updateActiveLyric(cur);
    }, 350);
  }

  function updateMediaPositionState() {
    if (!('mediaSession' in navigator) || !navigator.mediaSession.setPositionState) return;
    const dur = getCurrentDuration();
    const pos = Math.min(dur || 0, Math.max(0, getCurrentPosition()));
    if (dur > 0 && Number.isFinite(dur) && Number.isFinite(pos)) {
      try {
        navigator.mediaSession.setPositionState({ duration: dur, playbackRate: 1, position: pos });
      } catch {}
    }
  }

  function updatePlayerUI() {
    const t = app.currentTrack;
    const mini = $('miniPlayer');
    if (!t) {
      mini.hidden = true;
      return;
    }
    mini.hidden = false;
    const art = thumbFor(t);
    $('miniArt').src = art;
    $('npArt').src = art;
    $('miniTitle').textContent = t.title;
    $('miniArtist').textContent = t.artist;
    $('npTitle').textContent = t.title;
    $('npArtist').textContent = t.artist;
    $('miniPlayBtn').textContent = app.isPlaying ? '⏸' : '▶';
    $('playBtn').textContent = app.isPlaying ? '⏸' : '▶';
    const liked = isLiked(t.id);
    $('miniLikeBtn').textContent = liked ? '♥' : '♡';
    $('miniLikeBtn').classList.toggle('liked', liked);
    $('npLikeBtn').textContent = liked ? '♥' : '♡';
    $('npLikeBtn').classList.toggle('liked', liked);
    $('npRoomTag').textContent = app.room.connected ? `Synced · Room ${app.room.code}` : 'Now Playing';

    const modeBadge = $('npAudioMode');
    if (app.playbackMode === 'audio') {
      modeBadge.hidden = false;
      modeBadge.classList.remove('fallback');
      modeBadge.textContent = 'Background Audio Active';
    } else if (app.playbackMode === 'youtube') {
      modeBadge.hidden = false;
      modeBadge.classList.add('fallback');
      modeBadge.textContent = 'YouTube Fallback';
    } else {
      modeBadge.hidden = true;
    }

    if ('mediaSession' in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: t.title,
        artist: t.artist,
        artwork: [{ src: art, sizes: '480x360', type: 'image/jpeg' }],
      });
      navigator.mediaSession.playbackState = app.isPlaying ? 'playing' : 'paused';
      navigator.mediaSession.setActionHandler('play', () => togglePlayPause());
      navigator.mediaSession.setActionHandler('pause', () => togglePlayPause());
      navigator.mediaSession.setActionHandler('previoustrack', () => playPrev());
      navigator.mediaSession.setActionHandler('nexttrack', () => playNext(true));
      navigator.mediaSession.setActionHandler('seekto', (details) => {
        if (typeof details.seekTime === 'number') {
          seekToSeconds(details.seekTime);
          if (app.room.connected && canControlRoom()) {
            sendRoomPlayback('seek', t.ytId || t.id, Math.floor(details.seekTime * 1000));
          }
        }
      });
      navigator.mediaSession.setActionHandler('seekbackward', (details) => {
        seekToSeconds(getCurrentPosition() - (details.seekOffset || 10));
      });
      navigator.mediaSession.setActionHandler('seekforward', (details) => {
        seekToSeconds(getCurrentPosition() + (details.seekOffset || 10));
      });
      updateMediaPositionState();
    }
  }

  async function playTrack(track, { fromQueueIndex = null, startSeconds = 0, fromRemote = false } = {}) {
    if (!track) return;
    const token = ++app.playRequestToken;

    app.currentTrack = track;
    if (fromQueueIndex !== null && fromQueueIndex >= 0) {
      app.queueIndex = fromQueueIndex;
    } else if (!app.queue.some((t) => t.id === track.id)) {
      app.queue.unshift(track);
      app.queueIndex = 0;
    }
    pushRecent(track);
    updatePlayerUI();
    renderQueue();
    fetchLyrics(track);

    // Ensure we have a real YouTube videoId (resolves Spotify / iTunes tracks lazily)
    let videoId = isRealYouTubeId(track.id) ? track.id : (isRealYouTubeId(track.ytId) ? track.ytId : null);
    if (!videoId) {
      showToast(`Finding "${track.title}"…`, 1800);
      videoId = await resolveYouTubeMatch(track);
      if (token !== app.playRequestToken) return;
      if (!videoId) {
        showToast('Could not find a playable stream for this song.');
        return;
      }
      saveState();
    }

    // Stop any previous YouTube playback before switching
    if (app.ytReady && app.ytPlayer?.pauseVideo) {
      try { app.ytPlayer.pauseVideo(); } catch {}
    }

    // Broadcast to Listen Together room right away using the resolved YouTube ID
    if (!fromRemote && app.room.connected && canControlRoom()) {
      sendRoomPlayback('change_track', videoId, Math.floor(startSeconds * 1000), { ...track, id: videoId });
    }

    // Try direct HTML5 <audio> stream FIRST for true iOS background & lock-screen playback!
    const streamUrl = await resolveAudioStreamUrl(videoId);
    if (token !== app.playRequestToken) return;

    if (streamUrl && app.bgAudio) {
      app.playbackMode = 'audio';
      app.bgAudio.src = streamUrl;
      app.bgAudio.currentTime = startSeconds || 0;
      try {
        await app.bgAudio.play();
        updatePlayerUI();
        return;
      } catch {
        // Autoplay or codec rejected — fall back gracefully to YouTube IFrame
      }
    }

    // Fallback: YouTube IFrame Player
    startYouTubeFallback(videoId, startSeconds);
  }

  function togglePlayPause(fromRemote = false) {
    if (!app.currentTrack) return;
    const curMs = Math.floor(getCurrentPosition() * 1000);
    const trackId = app.currentTrack.ytId || app.currentTrack.id;

    if (app.isPlaying) {
      if (app.playbackMode === 'audio') app.bgAudio?.pause();
      else if (app.playbackMode === 'youtube' && app.ytReady) app.ytPlayer.pauseVideo();
      app.isPlaying = false;
      updatePlayerUI();
      if (!fromRemote && app.room.connected && canControlRoom()) sendRoomPlayback('pause', trackId, curMs);
    } else {
      if (app.playbackMode === 'audio') app.bgAudio?.play().catch(() => {});
      else if (app.playbackMode === 'youtube' && app.ytReady) app.ytPlayer.playVideo();
      app.isPlaying = true;
      updatePlayerUI();
      if (!fromRemote && app.room.connected && canControlRoom()) sendRoomPlayback('play', trackId, curMs);
    }
  }

  function playNext(userInitiated = true) {
    if (!app.queue.length) return;
    let nextIdx;
    if (app.shuffle && app.queue.length > 1) {
      do { nextIdx = Math.floor(Math.random() * app.queue.length); } while (nextIdx === app.queueIndex);
    } else {
      nextIdx = (app.queueIndex + 1) % app.queue.length;
    }
    playTrack(app.queue[nextIdx], { fromQueueIndex: nextIdx, fromRemote: !userInitiated && app.room.connected && !canControlRoom() });
  }

  function playPrev() {
    if (!app.queue.length) return;
    if (getCurrentPosition() > 4) {
      seekToSeconds(0);
      if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', app.currentTrack?.ytId || app.currentTrack?.id, 0);
      return;
    }
    const prevIdx = (app.queueIndex - 1 + app.queue.length) % app.queue.length;
    playTrack(app.queue[prevIdx], { fromQueueIndex: prevIdx });
  }

  // ---------- Lyrics (LRCLIB free API) ----------
  async function fetchLyrics(track) {
    const container = $('lyricsContainer');
    app.lyrics = [];
    container.innerHTML = '<p class="lyrics-empty">Loading synced lyrics…</p>';

    const cleanTitle = track.title.replace(/\(.*?\)|\[.*?\]|official\s*(music\s*)?video|lyrics?/gi, '').trim();
    const cleanArtist = track.artist.replace(/\s*[-–].*$/, '').trim();
    const params = new URLSearchParams({ track_name: cleanTitle, artist_name: cleanArtist });
    try {
      let resp = await fetchWithTimeout(`https://lrclib.net/api/get?${params}`, 6000);
      let data = resp.ok ? await resp.json() : null;
      if (!data || (!data.syncedLyrics && !data.plainLyrics)) {
        resp = await fetchWithTimeout(`https://lrclib.net/api/search?q=${encodeURIComponent(`${cleanTitle} ${cleanArtist}`)}`, 6000);
        const arr = resp.ok ? await resp.json() : [];
        data = Array.isArray(arr) ? arr.find((x) => x.syncedLyrics || x.plainLyrics) : null;
      }
      if (!data) {
        container.innerHTML = '<p class="lyrics-empty">No lyrics found for this track.</p>';
        return;
      }
      if (data.syncedLyrics) {
        app.lyrics = parseLrc(data.syncedLyrics);
        container.innerHTML = app.lyrics
          .map((l, i) => `<div class="lyric-line" data-idx="${i}" data-time="${l.time}">${escapeHtml(l.text || '♪')}</div>`)
          .join('');
        container.onclick = (e) => {
          const line = e.target.closest('.lyric-line');
          if (!line) return;
          const t = Number(line.dataset.time);
          seekToSeconds(t);
          if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', app.currentTrack?.ytId || app.currentTrack?.id, Math.floor(t * 1000));
        };
      } else {
        container.innerHTML = data.plainLyrics
          .split('\n')
          .map((l) => `<div class="lyric-line active">${escapeHtml(l || ' ')}</div>`)
          .join('');
      }
    } catch {
      container.innerHTML = '<p class="lyrics-empty">Could not load lyrics right now.</p>';
    }
  }

  function parseLrc(lrc) {
    const lines = [];
    for (const raw of lrc.split('\n')) {
      const m = raw.match(/\[(\d+):(\d+(?:\.\d+)?)\](.*)/);
      if (m) lines.push({ time: Number(m[1]) * 60 + Number(m[2]), text: m[3].trim() });
    }
    return lines;
  }

  function updateActiveLyric(curSec) {
    if (!app.lyrics.length) return;
    let activeIdx = -1;
    for (let i = 0; i < app.lyrics.length; i++) {
      if (curSec >= app.lyrics[i].time) activeIdx = i;
      else break;
    }
    const container = $('lyricsContainer');
    container.querySelectorAll('.lyric-line').forEach((el, idx) => {
      const isAct = idx === activeIdx;
      if (el.classList.contains('active') !== isAct) {
        el.classList.toggle('active', isAct);
        if (isAct && $('npPaneLyrics').classList.contains('active')) {
          el.scrollIntoView({ behavior: 'smooth', block: 'center' });
        }
      }
    });
  }

  // ---------- Search (Direct YouTube URL + Piped/Invidious fallback) ----------
  async function performSearch(query) {
    const q = (query || '').trim();
    if (!q) return;
    const status = $('searchStatus');
    $('searchResults').innerHTML = '';

    // If user pastes a Spotify link right in Search, route to Spotify Import!
    if (/open\.spotify\.com\/(playlist|album|track)\//i.test(q)) {
      switchTab('library');
      $('spotifyUrlInput').value = q;
      importSpotifyUrl(q);
      return;
    }

    const ytId = extractYouTubeId(q);
    if (ytId) {
      const track = {
        id: ytId,
        title: `YouTube Track (${ytId})`,
        artist: 'Direct Link',
        duration: 0,
        thumbnail: `https://i.ytimg.com/vi/${ytId}/hqdefault.jpg`,
      };
      app.lastSearchResults = [track];
      renderSearchResults();
      playTrack(track);
      status.textContent = 'Playing direct YouTube link.';
      return;
    }

    status.textContent = `Searching for "${q}"…`;
    for (const base of PIPED_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/search?q=${encodeURIComponent(q)}&filter=music_songs`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const tracks = (data.items || [])
          .map((item) => {
            const id = extractYouTubeId(item.url || '');
            if (!id) return null;
            return {
              id,
              title: item.title || 'Unknown Title',
              artist: item.uploaderName || item.uploader || 'Unknown Artist',
              duration: Number(item.duration || 0),
              thumbnail: item.thumbnail || `https://i.ytimg.com/vi/${id}/hqdefault.jpg`,
            };
          })
          .filter(Boolean)
          .slice(0, 20);
        if (tracks.length) {
          app.lastSearchResults = tracks;
          renderSearchResults();
          status.textContent = `Showing ${tracks.length} results for "${q}"`;
          return;
        }
      } catch {}
    }

    // Fallback: iTunes catalog search (always fast & CORS-friendly; plays via stream resolver on tap)
    try {
      const resp = await fetchWithTimeout(`https://itunes.apple.com/search?media=music&entity=song&limit=18&term=${encodeURIComponent(q)}`, 6000);
      if (resp.ok) {
        const data = await resp.json();
        const tracks = (data.results || []).map((r) => ({
          id: `it_${r.trackId}`,
          title: r.trackName,
          artist: r.artistName,
          duration: Math.round((r.trackTimeMillis || 0) / 1000),
          thumbnail: (r.artworkUrl100 || '').replace('100x100', '300x300'),
        }));
        if (tracks.length) {
          app.lastSearchResults = tracks;
          renderSearchResults();
          status.textContent = `Showing ${tracks.length} results for "${q}"`;
          return;
        }
      }
    } catch {}

    status.innerHTML = 'Search servers are busy right now. Paste any <strong>YouTube</strong> or <strong>Spotify</strong> link above!';
  }

  // ---------- Spotify Import (Public Links + CSV/TXT) ----------
  function parseSpotifyUrl(url) {
    const m = String(url || '').match(/open\.spotify\.com\/(?:intl-[a-z-]+\/)?(playlist|album|track)\/([a-zA-Z0-9]+)/i);
    return m ? { type: m[1].toLowerCase(), id: m[2] } : null;
  }

  function recordSpotifySeeds(tracks) {
    const artists = tracks.map((t) => (t.artist || '').split(',')[0].trim()).filter(Boolean);
    const merged = [...artists, ...(app.saved.spotifySeeds || [])];
    app.saved.spotifySeeds = [...new Set(merged)].slice(0, 20);
  }

  async function importSpotifyUrl(rawUrl) {
    const status = $('spotifyImportStatus');
    const parsed = parseSpotifyUrl(rawUrl);
    if (!parsed) {
      status.textContent = 'Paste a valid Spotify playlist, album, or track URL.';
      return;
    }

    status.textContent = 'Fetching Spotify tracks…';
    const embedUrl = `https://open.spotify.com/embed/${parsed.type}/${parsed.id}`;

    for (const makeProxy of CORS_PROXIES) {
      try {
        const resp = await fetchWithTimeout(makeProxy(embedUrl), 10000);
        if (!resp.ok) continue;
        const html = await resp.text();
        const match = html.match(/<script id="__NEXT_DATA__"[^>]*>([\s\S]*?)<\/script>/i);
        if (!match) continue;
        const data = JSON.parse(match[1]);
        const entity = data?.props?.pageProps?.state?.data?.entity;
        if (!entity) continue;

        const name = entity.name || entity.title || `Spotify ${parsed.type}`;
        const cover = entity.coverArt?.sources?.[0]?.url || entity.visualIdentity?.image?.[0]?.url || '';
        let rawTracks = [];

        if (parsed.type === 'track') {
          rawTracks = [{
            id: `sp_${entity.id || parsed.id}`,
            title: entity.name || entity.title || 'Spotify Track',
            artist: (entity.artists || []).map((a) => a.name).join(', ') || 'Unknown Artist',
            duration: Math.round(Number(entity.duration || 0) / 1000),
            thumbnail: cover,
          }];
        } else {
          rawTracks = (entity.trackList || []).map((tr, i) => ({
            id: `sp_${parsed.id}_${i}_${(tr.title || '').slice(0, 10).replace(/\W/g, '')}`,
            title: tr.title || 'Unknown Title',
            artist: tr.subtitle || 'Unknown Artist',
            duration: Math.round(Number(tr.duration || 0) / 1000),
            thumbnail: cover,
          }));
        }

        if (rawTracks.length) {
          app.saved.playlists.unshift({
            id: `sp_pl_${Date.now()}`,
            name,
            source: 'spotify',
            tracks: rawTracks,
          });
          recordSpotifySeeds(rawTracks);
          saveState();
          renderLibrary();
          refreshRecommendations();
          status.textContent = `Imported "${name}" (${rawTracks.length} songs)!`;
          showToast(`Imported ${rawTracks.length} songs from Spotify`);
          $('spotifyUrlInput').value = '';
          return;
        }
      } catch {
        // Try next proxy
      }
    }

    // Fallback: Spotify public oEmbed API (works for single tracks / title preview)
    try {
      const resp = await fetchWithTimeout(`https://open.spotify.com/oembed?url=${encodeURIComponent(rawUrl)}`, 6000);
      if (resp.ok) {
        const meta = await resp.json();
        if (parsed.type === 'track' && meta.title) {
          const track = {
            id: `sp_${parsed.id}`,
            title: meta.title,
            artist: 'Spotify',
            duration: 0,
            thumbnail: meta.thumbnail_url || '',
          };
          app.saved.playlists.unshift({
            id: `sp_pl_${Date.now()}`,
            name: meta.title,
            source: 'spotify',
            tracks: [track],
          });
          saveState();
          renderLibrary();
          status.textContent = `Imported "${meta.title}"!`;
          return;
        }
      }
    } catch {}

    status.textContent = 'Could not load that link automatically. Make sure the playlist is Public, or use "Import CSV / TXT list".';
  }

  function importSpotifyCsvText(name, text) {
    const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    if (!lines.length) return;
    const tracks = [];
    const header = lines[0].toLowerCase();
    const isCsv = header.includes('track name') && header.includes('artist');

    if (isCsv) {
      const cols = lines[0].split(',').map((c) => c.replace(/^"|"$/g, '').trim().toLowerCase());
      const titleIdx = cols.findIndex((c) => c.includes('track name'));
      const artistIdx = cols.findIndex((c) => c.includes('artist name'));
      for (let i = 1; i < lines.length; i++) {
        const parts = lines[i].match(/(".*?"|[^",\s]+)(?=\s*,|\s*$)/g) || lines[i].split(',');
        const title = (parts[titleIdx] || '').replace(/^"|"$/g, '').trim();
        const artist = (parts[artistIdx] || '').replace(/^"|"$/g, '').trim();
        if (title) {
          tracks.push({ id: `csv_${Date.now()}_${i}`, title, artist: artist || 'Unknown Artist', duration: 0, thumbnail: '' });
        }
      }
    } else {
      lines.forEach((line, i) => {
        const [title, artist] = line.split(/\s+[-–—]\s+/);
        if (title?.trim()) {
          tracks.push({ id: `txt_${Date.now()}_${i}`, title: title.trim(), artist: (artist || 'Unknown Artist').trim(), duration: 0, thumbnail: '' });
        }
      });
    }

    if (!tracks.length) {
      showToast('No songs found in file.');
      return;
    }
    const plName = name.replace(/\.(csv|txt)$/i, '') || 'Imported Spotify Playlist';
    app.saved.playlists.unshift({ id: `sp_csv_${Date.now()}`, name: plName, source: 'spotify', tracks });
    recordSpotifySeeds(tracks);
    saveState();
    renderLibrary();
    refreshRecommendations();
    $('spotifyImportStatus').textContent = `Imported "${plName}" (${tracks.length} songs)!`;
    showToast(`Imported ${tracks.length} songs`);
  }

  // ---------- Spotify-based Recommendations (via fast CORS-safe iTunes API) ----------
  async function refreshRecommendations() {
    const seeds = [];
    if (app.saved.spotifySeeds?.length) {
      seeds.push(...app.saved.spotifySeeds);
    }
    if (app.saved.liked.length) {
      seeds.push(...app.saved.liked.slice(0, 5).map((t) => (t.artist || '').split(',')[0].trim()).filter(Boolean));
    }
    const uniqueSeeds = [...new Set(seeds.filter(Boolean))];
    const hasPersonal = uniqueSeeds.length > 0;
    const chosen = hasPersonal
      ? uniqueSeeds.sort(() => Math.random() - 0.5).slice(0, 3)
      : ['The Weeknd', 'Arijit Singh', 'Dua Lipa'];

    $('recsSubtitle').textContent = hasPersonal
      ? `Based on your Spotify imports & likes (${chosen.join(', ')})`
      : 'Import a Spotify playlist or like songs to personalize picks.';

    const existingIds = new Set([
      ...app.saved.liked.map((t) => t.title.toLowerCase()),
      ...app.saved.recent.map((t) => t.title.toLowerCase()),
    ]);

    const results = [];
    await Promise.all(chosen.map(async (artist) => {
      try {
        const resp = await fetchWithTimeout(`https://itunes.apple.com/search?media=music&entity=song&limit=6&term=${encodeURIComponent(artist)}`, 6000);
        if (!resp.ok) return;
        const data = await resp.json();
        for (const r of data.results || []) {
          if (!r.trackName || existingIds.has(r.trackName.toLowerCase())) continue;
          existingIds.add(r.trackName.toLowerCase());
          results.push({
            id: `it_${r.trackId}`,
            title: r.trackName,
            artist: r.artistName,
            duration: Math.round((r.trackTimeMillis || 0) / 1000),
            thumbnail: (r.artworkUrl100 || '').replace('100x100', '300x300'),
          });
        }
      } catch {}
    }));

    app.recommendations = results.sort(() => Math.random() - 0.5).slice(0, 8);
    renderRecommendations();
  }

  // ---------- Cross-Platform Listen Together (Android Protocol.kt compatible!) ----------
  function getSelectedServerUrl() {
    const sel = $('roomServerSelect').value;
    if (sel === 'custom') return $('customServerInput').value.trim() || DEFAULT_SERVER;
    return sel;
  }

  function showLobbyStatus(msg, isError = false) {
    const el = $('roomLobbyStatus');
    el.hidden = !msg;
    el.textContent = msg || '';
    el.style.borderColor = isError ? 'rgba(239,68,68,0.5)' : 'rgba(245,158,11,0.35)';
  }

  function updateRoomUI() {
    const r = app.room;
    $('roomLobby').hidden = r.connected;
    $('roomActive').hidden = !r.connected;
    $('sideRoomDot').hidden = !r.connected;
    $('bnavRoomDot').hidden = !r.connected;
    $('headerRoomDot').classList.toggle('connected', r.connected);
    $('headerRoomLabel').textContent = r.connected ? `Room ${r.code}` : 'Listen Together';

    if (r.connected) {
      $('activeRoomCode').textContent = r.code;
      $('roomRoleBadge').textContent = r.isHost ? 'Host' : 'Guest';
      $('participantControlWrap').hidden = !r.isHost;
      $('participantControlToggle').checked = !!r.allowParticipantControl;
      $('roomMemberCount').textContent = String(r.users.length);
      $('roomMemberList').innerHTML = r.users.map((u) => `
        <li class="member-item">
          <span class="member-name">${escapeHtml(u.username)}${u.user_id === r.userId ? ' (you)' : ''}</span>
          <span class="member-badge">${u.is_host ? 'Host' : (u.is_connected === false ? 'Offline' : 'Synced')}</span>
        </li>
      `).join('');

      const jrPanel = $('joinRequestsPanel');
      jrPanel.hidden = !(r.isHost && r.pendingJoins.length);
      $('joinRequestsList').innerHTML = r.pendingJoins.map((req) => `
        <div class="request-row">
          <span><strong>${escapeHtml(req.username)}</strong> wants to join</span>
          <div class="request-actions">
            <button type="button" class="btn btn-primary btn-sm" data-approve-join="${escapeHtml(req.user_id)}">Approve</button>
            <button type="button" class="btn btn-danger btn-sm" data-reject-join="${escapeHtml(req.user_id)}">Reject</button>
          </div>
        </div>
      `).join('');

      const sugPanel = $('suggestionsPanel');
      sugPanel.hidden = !(r.isHost && r.pendingSuggestions.length);
      $('suggestionsList').innerHTML = r.pendingSuggestions.map((s) => `
        <div class="request-row">
          <span><strong>${escapeHtml(s.track_info?.title || 'Song')}</strong> · from ${escapeHtml(s.from_username || 'Guest')}</span>
          <div class="request-actions">
            <button type="button" class="btn btn-primary btn-sm" data-approve-sug="${escapeHtml(s.suggestion_id)}">Play</button>
            <button type="button" class="btn btn-danger btn-sm" data-reject-sug="${escapeHtml(s.suggestion_id)}">Skip</button>
          </div>
        </div>
      `).join('');

      const chatEl = $('chatMessages');
      if (!r.messages.length) {
        chatEl.innerHTML = '<div class="chat-empty">Say hi to everyone in the room!</div>';
      } else {
        chatEl.innerHTML = r.messages.map((m) => (
          m.system
            ? `<div class="chat-msg system">${escapeHtml(m.text)}</div>`
            : `<div class="chat-msg"><div class="chat-msg-author">${escapeHtml(m.username)}</div><div>${escapeHtml(m.text)}</div></div>`
        )).join('');
        chatEl.scrollTop = chatEl.scrollHeight;
      }
    }
    updatePlayerUI();
  }

  function addChatMessage(username, text, system = false) {
    app.room.messages.push({ username, text, system });
    if (app.room.messages.length > 80) app.room.messages.shift();
    updateRoomUI();
  }

  function sendWs(type, payload = null) {
    if (!app.ws || app.ws.readyState !== WebSocket.OPEN) return false;
    app.ws.send(JSON.stringify(payload !== null ? { type, payload } : { type }));
    return true;
  }

  function sendRoomPlayback(action, trackId = null, positionMs = null, trackInfo = null, queue = null) {
    if (!app.room.connected) return;
    const payload = { action };
    if (trackId) payload.track_id = trackId;
    if (typeof positionMs === 'number') payload.position = Math.max(0, Math.floor(positionMs));
    if (trackInfo) {
      payload.track_info = {
        id: trackInfo.ytId || trackInfo.id,
        title: trackInfo.title,
        artist: trackInfo.artist,
        duration: Math.floor((trackInfo.duration || 0) * 1000),
        thumbnail: thumbFor(trackInfo),
      };
    }
    if (queue) {
      payload.queue = queue.map((t) => ({
        id: t.ytId || t.id,
        title: t.title,
        artist: t.artist,
        duration: Math.floor((t.duration || 0) * 1000),
        thumbnail: thumbFor(t),
      }));
    }
    sendWs('playback_action', payload);
  }

  function suggestTrackToRoom(track) {
    if (!app.room.connected) return;
    sendWs('suggest_track', {
      track_info: {
        id: track.ytId || track.id,
        title: track.title,
        artist: track.artist,
        duration: Math.floor((track.duration || 0) * 1000),
        thumbnail: thumbFor(track),
      },
    });
    showToast(`Suggested "${track.title}" to the room host`);
  }

  function normalizeTrack(info) {
    if (!info || !info.id) return null;
    const rawDur = Number(info.duration || 0);
    return {
      id: info.id,
      title: info.title || 'Unknown Title',
      artist: info.artist || 'Unknown Artist',
      duration: rawDur > 10000 ? Math.round(rawDur / 1000) : rawDur,
      thumbnail: info.thumbnail || (isRealYouTubeId(info.id) ? `https://i.ytimg.com/vi/${info.id}/hqdefault.jpg` : ''),
    };
  }

  function applyRoomState(state) {
    if (!state) return;
    app.room.code = state.room_code || app.room.code;
    app.room.hostId = state.host_id || app.room.hostId;
    app.room.isHost = app.room.hostId === app.room.userId;
    app.room.allowParticipantControl = Boolean(state.allow_participant_control);
    app.room.users = Array.isArray(state.users) ? state.users : [];
    if (Array.isArray(state.queue) && state.queue.length) {
      app.queue = state.queue.map(normalizeTrack).filter(Boolean);
      renderQueue();
    }
    if (state.current_track) {
      const t = normalizeTrack(state.current_track);
      const posSec = Number(state.position || 0) / 1000;
      if (t) {
        if (!app.currentTrack || (app.currentTrack.ytId || app.currentTrack.id) !== t.id) {
          playTrack(t, { startSeconds: posSec, fromRemote: true });
        } else if (Math.abs(getCurrentPosition() - posSec) > 2.5) {
          seekToSeconds(posSec);
        }
        if (state.is_playing && !app.isPlaying) togglePlayPause(true);
        else if (!state.is_playing && app.isPlaying) togglePlayPause(true);
      }
    }
    updateRoomUI();
  }

  function connectAndSend(onOpenMessage) {
    const username = $('roomUsername').value.trim();
    if (!username) {
      showLobbyStatus('Please enter your display name first.', true);
      $('roomUsername').focus();
      return;
    }
    app.saved.username = username;
    const serverUrl = getSelectedServerUrl();
    app.saved.serverUrl = serverUrl;
    saveState();

    disconnectRoom(false);
    showLobbyStatus('Connecting to Listen Together server…');

    let ws;
    try { ws = new WebSocket(serverUrl); } catch {
      showLobbyStatus('Invalid WebSocket server URL.', true);
      return;
    }
    app.ws = ws;

    ws.onopen = () => {
      sendWs(onOpenMessage.type, onOpenMessage.payload);
      clearInterval(app.wsPingTimer);
      app.wsPingTimer = setInterval(() => sendWs('ping'), 25000);
    };
    ws.onmessage = (event) => {
      let msg;
      try { msg = JSON.parse(event.data); } catch { return; }
      handleServerMessage(msg);
    };
    ws.onerror = () => {
      showLobbyStatus('Could not reach the sync server. Try switching server or check your connection.', true);
    };
    ws.onclose = () => {
      clearInterval(app.wsPingTimer);
      if (app.room.connected) {
        app.room.connected = false;
        updateRoomUI();
        showLobbyStatus('Disconnected from room.', true);
      }
    };
  }

  function handleServerMessage(msg) {
    const { type, payload = {} } = msg || {};
    switch (type) {
      case 'room_created':
        app.room.connected = true;
        app.room.code = payload.room_code;
        app.room.userId = payload.user_id;
        app.room.sessionToken = payload.session_token || '';
        app.room.isHost = true;
        app.room.hostId = payload.user_id;
        app.room.users = [{ user_id: payload.user_id, username: app.saved.username, is_host: true, is_connected: true }];
        app.room.messages = [];
        showLobbyStatus('');
        addChatMessage('', `Room ${payload.room_code} created! Share this code with Android or iPhone friends.`, true);
        updateRoomUI();
        showToast(`Room ${payload.room_code} ready!`);
        break;
      case 'join_request':
        app.room.pendingJoins = app.room.pendingJoins.filter((r) => r.user_id !== payload.user_id);
        app.room.pendingJoins.push(payload);
        updateRoomUI();
        showToast(`${payload.username} wants to join!`);
        break;
      case 'join_approved':
        app.room.connected = true;
        app.room.code = payload.room_code;
        app.room.userId = payload.user_id;
        app.room.sessionToken = payload.session_token || '';
        app.room.messages = [];
        showLobbyStatus('');
        addChatMessage('', `Joined room ${payload.room_code}!`, true);
        applyRoomState(payload.state);
        showToast(`Joined room ${payload.room_code}`);
        break;
      case 'join_rejected':
        showLobbyStatus(`Join rejected: ${payload.reason || 'Host declined request.'}`, true);
        disconnectRoom(false);
        break;
      case 'user_joined':
        if (!app.room.users.some((u) => u.user_id === payload.user_id)) {
          app.room.users.push({ user_id: payload.user_id, username: payload.username, is_host: false, is_connected: true });
        }
        addChatMessage('', `${payload.username} joined the room`, true);
        break;
      case 'user_left':
        app.room.users = app.room.users.filter((u) => u.user_id !== payload.user_id);
        addChatMessage('', `${payload.username || 'A listener'} left the room`, true);
        break;
      case 'host_changed':
        app.room.hostId = payload.new_host_id || payload.host_id;
        app.room.isHost = app.room.hostId === app.room.userId;
        app.room.users = app.room.users.map((u) => ({ ...u, is_host: u.user_id === app.room.hostId }));
        addChatMessage('', 'Room host changed', true);
        break;
      case 'kicked':
        showToast(`Removed from room: ${payload.reason || ''}`);
        disconnectRoom(false);
        break;
      case 'room_settings_changed':
        app.room.allowParticipantControl = Boolean(payload.allow_participant_control);
        updateRoomUI();
        break;
      case 'sync_state':
        applyRoomState(payload);
        break;
      case 'sync_playback': {
        const action = payload.action;
        const posSec = Number(payload.position || 0) / 1000;
        if (action === 'change_track' && payload.track_info) {
          const t = normalizeTrack(payload.track_info);
          if (t) playTrack(t, { startSeconds: posSec, fromRemote: true });
        } else if (action === 'play') {
          if (Math.abs(getCurrentPosition() - posSec) > 2) seekToSeconds(posSec);
          if (!app.isPlaying) togglePlayPause(true);
        } else if (action === 'pause') {
          if (app.isPlaying) togglePlayPause(true);
          seekToSeconds(posSec);
        } else if (action === 'seek') {
          seekToSeconds(posSec);
        } else if (action === 'queue_add' && payload.track_info) {
          const t = normalizeTrack(payload.track_info);
          if (t) { app.queue.push(t); renderQueue(); }
        } else if (action === 'queue_clear') {
          app.queue = [];
          renderQueue();
        } else if (action === 'sync_queue' && Array.isArray(payload.queue)) {
          app.queue = payload.queue.map(normalizeTrack).filter(Boolean);
          renderQueue();
        }
        break;
      }
      case 'suggestion_received':
        app.room.pendingSuggestions.push(payload);
        updateRoomUI();
        showToast(`Suggestion from ${payload.from_username || 'Guest'}`);
        break;
      case 'chat':
        addChatMessage(payload.username || 'Listener', payload.message || '', false);
        break;
      case 'error':
        showLobbyStatus(payload.message || 'Room error occurred.', true);
        showToast(payload.message || 'Room error');
        break;
      default:
        break;
    }
  }

  function disconnectRoom(notify = true) {
    if (notify && app.ws?.readyState === WebSocket.OPEN) sendWs('leave_room');
    clearInterval(app.wsPingTimer);
    if (app.ws) { try { app.ws.close(); } catch {} app.ws = null; }
    app.room.connected = false;
    app.room.code = '';
    app.room.isHost = false;
    app.room.users = [];
    app.room.pendingJoins = [];
    app.room.pendingSuggestions = [];
    updateRoomUI();
  }

  // ---------- Event Wiring ----------
  function init() {
    setGreeting();
    setupIosBanner();
    setupBgAudio();
    startProgressLoop();

    $('roomUsername').value = app.saved.username || '';
    if (app.saved.serverUrl && app.saved.serverUrl !== DEFAULT_SERVER && app.saved.serverUrl !== 'wss://devilmi-vivi-music-listen-together.hf.space') {
      $('roomServerSelect').value = 'custom';
      $('customServerInput').value = app.saved.serverUrl;
      $('customServerInput').hidden = false;
    } else if (app.saved.serverUrl) {
      $('roomServerSelect').value = app.saved.serverUrl;
    }

    document.querySelectorAll('.nav-btn, .bnav-btn').forEach((btn) => {
      btn.addEventListener('click', () => switchTab(btn.dataset.tab));
    });
    $('headerRoomBtn').addEventListener('click', () => switchTab('rooms'));
    $('homeQuickSearch').addEventListener('click', () => switchTab('search'));
    $('homeCreateRoomBtn').addEventListener('click', () => {
      switchTab('rooms');
      if (app.saved.username) $('createRoomBtn').click();
      else $('roomUsername').focus();
    });
    $('homeJoinRoomBtn').addEventListener('click', () => {
      switchTab('rooms');
      $('joinCodeInput').focus();
    });
    $('clearRecentBtn').addEventListener('click', () => {
      app.saved.recent = [];
      saveState();
      renderRecent();
    });
    $('refreshRecsBtn').addEventListener('click', () => refreshRecommendations());
    $('shufflePicksBtn').addEventListener('click', () => {
      app.queue = [...QUICK_PICKS].sort(() => Math.random() - 0.5);
      app.queueIndex = 0;
      playTrack(app.queue[0], { fromQueueIndex: 0 });
    });

    // Search
    const searchInput = $('searchInput');
    searchInput.addEventListener('input', () => { $('clearSearchBtn').hidden = !searchInput.value; });
    $('clearSearchBtn').addEventListener('click', () => {
      searchInput.value = '';
      $('clearSearchBtn').hidden = true;
      searchInput.focus();
    });
    $('searchForm').addEventListener('submit', (e) => {
      e.preventDefault();
      performSearch(searchInput.value);
    });
    $('moodChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.chip');
      if (!chip) return;
      searchInput.value = chip.dataset.query;
      $('clearSearchBtn').hidden = false;
      performSearch(chip.dataset.query);
    });

    // Spotify Import
    $('spotifyImportForm').addEventListener('submit', (e) => {
      e.preventDefault();
      importSpotifyUrl($('spotifyUrlInput').value.trim());
    });
    $('spotifyCsvInput').addEventListener('change', async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      importSpotifyCsvText(file.name, await file.text());
      e.target.value = '';
    });

    // Rooms
    $('roomServerSelect').addEventListener('change', (e) => {
      $('customServerInput').hidden = e.target.value !== 'custom';
    });
    $('createRoomBtn').addEventListener('click', () => {
      connectAndSend({ type: 'create_room', payload: { username: $('roomUsername').value.trim() } });
    });
    $('joinRoomForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const code = $('joinCodeInput').value.trim().toUpperCase();
      if (!code) { showLobbyStatus('Enter a 6-character room code.', true); return; }
      connectAndSend({ type: 'join_room', payload: { room_code: code, username: $('roomUsername').value.trim() } });
    });
    $('leaveRoomBtn').addEventListener('click', () => disconnectRoom(true));
    $('requestSyncBtn').addEventListener('click', () => { sendWs('request_sync'); showToast('Sync requested'); });
    $('copyRoomCodeBtn').addEventListener('click', async () => {
      try { await navigator.clipboard.writeText(app.room.code); showToast(`Copied room code ${app.room.code}`); }
      catch { showToast(`Room code: ${app.room.code}`); }
    });
    $('copyRoomLinkBtn').addEventListener('click', async () => {
      const url = `${location.origin}${location.pathname}?room=${encodeURIComponent(app.room.code)}`;
      try { await navigator.clipboard.writeText(url); showToast('Invite link copied!'); }
      catch { showToast(url); }
    });
    $('participantControlToggle').addEventListener('change', (e) => {
      sendWs('update_room_settings', { allow_participant_control: e.target.checked });
    });
    $('roomSearchTrackBtn').addEventListener('click', () => switchTab('search'));
    $('joinRequestsList').addEventListener('click', (e) => {
      const ap = e.target.closest('[data-approve-join]');
      const rj = e.target.closest('[data-reject-join]');
      if (ap) {
        const uid = ap.dataset.approveJoin;
        sendWs('approve_join', { user_id: uid });
        app.room.pendingJoins = app.room.pendingJoins.filter((r) => r.user_id !== uid);
        updateRoomUI();
      } else if (rj) {
        const uid = rj.dataset.rejectJoin;
        sendWs('reject_join', { user_id: uid, reason: 'Declined by host' });
        app.room.pendingJoins = app.room.pendingJoins.filter((r) => r.user_id !== uid);
        updateRoomUI();
      }
    });
    $('suggestionsList').addEventListener('click', (e) => {
      const ap = e.target.closest('[data-approve-sug]');
      const rj = e.target.closest('[data-reject-sug]');
      if (ap) {
        const sid = ap.dataset.approveSug;
        const sug = app.room.pendingSuggestions.find((s) => s.suggestion_id === sid);
        sendWs('approve_suggestion', { suggestion_id: sid });
        if (sug?.track_info) { const t = normalizeTrack(sug.track_info); if (t) playTrack(t); }
        app.room.pendingSuggestions = app.room.pendingSuggestions.filter((s) => s.suggestion_id !== sid);
        updateRoomUI();
      } else if (rj) {
        const sid = rj.dataset.rejectSug;
        sendWs('reject_suggestion', { suggestion_id: sid, reason: 'Skipped by host' });
        app.room.pendingSuggestions = app.room.pendingSuggestions.filter((s) => s.suggestion_id !== sid);
        updateRoomUI();
      }
    });
    $('chatForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const text = $('chatInput').value.trim();
      if (!text || !app.room.connected) return;
      sendWs('chat', { message: text });
      $('chatInput').value = '';
    });

    // Mini & Full Player
    $('openNowPlayingBtn').addEventListener('click', () => { $('nowPlayingSheet').hidden = false; });
    $('closeNowPlayingBtn').addEventListener('click', () => { $('nowPlayingSheet').hidden = true; });
    $('miniPlayBtn').addEventListener('click', () => togglePlayPause());
    $('playBtn').addEventListener('click', () => togglePlayPause());
    $('miniNextBtn').addEventListener('click', () => playNext(true));
    $('nextBtn').addEventListener('click', () => playNext(true));
    $('prevBtn').addEventListener('click', () => playPrev());
    $('miniLikeBtn').addEventListener('click', () => { toggleLike(app.currentTrack); renderAllLists(); });
    $('npLikeBtn').addEventListener('click', () => { toggleLike(app.currentTrack); renderAllLists(); });
    $('shuffleBtn').addEventListener('click', () => {
      app.shuffle = !app.shuffle;
      $('shuffleBtn').style.color = app.shuffle ? 'var(--accent-hover)' : '';
      showToast(app.shuffle ? 'Shuffle on' : 'Shuffle off');
    });
    $('repeatBtn').addEventListener('click', () => {
      app.repeat = !app.repeat;
      $('repeatBtn').style.color = app.repeat ? 'var(--accent-hover)' : '';
      showToast(app.repeat ? 'Repeat track on' : 'Repeat off');
    });
    $('seekBar').addEventListener('input', (e) => {
      if (!app.currentTrack) return;
      const dur = getCurrentDuration();
      if (dur > 0) {
        const target = (Number(e.target.value) / 100) * dur;
        seekToSeconds(target);
        if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', app.currentTrack.ytId || app.currentTrack.id, Math.floor(target * 1000));
      }
    });
    document.querySelectorAll('.np-tab').forEach((tab) => {
      tab.addEventListener('click', () => {
        document.querySelectorAll('.np-tab').forEach((t) => t.classList.remove('active'));
        document.querySelectorAll('.np-pane').forEach((p) => p.classList.remove('active'));
        tab.classList.add('active');
        const map = { player: 'npPanePlayer', lyrics: 'npPaneLyrics', queue: 'npPaneQueue' };
        $(map[tab.dataset.np])?.classList.add('active');
      });
    });
    $('clearQueueBtn').addEventListener('click', () => {
      app.queue = app.currentTrack ? [app.currentTrack] : [];
      app.queueIndex = app.currentTrack ? 0 : -1;
      renderQueue();
      if (app.room.connected && canControlRoom()) sendRoomPlayback('queue_clear');
    });
    $('npAddToPlaylistBtn').addEventListener('click', () => {
      if (!app.currentTrack) return;
      if (!app.saved.playlists.length) {
        const name = prompt('Create a new playlist name:');
        if (!name || !name.trim()) return;
        app.saved.playlists.push({ id: `pl_${Date.now()}`, name: name.trim(), tracks: [app.currentTrack] });
        saveState();
        renderLibrary();
        showToast(`Added to "${name.trim()}"`);
        return;
      }
      const names = app.saved.playlists.map((p, i) => `${i + 1}. ${p.name}`).join('\n');
      const choice = prompt(`Add "${app.currentTrack.title}" to which playlist?\n${names}\n(Enter number)`);
      const idx = Number(choice) - 1;
      if (idx >= 0 && idx < app.saved.playlists.length) {
        const pl = app.saved.playlists[idx];
        if (!pl.tracks.some((t) => t.id === app.currentTrack.id)) pl.tracks.push(app.currentTrack);
        saveState();
        renderLibrary();
        showToast(`Added to "${pl.name}"`);
      }
    });

    // Library
    $('newPlaylistBtn').addEventListener('click', () => {
      const name = prompt('Playlist name:');
      if (!name || !name.trim()) return;
      app.saved.playlists.push({ id: `pl_${Date.now()}`, name: name.trim(), tracks: [] });
      saveState();
      renderLibrary();
      showToast(`Created "${name.trim()}"`);
    });
    $('playAllLikedBtn').addEventListener('click', () => {
      if (!app.saved.liked.length) return;
      app.queue = [...app.saved.liked];
      app.queueIndex = 0;
      playTrack(app.saved.liked[0], { fromQueueIndex: 0 });
    });
    $('exportBackupBtn').addEventListener('click', () => {
      const blob = new Blob([JSON.stringify(app.saved, null, 2)], { type: 'application/json' });
      const a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = `dande-music-backup-${new Date().toISOString().slice(0, 10)}.json`;
      a.click();
      URL.revokeObjectURL(a.href);
      showToast('Backup exported');
    });
    $('importBackupInput').addEventListener('change', async (e) => {
      const file = e.target.files?.[0];
      if (!file) return;
      try {
        const data = JSON.parse(await file.text());
        app.saved = { ...defaultState, ...data };
        saveState();
        renderAllLists();
        refreshRecommendations();
        showToast('Backup restored!');
      } catch {
        showToast('Invalid backup file');
      }
      e.target.value = '';
    });

    // Handle invite link ?room=CODE
    const urlParams = new URLSearchParams(location.search);
    const inviteRoom = urlParams.get('room');
    if (inviteRoom) {
      $('joinCodeInput').value = inviteRoom.toUpperCase();
      switchTab('rooms');
      showLobbyStatus(`Enter your display name and tap Join to enter room ${inviteRoom.toUpperCase()}.`);
    }

    renderAllLists();
    refreshRecommendations();

    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('sw.js').catch(() => {});
    }
  }

  document.addEventListener('DOMContentLoaded', init);
})();
