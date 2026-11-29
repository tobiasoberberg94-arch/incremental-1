// Fragt beim lokalen Familien-Display nach dem letzten Ring-Ereignis.
// (Die Streaming-Seiten selbst dürfen wegen HTTPS nicht direkt auf http://localhost zugreifen.)
importScripts('config.js');

chrome.runtime.onMessage.addListener((msg, sender, reply) => {
  if (msg?.type === 'config') {
    reply({ dashboard: self.DASHBOARD });
    return false;
  }
  if (msg?.type === 'ring') {
    fetch(`${self.DASHBOARD}/api/ring`, { cache: 'no-store' })
      .then((r) => r.json())
      .then((data) => reply({ last: (data.history || []).find((e) => e.kind === 'ding') || null }))
      .catch(() => reply({ last: null }));
    return true; // Antwort kommt asynchron
  }
  return false;
});
