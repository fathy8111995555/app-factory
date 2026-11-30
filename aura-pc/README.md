# Aura for PC (v38)

Desktop build of Aura. Runs in Chrome or Edge on a computer.

## How to run
1. Code > Download ZIP, then unzip.
2. Open `aura-pc/index.html` in Chrome or Edge.
3. Open Settings and paste your Gemini API key. It stays in this browser's localStorage.

Keyboard: Ctrl+K command palette, Ctrl+, settings, Ctrl+O open file, Ctrl+Shift+O open folder, Alt+M memory, Esc close.
Mic: browser speech recognition (Chrome). Voice replies: browser voices.
## Install as a desktop app
Install needs a web address, not a local file. From this folder run `python -m http.server 8000` and open `http://localhost:8000/` in Chrome or Edge, then use the Install button in the top bar (or the browser menu item to install the page). After the first visit the service worker keeps the files cached so the app opens offline.

## What is in v38
- Agent runtime: step budget, per-tool timeout, duplicate-call guard, tool error feedback, final-answer checks.
- PC layout: desktop width layout, textarea input (Enter sends, Shift+Enter newline), fixed input row.
- Command palette, shortcuts overlay, browser mic, PWA install hooks.

## Agent behaviour (v38 and v39)
- Step budget: at most 8 tool steps per reply, each tool has a 25 second timeout, and repeating the same call with the same inputs is refused with the earlier result.
- Tool errors go back to the model as guidance instead of failing the reply.
- Final answer step: if the step budget runs out, one last call with no tools asks the model to summarize what worked and what failed.
- Memory: when more than 30 new messages pile up, Aura folds the oldest ones into a short rolling summary that is kept with the conversation, so long chats do not lose the thread.

## Files on your computer
- "فتح ملف" or "فتح مجلد" (Ctrl+O, Ctrl+Shift+O) loads text files from the computer, or drag files onto the page.
- Aura can then read them, search inside them, and save a new text file (it asks before saving).
- Text files only, up to 4 MB each, and they stay in the page memory until it is closed.

## Files in this folder
- `index.html` app shell
- `style1.css` base styles
- `style2.css` PC layout and overlays
- `script1.js` app core
- `script2.js` chat, voice and tools
- `pc.js` PC layer: keyboard, palette, browser mic, install
- `pcfiles.js` opening files and folders from the computer, reading, searching, saving
- `manifest.json`, `sw.js`, `icon.svg` app manifest, offline cache and icon

## Notes
- Sensitive tools (notifications, SMS, contacts, screen control) stay off by default and are permission gated.
- The phone build is unchanged in `aura/` (single file).
