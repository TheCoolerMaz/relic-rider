// Web build smoke run: loads a served web build in headless Chromium (SwiftShader WebGL, real time, unlike
// --virtual-time-budget, which never runs the game's frames), prints the page's console and errors, and saves
// screenshots; optional key presses in between.
//
//   (cd teavm/build/dist/js/release/webapp && python3 -m http.server 8185 --bind 127.0.0.1) &
//   node scripts/web_smoke.mjs "http://127.0.0.1:8185/?menu=ik0" out_dir [steps]
//
// steps (default "wait:20,shot:boot"), comma separated: wait:<s>, shot:<name>, key:<Escape|Enter|ArrowDown|...>,
// click:<x>:<y>. Exit code 1 if the page threw an uncaught error.
import { spawn } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';

const [url, out = '.', stepsArg = 'wait:20,shot:boot'] = process.argv.slice(2);
if (!url) { console.error('usage: node scripts/web_smoke.mjs <url> [out_dir] [steps]'); process.exit(2); }
mkdirSync(out, { recursive: true });
const port = 9300 + Math.floor(Math.random() * 500);
const chrome = spawn('chromium', ['--headless=new', '--no-sandbox', '--enable-unsafe-swiftshader', '--use-angle=swiftshader',
    '--window-size=1280,720', '--autoplay-policy=no-user-gesture-required', `--remote-debugging-port=${port}`,
    `--user-data-dir=${out}/.profile`, 'about:blank'], { stdio: 'ignore' });
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let targets;
for (let i = 0; i < 50 && !targets; i++) {
    await sleep(200);
    try { targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json(); } catch { /* not up yet */ }
}
const page = targets.find((t) => t.type === 'page');
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((r) => ws.addEventListener('open', r));
let id = 0, errors = 0;
const pending = new Map();
ws.addEventListener('message', (m) => {
    const msg = JSON.parse(m.data);
    if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg.result ?? msg.error); pending.delete(msg.id); return; }
    if (msg.method === 'Runtime.consoleAPICalled') console.log('[console]', msg.params.args.map((a) => a.value ?? a.description).join(' '));
    if (msg.method === 'Runtime.exceptionThrown') {
        errors++;
        const d = msg.params.exceptionDetails;
        console.log('[error]', d.exception?.description ?? d.text);
    }
});
const send = (method, params = {}) => new Promise((r) => { const i = ++id; pending.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });

await send('Runtime.enable');
await send('Page.enable');
await send('Page.navigate', { url });
for (const step of stepsArg.split(',')) {
    const [kind, a, b] = step.split(':');
    if (kind === 'wait') await sleep(parseFloat(a) * 1000);
    else if (kind === 'shot') {
        const r = await send('Page.captureScreenshot', { format: 'png' });
        writeFileSync(`${out}/${a}.png`, Buffer.from(r.data, 'base64'));
        console.log('[shot]', `${out}/${a}.png`);
    } else if (kind === 'key') {
        const codes = { Escape: 27, Enter: 13, ArrowDown: 40, ArrowUp: 38, ArrowLeft: 37, ArrowRight: 39, ' ': 32 };
        const k = { key: a, code: a, windowsVirtualKeyCode: codes[a] ?? a.toUpperCase().charCodeAt(0) };
        await send('Input.dispatchKeyEvent', { type: 'keyDown', ...k });
        await sleep(80);
        await send('Input.dispatchKeyEvent', { type: 'keyUp', ...k });
    } else if (kind === 'click') {
        for (const type of ['mousePressed', 'mouseReleased'])
            await send('Input.dispatchMouseEvent', { type, x: +a, y: +b, button: 'left', clickCount: 1 });
    }
}
ws.close();
chrome.kill();
process.exit(errors ? 1 : 0);
