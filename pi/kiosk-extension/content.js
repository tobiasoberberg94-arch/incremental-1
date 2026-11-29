// Läuft auf jeder Seite im Kiosk-Browser.
(() => {
  if (window.top !== window) return;
  const local = location.hostname === 'localhost' || location.hostname === '127.0.0.1';
  if (local) {
    // dem Display mitteilen, dass die Erweiterung aktiv ist
    document.documentElement.dataset.kioskExt = '1';
    return;
  }

  const openedAt = Date.now();
  chrome.runtime.sendMessage({ type: 'config' }, (cfg) => {
    const home = `${cfg?.dashboard || 'http://localhost:8080'}/?kiosk=1`;
    const goHome = (ring) => { location.href = ring ? `${home}&ring=1` : home; };

    // 🏠-Knopf (im Shadow-DOM, damit die Seite ihn nicht verstellt)
    const addButton = () => {
      if (!document.body || document.getElementById('familien-display-home')) return;
      const host = document.createElement('div');
      host.id = 'familien-display-home';
      host.style.cssText = 'position:fixed;left:14px;top:14px;z-index:2147483647;';
      const root = host.attachShadow({ mode: 'closed' });
      root.innerHTML = `<style>
        button{width:64px;height:64px;border-radius:50%;border:0;font-size:30px;cursor:pointer;
          background:rgba(20,26,30,.72);color:#fff;box-shadow:0 4px 16px rgba(0,0,0,.4);
          transition:opacity .4s;opacity:1}
        button.faded{opacity:.28}
      </style><button title="Zurück zum Familien-Display">🏠</button>`;
      const btn = root.querySelector('button');
      let fadeTimer;
      const wake = () => { btn.classList.remove('faded'); clearTimeout(fadeTimer); fadeTimer = setTimeout(() => btn.classList.add('faded'), 4000); };
      btn.addEventListener('click', (e) => { e.preventDefault(); e.stopPropagation(); goHome(false); });
      document.addEventListener('pointerdown', wake, { passive: true, capture: true });
      wake();
      document.documentElement.appendChild(host);
    };
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', addButton);
    else addButton();
    // manche Seiten bauen ihr DOM komplett neu
    setInterval(addButton, 3000);

    // Klingel prüfen
    setInterval(() => {
      chrome.runtime.sendMessage({ type: 'ring' }, (res) => {
        const at = res?.last ? new Date(res.last.at).getTime() : 0;
        if (at > openedAt - 2000) {
          if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
          document.querySelectorAll('video').forEach((v) => { try { v.pause(); } catch {} });
          goHome(true);
        }
      });
    }, 2500);
  });
})();
