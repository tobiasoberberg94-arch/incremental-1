// Einmalige Anmeldung bei Ring. Speichert den Refresh-Token in data/ring-token.json,
// danach verbindet sich das Display automatisch (und erneuert den Token selbst).
//   npm run ring-login
import fs from 'node:fs';
import path from 'node:path';
import readline from 'node:readline/promises';
import { stdin as input, stdout as output } from 'node:process';
import { RingRestClient } from 'ring-client-api/rest-client';

const DATA_DIR = process.env.DATA_DIR || path.resolve('data');
const rl = readline.createInterface({ input, output });

console.log('🔔 Ring-Anmeldung für das Familien-Display\n');
const email = (await rl.question('Ring E-Mail: ')).trim();
const password = await rl.question('Ring Passwort: ');
const client = new RingRestClient({ email, password });

async function with2fa() {
  const code = (await rl.question('Bestätigungscode (SMS/E-Mail/App): ')).trim();
  try {
    return await client.getAuth(code);
  } catch {
    console.log('❌ Code falsch – bitte nochmal.');
    return with2fa();
  }
}

try {
  let auth;
  try {
    auth = await client.getCurrentAuth();
  } catch (err) {
    if (!client.promptFor2fa) throw err;
    console.log(`\n${client.promptFor2fa}`);
    auth = await with2fa();
  }
  fs.mkdirSync(DATA_DIR, { recursive: true });
  const file = path.join(DATA_DIR, 'ring-token.json');
  fs.writeFileSync(file, JSON.stringify({ refreshToken: auth.refresh_token, updatedAt: new Date().toISOString() }), { mode: 0o600 });
  console.log(`\n✅ Angemeldet! Token gespeichert in ${file}`);
  console.log('   Jetzt den Dienst neu starten:  sudo systemctl restart familien-display');
} catch (err) {
  console.error('\n❌ Anmeldung fehlgeschlagen:', err.message || err);
  process.exitCode = 1;
} finally {
  rl.close();
}
