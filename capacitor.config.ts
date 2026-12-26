// @ts-ignore - @capacitor/cli is installed only in the APK copy of this
// tree (see docs/README-APK-fa.md), not in the Muse Space.
import type { CapacitorConfig } from "@capacitor/cli";

/**
 * Capacitor shell for the Android APK build.
 *
 * This file is NOT used by the Muse Space runtime. It is used in a copy of
 * this source tree where @capacitor/core, @capacitor/cli and
 * @capacitor/android are installed (see docs/README-APK-fa.md).
 *
 * What goes inside the APK: the built web client (client/dist) plus
 * public/ (manifest, service worker, icons). What does NOT go inside:
 * the family log, doctor settings, PIN or any token — those live on the
 * backend the app talks to (API endpoint set by the manager in settings),
 * or stay queued on the phone while offline.
 */
const config: CapacitorConfig = {
  // Change before the first signed release if you want another id;
  // after installing on the family phone, changing it makes Android
  // treat the update as a different app and the offline queue is lost.
  appId: "ir.example.diabetesapp",
  appName: "اپ دیابت کودک",
  webDir: "client/dist",
  backgroundColor: "#f4f8f6",
  server: {
    // Serve the bundled files over https://localhost inside the WebView so
    // localStorage, service workers and secure-context APIs behave.
    androidScheme: "https",
    // Never point this at a remote URL for the family build: the shell must
    // open offline. The backend is reached through the API adapter instead.
    cleartext: false,
  },
  plugins: {
    /* Native HTTP for every fetch/XHR in the WebView. Without it the
       cross-origin sync POSTs die on the CORS preflight (the family
       server answers OPTIONS 501) and pairing/sync never reach the
       server — proven on the family phone with 1.7.0. The app also
       calls the native plugin directly for sync (platform.ts), so
       this is the second layer, not the only one. */
    CapacitorHttp: { enabled: true },
  },
  android: {
    // The app only needs the INTERNET permission (added by Capacitor).
    // Do not add storage, contacts, location or notification permissions
    // without a deliberate family decision.
    allowMixedContent: false,
  },
};

export default config;
