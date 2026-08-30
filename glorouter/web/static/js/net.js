/* Network mode and cellular data switcher for GloRouter */

(function (zlt) {
  "use strict";
  const $ = zlt.$;
  const modeHint = $('modehint');
  const dataHint = $('datahint');

  let modeBusy = false;
  let dataBusy = false;

  const segModeButtons = () => document.querySelectorAll('#seg button');
  const segDataButtons = () => document.querySelectorAll('#dataseg button');

  function markMode(friendly) {
    segModeButtons().forEach(b => b.classList.toggle('active', b.dataset.mode === friendly));
  }

  function markData(state) {
    const mode = state ? 'on' : 'off';
    segDataButtons().forEach(b => b.classList.toggle('active', b.dataset.dataswitch === mode));
  }

  async function loadNet() {
    try {
      const j = await zlt.fetchJSON('/api/net');
      markMode(j.friendly);
      modeHint.textContent = j.configured ? `router reports ${j.friendly || j.configured}` : '';
      markData(j.enabled);
      dataHint.textContent = j.enabled ? 'Cellular connection is active' : 'Cellular data is disconnected';
    } catch (e) {
      modeHint.textContent = 'Mode: ' + e.message;
    }
  }

  // Network mode buttons
  segModeButtons().forEach(btn => {
    btn.addEventListener('click', async () => {
      if (modeBusy) return;
      modeBusy = true;
      segModeButtons().forEach(b => b.disabled = true);
      modeHint.textContent = 'Setting ' + btn.textContent + '…';
      try {
        const j = await zlt.postJSON('/api/net', { mode: btn.dataset.mode });
        markMode(j.friendly);
        modeHint.textContent = `Set — router reports ${j.friendly || j.configured}`;
      } catch (e) {
        modeHint.textContent = 'Mode set failed: ' + e.message;
        loadNet();
      } finally {
        modeBusy = false;
        segModeButtons().forEach(b => b.disabled = false);
      }
    });
  });

  // Data switch buttons
  segDataButtons().forEach(btn => {
    btn.addEventListener('click', async () => {
      if (dataBusy) return;
      dataBusy = true;
      segDataButtons().forEach(b => b.disabled = true);
      const target = btn.dataset.dataswitch === 'on';
      dataHint.textContent = target ? 'Enabling cellular data…' : 'Disabling cellular data…';
      try {
        const j = await zlt.postJSON('/api/net', { enabled: target });
        markData(j.enabled);
        dataHint.textContent = j.enabled ? 'Cellular connection active' : 'Cellular data disconnected';
      } catch (e) {
        dataHint.textContent = 'Switch failed: ' + e.message;
        loadNet();
      } finally {
        dataBusy = false;
        segDataButtons().forEach(b => b.disabled = false);
      }
    });
  });

  loadNet();
})(window.zlt);
