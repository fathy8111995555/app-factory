# Skill: app-content conventions

`app-content/` is the web app. Everything in it lands in the APK at
`file:///android_asset/www/`. Entry point: `index.html`.

## Meta tags the wrapper understands

```html
<meta name="app-fullscreen" content="true">     <!-- immersive fullscreen at start -->
<meta name="app-keep-screen-on" content="true"> <!-- screen never sleeps -->
<meta name="app-lock" content="true">           <!-- lock screen with fingerprint/PIN at start -->
```

## Bridge API (call as `Android.<method>`, always guarded)

| Call | What it does |
|---|---|
| `Android.toast(msg)` | Short Android toast |
| `Android.notify(title, body)` | Instant local notification |
| `Android.scheduleNotification(id, title, body, delayMs)` | Notification after delay (survives app close) |
| `Android.cancelNotification(id)` | Cancel a scheduled/shown notification |
| `Android.share(text)` | System share sheet |
| `Android.vibrate(ms)` | Vibrate |
| `Android.keepScreenOn(bool)` | Keep screen awake toggle |
| `Android.setFullscreen(bool)` | Immersive fullscreen toggle |
| `Android.lockApp()` / `Android.unlockApp()` | Biometric/PIN lock overlay |
| `Android.saveBlob(base64, mime)` | Internal: blob downloads land in Downloads |

Guard pattern: `if (window.Android && Android.vibrate) { Android.vibrate(300); }`

## Built-in behaviors (no code needed)

- `<input type="file">` opens the native picker; images read via FileReader are
  auto-compressed to max 900px JPEG so `localStorage` does not overflow.
- Downloads (including `blob:` URLs) save to the phone's Downloads folder.
- External links (`http(s)://` leaving the app, `tel:`, `mailto:`) open in the right app.
- Pull-to-refresh reloads the page.
- Back button navigates page history before closing.
- `splash.html` (optional) shows at startup for at least 1.5s.

## Rules

- Arabic text is normal UTF-8. If a commit turns it into mojibake, recommit before building.
- Store small data in `localStorage`; never whole photos (they are compressed, but still).
