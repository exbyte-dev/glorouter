/* Live signal and router monitoring view for GloRouter */

(function (zlt) {
  "use strict";
  const $ = zlt.$;
  const root = document.documentElement;

  const METRIC = {
    bars: { min: 0, max: 5, fair: 2, good: 3, excellent: 4 },
  };

  function quality(bars) {
    const v = Number(bars);
    if (v >= 4) return ['excellent', 'var(--good)'];
    if (v >= 3) return ['good', 'var(--good)'];
    if (v >= 2) return ['fair', 'var(--fair)'];
    return ['poor', 'var(--poor)'];
  }

  function formatBytes(bytes) {
    let b = Number(bytes);
    if (isNaN(b) || b <= 0) return "0 B";
    const units = ["B", "KB", "MB", "GB", "TB"];
    for (let i = 0; i < units.length; i++) {
      if (b < 1024.0 || i === units.length - 1) return b.toFixed(2) + " " + units[i];
      b /= 1024.0;
    }
    return b.toFixed(2) + " TB";
  }

  function formatDuration(sec) {
    let s = parseInt(sec, 10);
    if (isNaN(s) || s <= 0) return "0s";
    let m = Math.floor(s / 60); s %= 60;
    let h = Math.floor(m / 60); m %= 60;
    let d = Math.floor(h / 24); h %= 24;
    let parts = [];
    if (d) parts.push(d + "d");
    if (h) parts.push(h + "h");
    if (m) parts.push(m + "m");
    parts.push(s + "s");
    return parts.join(" ");
  }

  const headbar = $('headbar');
  let compact = false;
  function onScroll() {
    const want = scrollY > 24;
    if (want === compact) return;
    compact = want;
    headbar.classList.toggle('compact', want);
  }
  addEventListener('scroll', onScroll, { passive: true });
  onScroll();

  /* --- walk-test history ---------------------------------------------------- */
  const HIST_MS = 15 * 60 * 1000;
  const hist = [];
  function pushHist(bars) {
    const now = Date.now();
    hist.push({ t: now, bars: Number(bars) || 0 });
    while (hist.length && now - hist[0].t > HIST_MS) hist.shift();
  }

  function drawSpark() {
    const svg = $('spark');
    if (hist.length < 2) { svg.innerHTML = ''; return; }
    const t0 = hist[0].t, span = Math.max(hist[hist.length - 1].t - t0, 1);
    const y = v => 92 - (Math.min(Math.max(v, 0), 5) / 5) * 84;
    const pts = hist.map(h => `${((h.t - t0) / span * 800).toFixed(1)},${y(h.bars).toFixed(1)}`);
    svg.innerHTML = `<polyline points="${pts.join(' ')}" fill="none" style="stroke:var(--q)"
        stroke-width="2" stroke-linejoin="round" vector-effect="non-scaling-stroke"/>`;
    $('sparkCaption').textContent = 'signal bars · last 15 min';
  }

  /* --- readings list -------------------------------------------------------- */
  function drawReadings(s) {
    const d = s.data || {};
    const dev = s.device || {};
    const traf = s.traffic || {};
    const plmn = s.plmn || {};

    const connStr = d.ConnectionStatus === "901" ? "Connected" : `Disconnected (${d.ConnectionStatus || 'N/A'})`;
    const netName = plmn.FullName || plmn.ShortName || "Glo";
    const netType = d.CurrentNetworkTypeEx === "101" ? "4G LTE" : (d.CurrentNetworkTypeEx ? `Type ${d.CurrentNetworkTypeEx}` : "LTE");

    const ROWS = [
      ['Device', `${dev.DeviceName || 'B311-221'} (${dev.Model || 'HUAWEI 4G Router 2'})`],
      ['Hardware', dev.HardwareVersion && dev.HardwareVersion !== 'N/A' ? dev.HardwareVersion : 'WL5B311M_A'],
      ['Network', `${netName} (${netType})`],
      ['Signal', `${d.SignalIcon || '0'} / 5 bars`],
      ['Active Clients', `${d.CurrentWifiUser || '0'} connected`],
      ['Connection', connStr],
      ['Live Download', (Number(traf.CurrentDownloadRate || 0) / 1024).toFixed(1) + " KB/s"],
      ['Live Upload', (Number(traf.CurrentUploadRate || 0) / 1024).toFixed(1) + " KB/s"],
      ['Session Data', `${formatBytes(traf.CurrentDownload || 0)} down / ${formatBytes(traf.CurrentUpload || 0)} up`],
      ['Session Time', formatDuration(traf.CurrentConnectTime || 0)],
      ['Uptime', formatDuration(dev.UpTime || 0)],
      ['DNS Servers', `${d.PrimaryDns || 'N/A'} / ${d.SecondaryDns || 'N/A'}`],
    ];

    $('readings').innerHTML = ROWS.map(([label, val]) =>
      `<div class="row"><span class="k">${label}</span><span class="v">${val ?? ''}</span></div>`
    ).join('');
  }

  /* --- status polling ------------------------------------------------------- */
  let timer = null, paused = false, pollBusy = false;
  let everLoaded = false;

  async function poll() {
    if (pollBusy) return;
    pollBusy = true;
    try {
      const s = await zlt.fetchJSON('/api/status');
      $('banner').classList.remove('show');
      $('host').textContent = (s.host || '').replace(/^https?:\/\//, '');
      $('dot').className = 'dot ' + (s.connected ? 'on' : 'off');
      $('sessionWord').textContent = s.connected ? 'connected' : 'disconnected';
      if (s.note) { $('note').textContent = s.note; $('note').classList.add('show'); }
      else $('note').classList.remove('show');

      const bars = s.data?.SignalIcon ?? 0;
      const [word, color] = quality(bars);
      root.style.setProperty('--q', color);
      $('bigVal').textContent = bars;
      $('qualityWord').textContent = word;
      $('fill').style.width = ((bars / 5) * 100) + '%';

      pushHist(bars);
      drawSpark();
      drawReadings(s);
      $('stamp').textContent = new Date().toLocaleTimeString();
    } catch (e) {
      $('banner').textContent = 'Cannot reach router (' + e.message + ')';
      $('banner').classList.add('show');
      $('dot').className = 'dot off';
      $('sessionWord').textContent = 'offline';
    } finally {
      pollBusy = false;
      if (!paused) {
        const ms = parseInt($('interval').value, 10) || 3000;
        timer = setTimeout(poll, ms);
      }
    }
  }

  $('pause').addEventListener('click', () => {
    paused = !paused;
    $('pause').textContent = paused ? 'Resume' : 'Pause';
    $('pause').classList.toggle('active', paused);
    if (!paused) poll();
    else if (timer) clearTimeout(timer);
  });

  $('interval').addEventListener('change', () => {
    if (timer) clearTimeout(timer);
    if (!paused) poll();
  });

  poll();
})(window.zlt);
