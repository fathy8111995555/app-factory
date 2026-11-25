# Skill: Add a feature bridge

How to add a new native Android feature that the web app can call from JavaScript.

## The pattern

1. **Bridge method** in `app/src/main/java/com/builder/htmlapp/MainActivity.java`, inside the
   `w.addJavascriptInterface(new Object() { ... }, "Android")` block:

   ```java
   @JavascriptInterface public void myFeature(String arg) {
       // runs on a background thread - use runOnUiThread or w.post for UI work
   }
   ```

   The page calls it as `Android.myFeature('...')`. Always guard in JS:
   `if (window.Android && Android.myFeature) { ... }`

2. **Permission** (if the feature needs one) in `app/src/main/AndroidManifest.xml`
   as `<uses-permission .../>`. Runtime permissions (camera, mic, location, notifications)
   also need a `requestPermissions(...)` entry in `onCreate`.

3. **Test button** in `app-content/index.html` so the feature can be tried on a phone
   right after install.

4. **Optional auto-config** via a meta tag: extend `META_JS` so a page can enable the
   feature declaratively, e.g. `<meta name="app-fullscreen" content="true">`.

## Rules

- Java code stays ASCII-only. User-facing strings live in the HTML, not the Java.
- Fully qualify Android classes instead of adding imports when it is one-off.
- Wrap risky calls in try/catch; show a Toast on failure instead of crashing.
- Commit `MainActivity.java` and `AndroidManifest.xml` and `index.html` in that order
  (45s apart). The push of `index.html` triggers the build; wait for a green run
  before touching anything else.
- If the build fails, read the run log first. Fix forward, never force-push.
