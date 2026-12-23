(() => {
  'use strict';

  const STORAGE_KEY = 'dande_music_web_v1';
  const DEFAULT_SERVER = 'wss://metroserverx.meowery.eu/ws';
  const RING_CIRCUMFERENCE = 2 * Math.PI * 23; // 144.51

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

  const QUICK_PICKS = [
    { id: '4NRXx6U8ABQ', title: 'Blinding Lights', artist: 'The Weeknd', duration: 202, thumbnail: 'https://i.ytimg.com/vi/4NRXx6U8ABQ/maxresdefault.jpg' },
    { id: 'kTJczUoc26U', title: 'STAY', artist: 'The Kid LAROI & Justin Bieber', duration: 158, thumbnail: 'https://i.ytimg.com/vi/kTJczUoc26U/hqdefault.jpg' },
    { id: 'JGwWNGJdvx8', title: 'Shape of You', artist: 'Ed Sheeran', duration: 263, thumbnail: 'https://i.ytimg.com/vi/JGwWNGJdvx8/hqdefault.jpg' },
    { id: 'fJ9rUzIMcZQ', title: 'Bohemian Rhapsody', artist: 'Queen', duration: 355, thumbnail: 'https://i.ytimg.com/vi/fJ9rUzIMcZQ/hqdefault.jpg' },
    { id: 'jfKfPfyJRdk', title: 'lofi hip hop radio', artist: 'Lofi Girl', duration: 0, thumbnail: 'https://i.ytimg.com/vi/jfKfPfyJRdk/hqdefault.jpg' },
  ];

  const TOP_CHARTS = [
    { id: '4NRXx6U8ABQ', title: 'Blinding Lights', artist: 'The Weeknd · 4.6B plays', duration: 202, thumbnail: 'https://i.ytimg.com/vi/4NRXx6U8ABQ/hqdefault.jpg' },
    { id: 'JGwWNGJdvx8', title: 'Shape of You', artist: 'Ed Sheeran · 4.1B plays', duration: 263, thumbnail: 'https://i.ytimg.com/vi/JGwWNGJdvx8/hqdefault.jpg' },
    { id: 'kTJczUoc26U', title: 'STAY', artist: 'The Kid LAROI & Justin Bieber · 3.3B plays', duration: 158, thumbnail: 'https://i.ytimg.com/vi/kTJczUoc26U/hqdefault.jpg' },
    { id: 'fJ9rUzIMcZQ', title: 'Bohemian Rhapsody', artist: 'Queen · 2.6B plays', duration: 355, thumbnail: 'https://i.ytimg.com/vi/fJ9rUzIMcZQ/hqdefault.jpg' },
    { id: 'dQw4w9WgXcQ', title: 'Never Gonna Give You Up', artist: 'Rick Astley · 1.6B plays', duration: 213, thumbnail: 'https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg' },
    { id: '09R8_2nJtjg', title: 'Sugar', artist: 'Maroon 5 · 4.1B plays', duration: 301, thumbnail: 'https://i.ytimg.com/vi/09R8_2nJtjg/hqdefault.jpg' },
    { id: 'OPf0YbXqDm0', title: 'Uptown Funk', artist: 'Mark Ronson ft. Bruno Mars', duration: 270, thumbnail: 'https://i.ytimg.com/vi/OPf0YbXqDm0/hqdefault.jpg' },
    { id: 'RgKAFK5djSk', title: 'See You Again', artist: 'Wiz Khalifa ft. Charlie Puth', duration: 237, thumbnail: 'https://i.ytimg.com/vi/RgKAFK5djSk/hqdefault.jpg' },
    { id: 'hT_nvWreIhg', title: 'Counting Stars', artist: 'OneRepublic', duration: 283, thumbnail: 'https://i.ytimg.com/vi/hT_nvWreIhg/hqdefault.jpg' },
    { id: '60ItHLz5WEA', title: 'Faded', artist: 'Alan Walker', duration: 212, thumbnail: 'https://i.ytimg.com/vi/60ItHLz5WEA/hqdefault.jpg' },
  ];

  const TRENDING_ARTISTS = [
    { name: 'The Weeknd', sub: 'Pop · R&B', img: 'https://i.ytimg.com/vi/4NRXx6U8ABQ/hqdefault.jpg', query: 'The Weeknd hits' },
    { name: 'Arijit Singh', sub: 'Bollywood', img: 'https://i.ytimg.com/vi/IJq0yyWug1k/hqdefault.jpg', query: 'Arijit Singh best songs' },
    { name: 'Ed Sheeran', sub: 'Pop', img: 'https://i.ytimg.com/vi/JGwWNGJdvx8/hqdefault.jpg', query: 'Ed Sheeran top songs' },
    { name: 'Alan Walker', sub: 'EDM', img: 'https://i.ytimg.com/vi/60ItHLz5WEA/hqdefault.jpg', query: 'Alan Walker songs' },
    { name: 'Queen', sub: 'Rock', img: 'https://i.ytimg.com/vi/fJ9rUzIMcZQ/hqdefault.jpg', query: 'Queen greatest hits' },
  ];

  const defaultState = {
    liked: [],
    playlists: [],
    recent: [],
    spotifySeeds: [],
    username: '',
    serverUrl: DEFAULT_SERVER,
    theme: 'light',
    iosBannerDismissed: false,
  };

  function loadState() {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return { ...defaultState };
      return { ...defaultState, ...JSON.parse(raw) };
    } catch {
      return { ...defaultState };
    }
  }

  function saveState() {
    try { localStorage.setItem(STORAGE_KEY, JSON.stringify(app.saved)); } catch {}
  }

  const app = {
    saved: loadState(),
    bgAudio: null,
    ytPlayer: null,
    ytReady: false,
    playbackMode: 'none',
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
    chartPage: 0,
    activeNpPane: 'player', // 'player' | 'lyrics' | 'queue'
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

  function showToast(msg, ms = 2500) {
    const el = $('toast');
    el.textContent = msg;
    el.hidden = false;
    clearTimeout(showToast._t);
    showToast._t = setTimeout(() => { el.hidden = true; }, ms);
  }

  function formatTime(sec) {
    sec = Math.max(0, Math.floor(sec || 0));
    return `${Math.floor(sec / 60)}:${String(sec % 60).padStart(2, '0')}`;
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

  function applyTheme(theme) {
    const t = theme === 'dark' ? 'dark' : 'light';
    app.saved.theme = t;
    document.documentElement.setAttribute('data-theme', t);
    $('metaThemeColor')?.setAttribute('content', t === 'dark' ? '#111014' : '#fefefe');
    const btn = $('themeToggleBtn');
    if (btn) btn.textContent = t === 'dark' ? 'Light Mode' : 'Dark Mode';
    saveState();
  }

  function getCurrentPosition() {
    if (app.playbackMode === 'audio' && app.bgAudio) return Number(app.bgAudio.currentTime || 0);
    if (app.playbackMode === 'youtube' && app.ytReady && app.ytPlayer?.getCurrentTime) return Number(app.ytPlayer.getCurrentTime() || 0);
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

  async function fetchWithTimeout(url, ms = 7000) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), ms);
    try { return await fetch(url, { signal: ctrl.signal }); } finally { clearTimeout(timer); }
  }

  // ---------- Direct Audio Stream Resolver ----------
  function pickBestAudioStream(streams) {
    if (!Array.isArray(streams) || !streams.length) return null;
    const usable = streams.filter((s) => s && s.url && (s.mimeType || '').startsWith('audio/'));
    if (!usable.length) return null;
    const mp4 = usable.filter((s) => /audio\/(mp4|m4a)/i.test(s.mimeType || ''));
    const pool = (isIosSafari && mp4.length) ? mp4 : (mp4.length ? mp4 : usable);
    pool.sort((a, b) => {
      const score = (br) => (br >= 96000 && br <= 192000 ? 1000000 + br : br);
      return score(Number(b.bitrate || 0)) - score(Number(a.bitrate || 0));
    });
    return pool[0].url;
  }

  async function resolveAudioStreamUrl(videoId) {
    for (const base of PIPED_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/streams/${encodeURIComponent(videoId)}`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const url = pickBestAudioStream(data.audioStreams);
        if (url) return url;
      } catch {}
    }
    for (const base of INVIDIOUS_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/api/v1/videos/${encodeURIComponent(videoId)}?fields=adaptiveFormats`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const formats = (data.adaptiveFormats || []).map((f) => ({ url: f.url, mimeType: f.type || '', bitrate: Number(f.bitrate || 0) }));
        const url = pickBestAudioStream(formats);
        if (url) return url;
      } catch {}
    }
    return null;
  }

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
          track.ytId = extractYouTubeId(first.url);
          return track.ytId;
        }
      } catch {}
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
      } catch {}
    }
    return null;
  }

  // ---------- Navigation ----------
  function switchTab(tab) {
    document.querySelectorAll('.view').forEach((v) => v.classList.remove('active'));
    document.querySelectorAll('.fnav-btn').forEach((b) => b.classList.toggle('active', b.dataset.tab === tab));
    const view = $(`view-${tab}`);
    if (view) view.classList.add('active');
    if (tab === 'library') renderLibrary();
    window.scrollTo({ top: 0, behavior: 'instant' });
  }

  function switchNpPane(pane) {
    app.activeNpPane = pane;
    document.querySelectorAll('.np-pane').forEach((p) => p.classList.remove('active'));
    const map = { player: 'npPanePlayer', lyrics: 'npPaneLyrics', queue: 'npPaneQueue' };
    $(map[pane])?.classList.add('active');
    $('npArtFullWrap').classList.toggle('dimmed', pane !== 'player');
    $('npLyricsTabBtn').classList.toggle('active', pane === 'lyrics');
    $('npQueueTabBtn').classList.toggle('active', pane === 'queue');
  }

  function setupIosBanner() {
    const isIos = /iphone|ipad|ipod/i.test(navigator.userAgent);
    const isStandalone = window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true;
    if (isIos && !isStandalone && !app.saved.iosBannerDismissed) $('iosInstallBanner').hidden = false;
    $('dismissIosBanner').addEventListener('click', () => {
      app.saved.iosBannerDismissed = true;
      saveState();
      $('iosInstallBanner').hidden = true;
    });
  }

  // ---------- Rendering ----------
  function chartRowHtml(track, opts = {}) {
    const playing = app.currentTrack?.id === track.id;
    const liked = isLiked(track.id);
    const rankHtml = typeof opts.rank === 'number' ? `<span class="chart-rank">${opts.rank}</span>` : '';
    const rightAction = opts.removeFromQueue
      ? `<button type="button" class="row-icon-btn" data-action="remove-queue" data-idx="${opts.idx}" title="Remove">✕</button>`
      : (app.room.connected && !canControlRoom()
          ? `<button type="button" class="row-icon-btn" data-action="suggest" data-id="${escapeHtml(track.id)}" title="Suggest">📨</button>`
          : `<button type="button" class="row-icon-btn" data-action="queue" data-id="${escapeHtml(track.id)}" title="Add to queue">＋</button>`);

    return `
      <div class="chart-row ${playing ? 'playing' : ''}" data-track-id="${escapeHtml(track.id)}">
        ${rankHtml}
        <button type="button" class="chart-main" data-action="play" data-id="${escapeHtml(track.id)}">
          <img class="chart-thumb" src="${escapeHtml(thumbFor(track))}" alt="" loading="lazy" />
          <div class="chart-meta">
            <div class="chart-title">${escapeHtml(track.title)}</div>
            <div class="chart-artist">${escapeHtml(track.artist)}</div>
          </div>
        </button>
        <button type="button" class="row-icon-btn ${liked ? 'liked' : ''}" data-action="like" data-id="${escapeHtml(track.id)}" title="Like">${liked ? '♥' : '♡'}</button>
        ${rightAction}
      </div>
    `;
  }

  function bindChartList(container, tracks, isQueue = false) {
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
      const track = tracks.find((t) => t.id === btn.dataset.id);
      if (!track) return;
      if (action === 'play') {
        if (isQueue) {
          playTrack(track, { fromQueueIndex: tracks.findIndex((t) => t.id === track.id) });
        } else if (app.room.connected && !canControlRoom()) {
          suggestTrackToRoom(track);
        } else {
          app.queue = [...tracks];
          app.queueIndex = tracks.findIndex((t) => t.id === track.id);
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
    const el = $('quickPicksCarousel');
    el.innerHTML = QUICK_PICKS.map((t) => `
      <button type="button" class="hero-card" data-id="${escapeHtml(t.id)}">
        <img src="${escapeHtml(thumbFor(t))}" alt="${escapeHtml(t.title)}" loading="lazy" />
        <div class="hero-card-scrim">
          <div class="hero-card-title">${escapeHtml(t.title)}</div>
          <div class="hero-card-artist">${escapeHtml(t.artist)}</div>
        </div>
      </button>
    `).join('');
    el.onclick = (e) => {
      const card = e.target.closest('.hero-card');
      if (!card) return;
      const track = QUICK_PICKS.find((t) => t.id === card.dataset.id);
      if (track) {
        app.queue = [...QUICK_PICKS];
        app.queueIndex = QUICK_PICKS.indexOf(track);
        playTrack(track, { fromQueueIndex: app.queueIndex });
      }
    };
  }

  function renderHomePlaylists() {
    const row = $('homePlaylistsRow');
    const likedCard = `
      <button type="button" class="square-card" data-kind="liked">
        <div class="square-card-art liked-gradient">
          <svg viewBox="0 0 24 24" fill="currentColor"><path d="M1 21h4V9H1v12zm22-11c0-1.1-.9-2-2-2h-6.31l.95-4.57.03-.32c0-.41-.17-.79-.44-1.06L14.17 1 7.59 7.59C7.22 7.95 7 8.45 7 9v10c0 1.1.9 2 2 2h9c.83 0 1.54-.5 1.84-1.22l3.02-7.05c.09-.23.14-.47.14-.73v-2z"/></svg>
        </div>
        <span class="square-card-title">Liked Music</span>
        <span class="square-card-sub">Auto playlist · ${app.saved.liked.length}</span>
      </button>
    `;
    const userCards = app.saved.playlists.slice(0, 6).map((pl) => `
      <button type="button" class="square-card" data-pl-id="${escapeHtml(pl.id)}">
        <div class="square-card-art">
          <img src="${escapeHtml(pl.tracks[0] ? thumbFor(pl.tracks[0]) : 'icons/icon-192.png')}" alt="" loading="lazy" />
        </div>
        <span class="square-card-title">${escapeHtml(pl.name)}</span>
        <span class="square-card-sub">${pl.tracks.length} song${pl.tracks.length === 1 ? '' : 's'}</span>
      </button>
    `).join('');

    row.innerHTML = likedCard + userCards;
    row.onclick = (e) => {
      const card = e.target.closest('.square-card');
      if (!card) return;
      if (card.dataset.kind === 'liked') {
        switchTab('library');
        return;
      }
      const pl = app.saved.playlists.find((p) => p.id === card.dataset.plId);
      if (pl && pl.tracks.length) {
        app.queue = [...pl.tracks];
        app.queueIndex = 0;
        playTrack(pl.tracks[0], { fromQueueIndex: 0 });
        showToast(`Playing "${pl.name}"`);
      } else {
        switchTab('library');
      }
    };
  }

  function renderRecent() {
    const sec = $('recentSection');
    const grid = $('recentGrid');
    if (!app.saved.recent.length) { sec.hidden = true; return; }
    sec.hidden = false;
    grid.innerHTML = app.saved.recent.slice(0, 10).map((t) => `
      <button type="button" class="artist-card" data-id="${escapeHtml(t.id)}">
        <img src="${escapeHtml(thumbFor(t))}" alt="" loading="lazy" />
        <span class="artist-card-name">${escapeHtml(t.title)}</span>
        <span class="artist-card-sub">${escapeHtml(t.artist)}</span>
      </button>
    `).join('');
    grid.onclick = (e) => {
      const card = e.target.closest('.artist-card');
      if (!card) return;
      const track = app.saved.recent.find((t) => t.id === card.dataset.id);
      if (track) playTrack(track);
    };
  }

  function renderRecommendations() {
    const el = $('recsList');
    if (!app.recommendations.length) {
      el.innerHTML = '<p class="section-hint">Tap Refresh or import a Spotify playlist to personalize picks.</p>';
      return;
    }
    el.innerHTML = app.recommendations.map((t) => chartRowHtml(t)).join('');
    bindChartList(el, app.recommendations);
  }

  function renderTopCharts() {
    const pageSize = 5;
    const totalPages = Math.ceil(TOP_CHARTS.length / pageSize);
    app.chartPage = Math.max(0, Math.min(totalPages - 1, app.chartPage));
    const start = app.chartPage * pageSize;
    const slice = TOP_CHARTS.slice(start, start + pageSize);
    const el = $('topChartsList');
    el.innerHTML = slice.map((t, i) => chartRowHtml(t, { rank: start + i + 1 })).join('');
    bindChartList(el, TOP_CHARTS);
    $('chartPageLabel').textContent = `${app.chartPage + 1} of ${totalPages}`;

    const ar = $('trendingArtistsRow');
    ar.innerHTML = TRENDING_ARTISTS.map((a) => `
      <button type="button" class="artist-card" data-query="${escapeHtml(a.query)}">
        <img src="${escapeHtml(a.img)}" alt="" loading="lazy" />
        <span class="artist-card-name">${escapeHtml(a.name)}</span>
        <span class="artist-card-sub">${escapeHtml(a.sub)}</span>
      </button>
    `).join('');
    ar.onclick = (e) => {
      const card = e.target.closest('.artist-card');
      if (!card) return;
      $('searchInput').value = card.dataset.query;
      $('clearSearchBtn').hidden = false;
      performSearch(card.dataset.query);
    };
  }

  function renderSearchResults() {
    const el = $('searchResults');
    el.hidden = !app.lastSearchResults.length;
    el.innerHTML = app.lastSearchResults.map((t) => chartRowHtml(t)).join('');
    bindChartList(el, app.lastSearchResults);
  }

  function renderLibrary() {
    $('likedCount').textContent = String(app.saved.liked.length);
    const pg = $('playlistsGrid');
    if (!app.saved.playlists.length) {
      pg.innerHTML = '<p class="section-hint">No playlists yet. Tap <b>+</b> or import from Spotify.</p>';
    } else {
      pg.innerHTML = app.saved.playlists.map((pl) => `
        <button type="button" class="square-card" data-pl-id="${escapeHtml(pl.id)}">
          <div class="square-card-art">
            <img src="${escapeHtml(pl.tracks[0] ? thumbFor(pl.tracks[0]) : 'icons/icon-192.png')}" alt="" loading="lazy" />
          </div>
          <span class="square-card-title">${escapeHtml(pl.name)}</span>
          <span class="square-card-sub">${pl.tracks.length} song${pl.tracks.length === 1 ? '' : 's'}${pl.source === 'spotify' ? ' · Spotify' : ''}</span>
        </button>
      `).join('');
      pg.onclick = (e) => {
        const card = e.target.closest('[data-pl-id]');
        if (!card) return;
        const pl = app.saved.playlists.find((p) => p.id === card.dataset.plId);
        if (pl && pl.tracks.length) {
          app.queue = [...pl.tracks];
          app.queueIndex = 0;
          playTrack(pl.tracks[0], { fromQueueIndex: 0 });
          showToast(`Playing "${pl.name}"`);
        } else if (pl) {
          showToast(`"${pl.name}" is empty`);
        }
      };
    }

    const likedEl = $('likedList');
    if (!app.saved.liked.length) {
      likedEl.innerHTML = '<p class="section-hint">Tap ♡ on any song to save it here.</p>';
    } else {
      likedEl.innerHTML = app.saved.liked.map((t) => chartRowHtml(t)).join('');
      bindChartList(likedEl, app.saved.liked);
    }
  }

  function renderQueue() {
    const el = $('queueList');
    if (!app.queue.length) { el.innerHTML = '<p class="lyrics-empty">Queue is empty.</p>'; return; }
    el.innerHTML = app.queue.map((t, idx) => chartRowHtml(t, { removeFromQueue: true, idx })).join('');
    bindChartList(el, app.queue, true);
  }

  function renderAllLists() {
    renderQuickPicks();
    renderHomePlaylists();
    renderRecent();
    renderRecommendations();
    renderTopCharts();
    renderSearchResults();
    renderLibrary();
    renderQueue();
    updatePlayerUI();
  }

  function toggleLike(track) {
    if (!track) return;
    const idx = app.saved.liked.findIndex((t) => t.id === track.id);
    if (idx >= 0) { app.saved.liked.splice(idx, 1); showToast('Removed from Liked'); }
    else { app.saved.liked.unshift({ ...track }); showToast('Added to Liked'); }
    saveState();
    updatePlayerUI();
  }

  function pushRecent(track) {
    app.saved.recent = [track, ...app.saved.recent.filter((t) => t.id !== track.id)].slice(0, 20);
    saveState();
    renderRecent();
  }

  // ---------- Audio Engines (HTML5 <audio> Primary + YouTube Fallback) ----------
  function setupBgAudio() {
    const audio = $('bgAudio');
    app.bgAudio = audio;
    audio.addEventListener('play', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = true;
      updatePlayerUI();
      if (app.room.connected && app.currentTrack) sendWs('buffer_ready', { track_id: app.currentTrack.ytId || app.currentTrack.id });
    });
    audio.addEventListener('pause', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = false;
      updatePlayerUI();
    });
    audio.addEventListener('ended', () => {
      if (app.playbackMode !== 'audio') return;
      app.isPlaying = false;
      if (app.repeat && app.currentTrack) { audio.currentTime = 0; audio.play().catch(() => {}); }
      else playNext(false);
    });
    audio.addEventListener('loadedmetadata', () => updateMediaPositionState());
    audio.addEventListener('error', () => {
      if (app.playbackMode === 'audio' && app.currentTrack && isRealYouTubeId(app.currentTrack.ytId || app.currentTrack.id)) {
        startYouTubeFallback(app.currentTrack.ytId || app.currentTrack.id, Number(audio.currentTime || 0));
      }
    });
  }

  window.onYouTubeIframeAPIReady = () => {
    app.ytPlayer = new YT.Player('ytPlayer', {
      height: '2', width: '2',
      playerVars: { autoplay: 1, controls: 0, playsinline: 1, rel: 0, modestbranding: 1 },
      events: {
        onReady: () => {
          app.ytReady = true;
          if (app.pendingTrack) {
            const vid = app.pendingTrack;
            const seek = app.pendingSeek || 0;
            app.pendingTrack = null; app.pendingSeek = null;
            app.ytPlayer.loadVideoById({ videoId: vid, startSeconds: seek });
          }
        },
        onStateChange: (ev) => {
          if (app.playbackMode !== 'youtube') return;
          if (ev.data === YT.PlayerState.PLAYING) {
            app.isPlaying = true; updatePlayerUI();
            if (app.room.connected && app.currentTrack) sendWs('buffer_ready', { track_id: app.currentTrack.ytId || app.currentTrack.id });
          } else if (ev.data === YT.PlayerState.PAUSED) {
            app.isPlaying = false; updatePlayerUI();
          } else if (ev.data === YT.PlayerState.ENDED) {
            app.isPlaying = false;
            if (app.repeat && app.currentTrack) { app.ytPlayer.seekTo(0, true); app.ytPlayer.playVideo(); }
            else playNext(false);
          }
        },
        onError: () => showToast('Track unavailable in browser — try another result.'),
      },
    });
  };

  function startYouTubeFallback(videoId, startSeconds = 0) {
    app.playbackMode = 'youtube';
    if (app.bgAudio) { app.bgAudio.pause(); app.bgAudio.removeAttribute('src'); app.bgAudio.load(); }
    if (app.ytReady && app.ytPlayer?.loadVideoById) app.ytPlayer.loadVideoById({ videoId, startSeconds });
    else { app.pendingTrack = videoId; app.pendingSeek = startSeconds; }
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
        $('miniRingFill').style.strokeDashoffset = String(RING_CIRCUMFERENCE * (1 - pct / 100));
        const sb = $('seekBar');
        if (document.activeElement !== sb) sb.value = String(pct);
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
      try { navigator.mediaSession.setPositionState({ duration: dur, playbackRate: 1, position: pos }); } catch {}
    }
  }

  const PLAY_SVG = '<path d="M8 5v14l11-7z"/>';
  const PAUSE_SVG = '<path d="M6 5h4v14H6zm8 0h4v14h-4z"/>';

  function updatePlayerUI() {
    const t = app.currentTrack;
    const mini = $('miniPlayer');
    if (!t) { mini.hidden = true; return; }
    mini.hidden = false;
    const art = thumbFor(t);
    $('miniArt').src = art;
    $('npArt').src = art;
    $('npBgBlur').style.backgroundImage = `url("${art}")`;
    $('miniTitle').textContent = t.title;
    $('miniArtist').textContent = t.artist;
    $('npTitle').textContent = t.title;
    $('npArtist').textContent = t.artist;
    $('miniPlayIcon').innerHTML = app.isPlaying ? PAUSE_SVG : PLAY_SVG;
    $('npPlayIcon').innerHTML = app.isPlaying ? PAUSE_SVG : PLAY_SVG;
    const liked = isLiked(t.id);
    $('npLikeBtn').textContent = liked ? '♥' : '♡';
    $('npLikeBtn').classList.toggle('liked', liked);

    const badge = $('npAudioBadge');
    if (app.room.connected) {
      badge.textContent = app.room.code;
      badge.classList.remove('fallback');
    } else if (app.playbackMode === 'audio') {
      badge.textContent = 'BG';
      badge.classList.remove('fallback');
    } else {
      badge.textContent = 'YT';
      badge.classList.add('fallback');
    }

    if ('mediaSession' in navigator) {
      navigator.mediaSession.metadata = new MediaMetadata({
        title: t.title, artist: t.artist,
        artwork: [{ src: art, sizes: '480x360', type: 'image/jpeg' }],
      });
      navigator.mediaSession.playbackState = app.isPlaying ? 'playing' : 'paused';
      navigator.mediaSession.setActionHandler('play', () => togglePlayPause());
      navigator.mediaSession.setActionHandler('pause', () => togglePlayPause());
      navigator.mediaSession.setActionHandler('previoustrack', () => playPrev());
      navigator.mediaSession.setActionHandler('nexttrack', () => playNext(true));
      navigator.mediaSession.setActionHandler('seekto', (d) => {
        if (typeof d.seekTime === 'number') {
          seekToSeconds(d.seekTime);
          if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', t.ytId || t.id, Math.floor(d.seekTime * 1000));
        }
      });
      updateMediaPositionState();
    }
  }

  async function playTrack(track, { fromQueueIndex = null, startSeconds = 0, fromRemote = false } = {}) {
    if (!track) return;
    const token = ++app.playRequestToken;
    app.currentTrack = track;
    if (fromQueueIndex !== null && fromQueueIndex >= 0) app.queueIndex = fromQueueIndex;
    else if (!app.queue.some((t) => t.id === track.id)) { app.queue.unshift(track); app.queueIndex = 0; }

    pushRecent(track);
    updatePlayerUI();
    renderQueue();
    fetchLyrics(track);

    let videoId = isRealYouTubeId(track.id) ? track.id : (isRealYouTubeId(track.ytId) ? track.ytId : null);
    if (!videoId) {
      showToast(`Finding "${track.title}"…`, 1800);
      videoId = await resolveYouTubeMatch(track);
      if (token !== app.playRequestToken) return;
      if (!videoId) { showToast('Could not find a playable stream.'); return; }
      saveState();
    }

    if (app.ytReady && app.ytPlayer?.pauseVideo) { try { app.ytPlayer.pauseVideo(); } catch {} }
    if (!fromRemote && app.room.connected && canControlRoom()) {
      sendRoomPlayback('change_track', videoId, Math.floor(startSeconds * 1000), { ...track, id: videoId });
    }

    const streamUrl = await resolveAudioStreamUrl(videoId);
    if (token !== app.playRequestToken) return;
    if (streamUrl && app.bgAudio) {
      app.playbackMode = 'audio';
      app.bgAudio.src = streamUrl;
      app.bgAudio.currentTime = startSeconds || 0;
      try { await app.bgAudio.play(); updatePlayerUI(); return; } catch {}
    }
    startYouTubeFallback(videoId, startSeconds);
  }

  function togglePlayPause(fromRemote = false) {
    if (!app.currentTrack) return;
    const curMs = Math.floor(getCurrentPosition() * 1000);
    const trackId = app.currentTrack.ytId || app.currentTrack.id;
    if (app.isPlaying) {
      if (app.playbackMode === 'audio') app.bgAudio?.pause();
      else if (app.playbackMode === 'youtube' && app.ytReady) app.ytPlayer.pauseVideo();
      app.isPlaying = false; updatePlayerUI();
      if (!fromRemote && app.room.connected && canControlRoom()) sendRoomPlayback('pause', trackId, curMs);
    } else {
      if (app.playbackMode === 'audio') app.bgAudio?.play().catch(() => {});
      else if (app.playbackMode === 'youtube' && app.ytReady) app.ytPlayer.playVideo();
      app.isPlaying = true; updatePlayerUI();
      if (!fromRemote && app.room.connected && canControlRoom()) sendRoomPlayback('play', trackId, curMs);
    }
  }

  function playNext(userInitiated = true) {
    if (!app.queue.length) return;
    let nextIdx;
    if (app.shuffle && app.queue.length > 1) {
      do { nextIdx = Math.floor(Math.random() * app.queue.length); } while (nextIdx === app.queueIndex);
    } else nextIdx = (app.queueIndex + 1) % app.queue.length;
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

  // ---------- Lyrics (LRCLIB) ----------
  async function fetchLyrics(track) {
    const container = $('lyricsContainer');
    app.lyrics = [];
    container.innerHTML = '<p class="lyrics-empty">Loading synced lyrics…</p>';
    const cleanTitle = track.title.replace(/\(.*?\)|\[.*?\]|official\s*(music\s*)?video|lyrics?/gi, '').trim();
    const cleanArtist = track.artist.replace(/\s*[·\-–].*$/, '').trim();
    const params = new URLSearchParams({ track_name: cleanTitle, artist_name: cleanArtist });
    try {
      let resp = await fetchWithTimeout(`https://lrclib.net/api/get?${params}`, 6000);
      let data = resp.ok ? await resp.json() : null;
      if (!data || (!data.syncedLyrics && !data.plainLyrics)) {
        resp = await fetchWithTimeout(`https://lrclib.net/api/search?q=${encodeURIComponent(`${cleanTitle} ${cleanArtist}`)}`, 6000);
        const arr = resp.ok ? await resp.json() : [];
        data = Array.isArray(arr) ? arr.find((x) => x.syncedLyrics || x.plainLyrics) : null;
      }
      if (!data) { container.innerHTML = '<p class="lyrics-empty">No lyrics found for this song.</p>'; return; }
      if (data.syncedLyrics) {
        app.lyrics = data.syncedLyrics.split('\n').map((raw) => {
          const m = raw.match(/\[(\d+):(\d+(?:\.\d+)?)\](.*)/);
          return m ? { time: Number(m[1]) * 60 + Number(m[2]), text: m[3].trim() } : null;
        }).filter(Boolean);
        container.innerHTML = app.lyrics.map((l, i) => `<div class="lyric-line" data-idx="${i}" data-time="${l.time}">${escapeHtml(l.text || '♪')}</div>`).join('');
        container.onclick = (e) => {
          const line = e.target.closest('.lyric-line');
          if (!line) return;
          const t = Number(line.dataset.time);
          seekToSeconds(t);
          if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', app.currentTrack?.ytId || app.currentTrack?.id, Math.floor(t * 1000));
        };
      } else {
        container.innerHTML = data.plainLyrics.split('\n').map((l) => `<div class="lyric-line active">${escapeHtml(l || ' ')}</div>`).join('');
      }
    } catch { container.innerHTML = '<p class="lyrics-empty">Could not load lyrics right now.</p>'; }
  }

  function updateActiveLyric(curSec) {
    if (!app.lyrics.length) return;
    let activeIdx = -1;
    for (let i = 0; i < app.lyrics.length; i++) {
      if (curSec >= app.lyrics[i].time) activeIdx = i; else break;
    }
    $('lyricsContainer').querySelectorAll('.lyric-line').forEach((el, idx) => {
      const isAct = idx === activeIdx;
      if (el.classList.contains('active') !== isAct) {
        el.classList.toggle('active', isAct);
        if (isAct && app.activeNpPane === 'lyrics') el.scrollIntoView({ behavior: 'smooth', block: 'center' });
      }
    });
  }

  // ---------- Search ----------
  async function performSearch(query) {
    const q = (query || '').trim();
    if (!q) {
      app.lastSearchResults = [];
      renderSearchResults();
      $('searchChartPane').hidden = false;
      $('searchStatus').textContent = '';
      return;
    }
    if (/open\.spotify\.com\/(playlist|album|track)\//i.test(q)) {
      switchTab('library');
      $('spotifyUrlInput').value = q;
      importSpotifyUrl(q);
      return;
    }
    const ytId = extractYouTubeId(q);
    if (ytId) {
      const track = { id: ytId, title: `YouTube Track (${ytId})`, artist: 'Direct Link', duration: 0, thumbnail: `https://i.ytimg.com/vi/${ytId}/hqdefault.jpg` };
      app.lastSearchResults = [track];
      $('searchChartPane').hidden = true;
      renderSearchResults();
      playTrack(track);
      $('searchStatus').textContent = 'Playing direct YouTube link.';
      return;
    }

    $('searchStatus').textContent = `Searching "${q}"…`;
    $('searchChartPane').hidden = true;
    for (const base of PIPED_INSTANCES) {
      try {
        const resp = await fetchWithTimeout(`${base}/search?q=${encodeURIComponent(q)}&filter=music_songs`, 6500);
        if (!resp.ok) continue;
        const data = await resp.json();
        const tracks = (data.items || []).map((item) => {
          const id = extractYouTubeId(item.url || '');
          if (!id) return null;
          return { id, title: item.title || 'Unknown Title', artist: item.uploaderName || item.uploader || 'Unknown Artist', duration: Number(item.duration || 0), thumbnail: item.thumbnail || `https://i.ytimg.com/vi/${id}/hqdefault.jpg` };
        }).filter(Boolean).slice(0, 20);
        if (tracks.length) {
          app.lastSearchResults = tracks;
          renderSearchResults();
          $('searchStatus').textContent = `${tracks.length} results for "${q}"`;
          return;
        }
      } catch {}
    }
    try {
      const resp = await fetchWithTimeout(`https://itunes.apple.com/search?media=music&entity=song&limit=18&term=${encodeURIComponent(q)}`, 6000);
      if (resp.ok) {
        const data = await resp.json();
        const tracks = (data.results || []).map((r) => ({
          id: `it_${r.trackId}`, title: r.trackName, artist: r.artistName,
          duration: Math.round((r.trackTimeMillis || 0) / 1000),
          thumbnail: (r.artworkUrl100 || '').replace('100x100', '300x300'),
        }));
        if (tracks.length) {
          app.lastSearchResults = tracks;
          renderSearchResults();
          $('searchStatus').textContent = `${tracks.length} results for "${q}"`;
          return;
        }
      }
    } catch {}
    $('searchStatus').textContent = 'No results right now. Paste any YouTube or Spotify URL above.';
  }

  // ---------- Spotify Import & Recommendations ----------
  function parseSpotifyUrl(url) {
    const m = String(url || '').match(/open\.spotify\.com\/(?:intl-[a-z-]+\/)?(playlist|album|track)\/([a-zA-Z0-9]+)/i);
    return m ? { type: m[1].toLowerCase(), id: m[2] } : null;
  }

  function recordSpotifySeeds(tracks) {
    const artists = tracks.map((t) => (t.artist || '').split(',')[0].trim()).filter(Boolean);
    app.saved.spotifySeeds = [...new Set([...artists, ...(app.saved.spotifySeeds || [])])].slice(0, 20);
  }

  async function importSpotifyUrl(rawUrl) {
    const status = $('spotifyImportStatus');
    const parsed = parseSpotifyUrl(rawUrl);
    if (!parsed) { status.textContent = 'Paste a valid Spotify URL.'; return; }
    status.textContent = 'Importing from Spotify…';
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
        const rawTracks = parsed.type === 'track'
          ? [{ id: `sp_${entity.id || parsed.id}`, title: entity.name || entity.title || 'Spotify Track', artist: (entity.artists || []).map((a) => a.name).join(', ') || 'Unknown Artist', duration: Math.round(Number(entity.duration || 0) / 1000), thumbnail: cover }]
          : (entity.trackList || []).map((tr, i) => ({ id: `sp_${parsed.id}_${i}`, title: tr.title || 'Unknown Title', artist: tr.subtitle || 'Unknown Artist', duration: Math.round(Number(tr.duration || 0) / 1000), thumbnail: cover }));
        if (rawTracks.length) {
          app.saved.playlists.unshift({ id: `sp_pl_${Date.now()}`, name, source: 'spotify', tracks: rawTracks });
          recordSpotifySeeds(rawTracks);
          saveState(); renderLibrary(); renderHomePlaylists(); refreshRecommendations();
          status.textContent = `Imported "${name}" (${rawTracks.length} songs)!`;
          showToast(`Imported ${rawTracks.length} songs`);
          $('spotifyUrlInput').value = '';
          return;
        }
      } catch {}
    }
    status.textContent = 'Could not fetch playlist. Ensure it is Public or use CSV/TXT import.';
  }

  function importSpotifyCsvText(name, text) {
    const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
    if (!lines.length) return;
    const tracks = [];
    const header = lines[0].toLowerCase();
    if (header.includes('track name') && header.includes('artist')) {
      const cols = lines[0].split(',').map((c) => c.replace(/^"|"$/g, '').trim().toLowerCase());
      const tIdx = cols.findIndex((c) => c.includes('track name'));
      const aIdx = cols.findIndex((c) => c.includes('artist name'));
      for (let i = 1; i < lines.length; i++) {
        const parts = lines[i].match(/(".*?"|[^",\s]+)(?=\s*,|\s*$)/g) || lines[i].split(',');
        const title = (parts[tIdx] || '').replace(/^"|"$/g, '').trim();
        const artist = (parts[aIdx] || '').replace(/^"|"$/g, '').trim();
        if (title) tracks.push({ id: `csv_${Date.now()}_${i}`, title, artist: artist || 'Unknown Artist', duration: 0, thumbnail: '' });
      }
    } else {
      lines.forEach((line, i) => {
        const [title, artist] = line.split(/\s+[-–—]\s+/);
        if (title?.trim()) tracks.push({ id: `txt_${Date.now()}_${i}`, title: title.trim(), artist: (artist || 'Unknown Artist').trim(), duration: 0, thumbnail: '' });
      });
    }
    if (!tracks.length) { showToast('No songs found in file.'); return; }
    const plName = name.replace(/\.(csv|txt)$/i, '') || 'Spotify Playlist';
    app.saved.playlists.unshift({ id: `sp_csv_${Date.now()}`, name: plName, source: 'spotify', tracks });
    recordSpotifySeeds(tracks);
    saveState(); renderLibrary(); renderHomePlaylists(); refreshRecommendations();
    $('spotifyImportStatus').textContent = `Imported "${plName}" (${tracks.length} songs)!`;
    showToast(`Imported ${tracks.length} songs`);
  }

  async function refreshRecommendations() {
    const seeds = [...(app.saved.spotifySeeds || []), ...app.saved.liked.slice(0, 5).map((t) => (t.artist || '').split(',')[0].trim()).filter(Boolean)];
    const unique = [...new Set(seeds.filter(Boolean))];
    const chosen = unique.length ? unique.sort(() => Math.random() - 0.5).slice(0, 3) : ['The Weeknd', 'Arijit Singh', 'Dua Lipa'];
    $('recsSubtitle').textContent = unique.length
      ? `Based on ${chosen.join(', ')}`
      : 'Import a Spotify playlist or like songs to personalize.';
    const seen = new Set([...app.saved.liked.map((t) => t.title.toLowerCase()), ...app.saved.recent.map((t) => t.title.toLowerCase())]);
    const results = [];
    await Promise.all(chosen.map(async (artist) => {
      try {
        const resp = await fetchWithTimeout(`https://itunes.apple.com/search?media=music&entity=song&limit=5&term=${encodeURIComponent(artist)}`, 6000);
        if (!resp.ok) return;
        const data = await resp.json();
        for (const r of data.results || []) {
          if (!r.trackName || seen.has(r.trackName.toLowerCase())) continue;
          seen.add(r.trackName.toLowerCase());
          results.push({ id: `it_${r.trackId}`, title: r.trackName, artist: r.artistName, duration: Math.round((r.trackTimeMillis || 0) / 1000), thumbnail: (r.artworkUrl100 || '').replace('100x100', '300x300') });
        }
      } catch {}
    }));
    app.recommendations = results.sort(() => Math.random() - 0.5).slice(0, 6);
    renderRecommendations();
  }

  // ---------- Listen Together (Android Protocol.kt Compatible!) ----------
  function getSelectedServerUrl() {
    const sel = $('roomServerSelect').value;
    return sel === 'custom' ? ($('customServerInput').value.trim() || DEFAULT_SERVER) : sel;
  }

  function showLobbyStatus(msg) {
    const el = $('roomLobbyStatus');
    el.hidden = !msg;
    el.textContent = msg || '';
  }

  function updateRoomUI() {
    const r = app.room;
    $('roomLobby').hidden = r.connected;
    $('roomActive').hidden = !r.connected;
    $('topRoomDot').hidden = !r.connected;
    $('bnavRoomDot').hidden = !r.connected;
    const badge = $('roomsStatusBadge');
    badge.textContent = r.connected ? `Live · ${r.code}` : 'Offline';
    badge.classList.toggle('live', r.connected);
    if (!r.connected) { updatePlayerUI(); return; }

    $('activeRoomCode').textContent = r.code;
    $('roomRoleBadge').textContent = r.isHost ? 'Host' : 'Guest';
    $('participantControlWrap').hidden = !r.isHost;
    $('participantControlToggle').checked = !!r.allowParticipantControl;
    $('roomMemberCount').textContent = String(r.users.length);
    $('roomMemberList').innerHTML = r.users.map((u) => `
      <li class="member-item">
        <span class="member-name">${escapeHtml(u.username)}${u.user_id === r.userId ? ' (you)' : ''}</span>
        <span class="member-badge">${u.is_host ? 'Host' : 'Synced'}</span>
      </li>
    `).join('');

    const jr = $('joinRequestsPanel');
    jr.hidden = !(r.isHost && r.pendingJoins.length);
    $('joinRequestsList').innerHTML = r.pendingJoins.map((req) => `
      <div class="request-row">
        <span><b>${escapeHtml(req.username)}</b> wants to join</span>
        <div class="request-actions">
          <button type="button" class="m3-btn m3-btn-primary" data-approve-join="${escapeHtml(req.user_id)}">Approve</button>
          <button type="button" class="m3-btn m3-btn-danger" data-reject-join="${escapeHtml(req.user_id)}">No</button>
        </div>
      </div>
    `).join('');

    const sp = $('suggestionsPanel');
    sp.hidden = !(r.isHost && r.pendingSuggestions.length);
    $('suggestionsList').innerHTML = r.pendingSuggestions.map((s) => `
      <div class="request-row">
        <span><b>${escapeHtml(s.track_info?.title || 'Song')}</b> · ${escapeHtml(s.from_username || 'Guest')}</span>
        <div class="request-actions">
          <button type="button" class="m3-btn m3-btn-primary" data-approve-sug="${escapeHtml(s.suggestion_id)}">Play</button>
          <button type="button" class="m3-btn m3-btn-danger" data-reject-sug="${escapeHtml(s.suggestion_id)}">Skip</button>
        </div>
      </div>
    `).join('');

    const chatEl = $('chatMessages');
    chatEl.innerHTML = r.messages.length
      ? r.messages.map((m) => m.system ? `<div class="chat-msg system">${escapeHtml(m.text)}</div>` : `<div class="chat-msg"><div class="chat-msg-author">${escapeHtml(m.username)}</div><div>${escapeHtml(m.text)}</div></div>`).join('')
      : '<div class="chat-empty">Say hi to everyone in the room!</div>';
    chatEl.scrollTop = chatEl.scrollHeight;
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
    if (trackInfo) payload.track_info = { id: trackInfo.ytId || trackInfo.id, title: trackInfo.title, artist: trackInfo.artist, duration: Math.floor((trackInfo.duration || 0) * 1000), thumbnail: thumbFor(trackInfo) };
    if (queue) payload.queue = queue.map((t) => ({ id: t.ytId || t.id, title: t.title, artist: t.artist, duration: Math.floor((t.duration || 0) * 1000), thumbnail: thumbFor(t) }));
    sendWs('playback_action', payload);
  }

  function suggestTrackToRoom(track) {
    sendWs('suggest_track', { track_info: { id: track.ytId || track.id, title: track.title, artist: track.artist, duration: Math.floor((track.duration || 0) * 1000), thumbnail: thumbFor(track) } });
    showToast(`Suggested "${track.title}"`);
  }

  function normalizeTrack(info) {
    if (!info || !info.id) return null;
    const rawDur = Number(info.duration || 0);
    return { id: info.id, title: info.title || 'Unknown Title', artist: info.artist || 'Unknown Artist', duration: rawDur > 10000 ? Math.round(rawDur / 1000) : rawDur, thumbnail: info.thumbnail || (isRealYouTubeId(info.id) ? `https://i.ytimg.com/vi/${info.id}/hqdefault.jpg` : '') };
  }

  function applyRoomState(state) {
    if (!state) return;
    app.room.code = state.room_code || app.room.code;
    app.room.hostId = state.host_id || app.room.hostId;
    app.room.isHost = app.room.hostId === app.room.userId;
    app.room.allowParticipantControl = Boolean(state.allow_participant_control);
    app.room.users = Array.isArray(state.users) ? state.users : [];
    if (Array.isArray(state.queue) && state.queue.length) { app.queue = state.queue.map(normalizeTrack).filter(Boolean); renderQueue(); }
    if (state.current_track) {
      const t = normalizeTrack(state.current_track);
      const posSec = Number(state.position || 0) / 1000;
      if (t) {
        if (!app.currentTrack || (app.currentTrack.ytId || app.currentTrack.id) !== t.id) playTrack(t, { startSeconds: posSec, fromRemote: true });
        else if (Math.abs(getCurrentPosition() - posSec) > 2.5) seekToSeconds(posSec);
        if (state.is_playing && !app.isPlaying) togglePlayPause(true);
        else if (!state.is_playing && app.isPlaying) togglePlayPause(true);
      }
    }
    updateRoomUI();
  }

  function connectAndSend(onOpenMessage) {
    const username = $('roomUsername').value.trim();
    if (!username) { showLobbyStatus('Enter your display name first.'); $('roomUsername').focus(); return; }
    app.saved.username = username;
    app.saved.serverUrl = getSelectedServerUrl();
    saveState();
    disconnectRoom(false);
    showLobbyStatus('Connecting to Listen Together server…');
    let ws;
    try { ws = new WebSocket(app.saved.serverUrl); } catch { showLobbyStatus('Invalid server URL.'); return; }
    app.ws = ws;
    ws.onopen = () => {
      sendWs(onOpenMessage.type, onOpenMessage.payload);
      clearInterval(app.wsPingTimer);
      app.wsPingTimer = setInterval(() => sendWs('ping'), 25000);
    };
    ws.onmessage = (ev) => {
      let msg; try { msg = JSON.parse(ev.data); } catch { return; }
      const { type, payload = {} } = msg;
      switch (type) {
        case 'room_created':
          app.room.connected = true; app.room.code = payload.room_code; app.room.userId = payload.user_id;
          app.room.sessionToken = payload.session_token || ''; app.room.isHost = true; app.room.hostId = payload.user_id;
          app.room.users = [{ user_id: payload.user_id, username, is_host: true, is_connected: true }];
          app.room.messages = []; showLobbyStatus('');
          addChatMessage('', `Room ${payload.room_code} created! Share with Android or iPhone friends.`, true);
          updateRoomUI(); showToast(`Room ${payload.room_code} ready`); break;
        case 'join_request':
          app.room.pendingJoins = [...app.room.pendingJoins.filter((x) => x.user_id !== payload.user_id), payload];
          updateRoomUI(); showToast(`${payload.username} wants to join`); break;
        case 'join_approved':
          app.room.connected = true; app.room.code = payload.room_code; app.room.userId = payload.user_id;
          app.room.sessionToken = payload.session_token || ''; app.room.messages = []; showLobbyStatus('');
          addChatMessage('', `Joined room ${payload.room_code}!`, true); applyRoomState(payload.state); break;
        case 'join_rejected':
          showLobbyStatus(`Declined: ${payload.reason || 'Host rejected request.'}`); disconnectRoom(false); break;
        case 'user_joined':
          if (!app.room.users.some((u) => u.user_id === payload.user_id)) app.room.users.push({ user_id: payload.user_id, username: payload.username, is_host: false });
          addChatMessage('', `${payload.username} joined`, true); break;
        case 'user_left':
          app.room.users = app.room.users.filter((u) => u.user_id !== payload.user_id);
          addChatMessage('', `${payload.username || 'Listener'} left`, true); break;
        case 'host_changed':
          app.room.hostId = payload.new_host_id || payload.host_id; app.room.isHost = app.room.hostId === app.room.userId;
          app.room.users = app.room.users.map((u) => ({ ...u, is_host: u.user_id === app.room.hostId }));
          addChatMessage('', 'Host changed', true); break;
        case 'kicked': showToast('Removed from room'); disconnectRoom(false); break;
        case 'room_settings_changed': app.room.allowParticipantControl = Boolean(payload.allow_participant_control); updateRoomUI(); break;
        case 'sync_state': applyRoomState(payload); break;
        case 'sync_playback': {
          const posSec = Number(payload.position || 0) / 1000;
          if (payload.action === 'change_track' && payload.track_info) { const t = normalizeTrack(payload.track_info); if (t) playTrack(t, { startSeconds: posSec, fromRemote: true }); }
          else if (payload.action === 'play') { if (Math.abs(getCurrentPosition() - posSec) > 2) seekToSeconds(posSec); if (!app.isPlaying) togglePlayPause(true); }
          else if (payload.action === 'pause') { if (app.isPlaying) togglePlayPause(true); seekToSeconds(posSec); }
          else if (payload.action === 'seek') seekToSeconds(posSec);
          else if (payload.action === 'queue_add' && payload.track_info) { const t = normalizeTrack(payload.track_info); if (t) { app.queue.push(t); renderQueue(); } }
          else if (payload.action === 'queue_clear') { app.queue = []; renderQueue(); }
          else if (payload.action === 'sync_queue' && Array.isArray(payload.queue)) { app.queue = payload.queue.map(normalizeTrack).filter(Boolean); renderQueue(); }
          break;
        }
        case 'suggestion_received': app.room.pendingSuggestions.push(payload); updateRoomUI(); break;
        case 'chat': addChatMessage(payload.username || 'Listener', payload.message || '', false); break;
        case 'error': showLobbyStatus(payload.message || 'Room error.'); break;
      }
    };
    ws.onerror = () => showLobbyStatus('Could not reach sync server. Try switching server.');
    ws.onclose = () => {
      clearInterval(app.wsPingTimer);
      if (app.room.connected) { app.room.connected = false; updateRoomUI(); showLobbyStatus('Disconnected from room.'); }
    };
  }

  function disconnectRoom(notify = true) {
    if (notify && app.ws?.readyState === WebSocket.OPEN) sendWs('leave_room');
    clearInterval(app.wsPingTimer);
    if (app.ws) { try { app.ws.close(); } catch {} app.ws = null; }
    app.room.connected = false; app.room.code = ''; app.room.isHost = false; app.room.users = [];
    app.room.pendingJoins = []; app.room.pendingSuggestions = [];
    updateRoomUI();
  }

  // ---------- Init ----------
  function init() {
    applyTheme(app.saved.theme || 'light');
    setupIosBanner();
    setupBgAudio();
    startProgressLoop();

    $('roomUsername').value = app.saved.username || '';
    if (app.saved.serverUrl && app.saved.serverUrl !== DEFAULT_SERVER && app.saved.serverUrl !== 'wss://devilmi-vivi-music-listen-together.hf.space') {
      $('roomServerSelect').value = 'custom'; $('customServerInput').value = app.saved.serverUrl; $('customServerInput').hidden = false;
    } else if (app.saved.serverUrl) $('roomServerSelect').value = app.saved.serverUrl;

    document.querySelectorAll('.fnav-btn').forEach((btn) => btn.addEventListener('click', () => switchTab(btn.dataset.tab)));
    $('topRoomsBtn').addEventListener('click', () => switchTab('rooms'));
    $('libRoomsBtn').addEventListener('click', () => switchTab('rooms'));
    $('moreOpenRoomsBtn').addEventListener('click', () => switchTab('rooms'));
    $('topChartsBtn').addEventListener('click', () => switchTab('search'));
    $('topHistoryBtn').addEventListener('click', () => { $('recentSection').scrollIntoView({ behavior: 'smooth' }); });
    $('libHistoryBtn').addEventListener('click', () => switchTab('home'));
    $('homePlaylistsHeader').addEventListener('click', () => switchTab('library'));
    $('topProfileBtn').addEventListener('click', () => applyTheme(app.saved.theme === 'dark' ? 'light' : 'dark'));
    $('libThemeBtn').addEventListener('click', () => applyTheme(app.saved.theme === 'dark' ? 'light' : 'dark'));
    $('themeToggleBtn').addEventListener('click', () => applyTheme(app.saved.theme === 'dark' ? 'light' : 'dark'));

    $('moodChipsHome').addEventListener('click', (e) => {
      const chip = e.target.closest('.pill-chip');
      if (!chip) return;
      switchTab('search');
      $('searchInput').value = chip.dataset.query;
      $('clearSearchBtn').hidden = false;
      performSearch(chip.dataset.query);
    });
    $('shufflePicksBtn').addEventListener('click', () => {
      app.queue = [...QUICK_PICKS].sort(() => Math.random() - 0.5);
      app.queueIndex = 0;
      playTrack(app.queue[0], { fromQueueIndex: 0 });
    });
    $('clearRecentBtn').addEventListener('click', () => { app.saved.recent = []; saveState(); renderRecent(); });
    $('refreshRecsBtn').addEventListener('click', () => refreshRecommendations());

    // Search
    $('searchForm').addEventListener('submit', (e) => { e.preventDefault(); performSearch($('searchInput').value); });
    $('searchInput').addEventListener('input', (e) => {
      $('clearSearchBtn').hidden = !e.target.value;
      if (!e.target.value) performSearch('');
    });
    $('clearSearchBtn').addEventListener('click', () => { $('searchInput').value = ''; $('clearSearchBtn').hidden = true; performSearch(''); });
    $('searchSubTabs').addEventListener('click', (e) => {
      const btn = e.target.closest('.utab');
      if (!btn) return;
      document.querySelectorAll('.utab').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      const s = btn.dataset.stab;
      $('searchResults').hidden = true;
      $('searchStatus').textContent = '';
      $('searchChartPane').hidden = s !== 'chart';
      $('searchExplorePane').hidden = s !== 'explore';
      $('searchSpotifyPane').hidden = s !== 'spotify';
    });
    $('chartPrevBtn').addEventListener('click', () => { app.chartPage -= 1; renderTopCharts(); });
    $('chartNextBtn').addEventListener('click', () => { app.chartPage += 1; renderTopCharts(); });
    $('searchExplorePane').addEventListener('click', (e) => {
      const tile = e.target.closest('.mood-tile');
      if (!tile) return;
      $('searchInput').value = tile.dataset.query;
      $('clearSearchBtn').hidden = false;
      $('searchExplorePane').hidden = true;
      performSearch(tile.dataset.query);
    });
    $('searchSpotifyForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const url = $('searchSpotifyInput').value.trim();
      switchTab('library');
      $('spotifyUrlInput').value = url;
      importSpotifyUrl(url);
    });

    // Library
    $('libFilterChips').addEventListener('click', (e) => {
      const chip = e.target.closest('.pill-chip');
      if (!chip) return;
      document.querySelectorAll('#libFilterChips .pill-chip').forEach((c) => c.classList.remove('active'));
      chip.classList.add('active');
      const f = chip.dataset.lfilter;
      if (f === 'spotify') $('spotifyCard').scrollIntoView({ behavior: 'smooth' });
      else if (f === 'songs') $('libLikedSection').scrollIntoView({ behavior: 'smooth' });
      else if (f === 'playlists') $('libPlaylistsSection').scrollIntoView({ behavior: 'smooth' });
    });
    $('tileLiked').addEventListener('click', () => $('libLikedSection').scrollIntoView({ behavior: 'smooth' }));
    $('tileSpotify').addEventListener('click', () => $('spotifyCard').scrollIntoView({ behavior: 'smooth' }));
    $('tileRecent').addEventListener('click', () => { switchTab('home'); $('recentSection').scrollIntoView({ behavior: 'smooth' }); });
    $('tileRecs').addEventListener('click', () => { switchTab('home'); $('recsSection').scrollIntoView({ behavior: 'smooth' }); });
    $('tileExport').addEventListener('click', () => {
      const blob = new Blob([JSON.stringify(app.saved, null, 2)], { type: 'application/json' });
      const a = document.createElement('a'); a.href = URL.createObjectURL(blob);
      a.download = `dande-music-backup-${new Date().toISOString().slice(0, 10)}.json`; a.click(); URL.revokeObjectURL(a.href);
      showToast('Backup exported');
    });
    $('importBackupInput').addEventListener('change', async (e) => {
      const f = e.target.files?.[0]; if (!f) return;
      try { app.saved = { ...defaultState, ...JSON.parse(await f.text()) }; saveState(); applyTheme(app.saved.theme); renderAllLists(); refreshRecommendations(); showToast('Backup restored'); }
      catch { showToast('Invalid backup file'); }
      e.target.value = '';
    });
    $('spotifyImportForm').addEventListener('submit', (e) => { e.preventDefault(); importSpotifyUrl($('spotifyUrlInput').value.trim()); });
    $('spotifyCsvInput').addEventListener('change', async (e) => { const f = e.target.files?.[0]; if (!f) return; importSpotifyCsvText(f.name, await f.text()); e.target.value = ''; });
    $('newPlaylistBtn').addEventListener('click', () => {
      const name = prompt('Playlist name:'); if (!name?.trim()) return;
      app.saved.playlists.push({ id: `pl_${Date.now()}`, name: name.trim(), tracks: [] });
      saveState(); renderLibrary(); renderHomePlaylists(); showToast(`Created "${name.trim()}"`);
    });
    $('playAllLikedBtn').addEventListener('click', () => {
      if (!app.saved.liked.length) return;
      app.queue = [...app.saved.liked]; app.queueIndex = 0; playTrack(app.saved.liked[0], { fromQueueIndex: 0 });
    });

    // Rooms
    $('roomServerSelect').addEventListener('change', (e) => { $('customServerInput').hidden = e.target.value !== 'custom'; });
    $('createRoomBtn').addEventListener('click', () => connectAndSend({ type: 'create_room', payload: { username: $('roomUsername').value.trim() } }));
    $('joinRoomForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const code = $('joinCodeInput').value.trim().toUpperCase();
      if (!code) { showLobbyStatus('Enter a 6-character room code.'); return; }
      connectAndSend({ type: 'join_room', payload: { room_code: code, username: $('roomUsername').value.trim() } });
    });
    $('leaveRoomBtn').addEventListener('click', () => disconnectRoom(true));
    $('requestSyncBtn').addEventListener('click', () => { sendWs('request_sync'); showToast('Sync requested'); });
    $('copyRoomCodeBtn').addEventListener('click', async () => { try { await navigator.clipboard.writeText(app.room.code); showToast(`Copied ${app.room.code}`); } catch { showToast(app.room.code); } });
    $('copyRoomLinkBtn').addEventListener('click', async () => {
      const url = `${location.origin}${location.pathname}?room=${encodeURIComponent(app.room.code)}`;
      try { await navigator.clipboard.writeText(url); showToast('Invite link copied'); } catch { showToast(url); }
    });
    $('participantControlToggle').addEventListener('change', (e) => sendWs('update_room_settings', { allow_participant_control: e.target.checked }));
    $('roomSearchTrackBtn').addEventListener('click', () => switchTab('search'));
    $('joinRequestsList').addEventListener('click', (e) => {
      const ap = e.target.closest('[data-approve-join]'), rj = e.target.closest('[data-reject-join]');
      if (ap) { sendWs('approve_join', { user_id: ap.dataset.approveJoin }); app.room.pendingJoins = app.room.pendingJoins.filter((x) => x.user_id !== ap.dataset.approveJoin); updateRoomUI(); }
      else if (rj) { sendWs('reject_join', { user_id: rj.dataset.rejectJoin, reason: 'Declined' }); app.room.pendingJoins = app.room.pendingJoins.filter((x) => x.user_id !== rj.dataset.rejectJoin); updateRoomUI(); }
    });
    $('suggestionsList').addEventListener('click', (e) => {
      const ap = e.target.closest('[data-approve-sug]'), rj = e.target.closest('[data-reject-sug]');
      if (ap) {
        const s = app.room.pendingSuggestions.find((x) => x.suggestion_id === ap.dataset.approveSug);
        sendWs('approve_suggestion', { suggestion_id: ap.dataset.approveSug });
        if (s?.track_info) { const t = normalizeTrack(s.track_info); if (t) playTrack(t); }
        app.room.pendingSuggestions = app.room.pendingSuggestions.filter((x) => x.suggestion_id !== ap.dataset.approveSug); updateRoomUI();
      } else if (rj) {
        sendWs('reject_suggestion', { suggestion_id: rj.dataset.rejectSug, reason: 'Skipped' });
        app.room.pendingSuggestions = app.room.pendingSuggestions.filter((x) => x.suggestion_id !== rj.dataset.rejectSug); updateRoomUI();
      }
    });
    $('chatForm').addEventListener('submit', (e) => {
      e.preventDefault();
      const text = $('chatInput').value.trim(); if (!text || !app.room.connected) return;
      sendWs('chat', { message: text }); $('chatInput').value = '';
    });

    // Mini & Full Player
    const openNp = () => { $('nowPlayingSheet').hidden = false; switchNpPane('player'); };
    $('openNowPlayingBtn').addEventListener('click', openNp);
    $('miniMetaBtn').addEventListener('click', openNp);
    $('closeNowPlayingBtn').addEventListener('click', () => { $('nowPlayingSheet').hidden = true; });
    $('miniPlayBtn').addEventListener('click', () => togglePlayPause());
    $('playBtn').addEventListener('click', () => togglePlayPause());
    $('miniPrevBtn').addEventListener('click', () => playPrev());
    $('prevBtn').addEventListener('click', () => playPrev());
    $('miniNextBtn').addEventListener('click', () => playNext(true));
    $('nextBtn').addEventListener('click', () => playNext(true));
    $('npLikeBtn').addEventListener('click', () => { toggleLike(app.currentTrack); renderAllLists(); });
    $('npQueueTabBtn').addEventListener('click', () => switchNpPane(app.activeNpPane === 'queue' ? 'player' : 'queue'));
    $('npLyricsTabBtn').addEventListener('click', () => switchNpPane(app.activeNpPane === 'lyrics' ? 'player' : 'lyrics'));
    $('npShuffleBtn').addEventListener('click', () => { app.shuffle = !app.shuffle; $('npShuffleBtn').classList.toggle('on', app.shuffle); showToast(app.shuffle ? 'Shuffle on' : 'Shuffle off'); });
    $('npRepeatBtn').addEventListener('click', () => { app.repeat = !app.repeat; $('npRepeatBtn').classList.toggle('on', app.repeat); showToast(app.repeat ? 'Repeat on' : 'Repeat off'); });
    $('npRoomShortcutBtn').addEventListener('click', () => { $('nowPlayingSheet').hidden = true; switchTab('rooms'); });
    $('seekBar').addEventListener('input', (e) => {
      if (!app.currentTrack) return;
      const dur = getCurrentDuration();
      if (dur > 0) {
        const target = (Number(e.target.value) / 100) * dur;
        seekToSeconds(target);
        if (app.room.connected && canControlRoom()) sendRoomPlayback('seek', app.currentTrack.ytId || app.currentTrack.id, Math.floor(target * 1000));
      }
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
        const name = prompt('New playlist name:'); if (!name?.trim()) return;
        app.saved.playlists.push({ id: `pl_${Date.now()}`, name: name.trim(), tracks: [app.currentTrack] });
        saveState(); renderLibrary(); renderHomePlaylists(); showToast(`Added to "${name.trim()}"`); return;
      }
      const names = app.saved.playlists.map((p, i) => `${i + 1}. ${p.name}`).join('\n');
      const idx = Number(prompt(`Add to playlist:\n${names}\n(Number)`)) - 1;
      if (idx >= 0 && idx < app.saved.playlists.length) {
        const pl = app.saved.playlists[idx];
        if (!pl.tracks.some((t) => t.id === app.currentTrack.id)) pl.tracks.push(app.currentTrack);
        saveState(); renderLibrary(); renderHomePlaylists(); showToast(`Added to "${pl.name}"`);
      }
    });

    const inviteRoom = new URLSearchParams(location.search).get('room');
    if (inviteRoom) {
      $('joinCodeInput').value = inviteRoom.toUpperCase();
      switchTab('rooms');
      showLobbyStatus(`Enter your name and tap Join for room ${inviteRoom.toUpperCase()}.`);
    }

    renderAllLists();
    refreshRecommendations();
    if ('serviceWorker' in navigator) navigator.serviceWorker.register('sw.js').catch(() => {});
  }

  document.addEventListener('DOMContentLoaded', init);
})();
