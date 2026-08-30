/* Cellular data switcher for GloRouter */

(function (zlt) {
  "use strict";
  const $ = zlt.$;
  const hint = $('modehint');

  let modeBusy = false;
  const segButtons = () => document.querySelectorAll('#seg button');

  function markMode(mode) {
    segButtons().forEach(b => b.classList.toggle('active', b.dataset.mode === mode));
  }

  async function loadMode() {
    try {
      const j = await zlt.fetchJSON('/api/net');
      const active = j.enabled ? 'on' : 'off';
      markMode(active);
      hint.textContent = j.enabled ? 'Mobile cellular data is active' : 'Mobile cellular data is disabled';
    } catch (e) {
      hint.textContent = 'Data switch: ' + e.message;
    }
  }

  segButtons().forEach(btn => {
    btn.addEventListener('click', async () => {
      if (modeBusy) return;
      modeBusy = true;
      segButtons().forEach(b => b.disabled = true);
      const targetState = btn.dataset.mode === 'on';
      hint.textContent = targetState ? 'Enabling data…' : 'Disabling data…';
      try {
        const j = await zlt.postJSON('/api/net', { enabled: targetState });
        const active = j.enabled ? 'on' : 'off';
        markMode(active);
        hint.textContent = j.enabled ? 'Cellular data enabled' : 'Cellular data disabled';
      } catch (e) {
        hint.textContent = 'Failed: ' + e.message;
        loadMode();
      } finally {
        modeBusy = false;
        segButtons().forEach(b => b.disabled = false);
      }
    });
  });

  loadMode();
})(window.zlt);
