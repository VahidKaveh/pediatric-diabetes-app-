/* Platform adapter: the one place that knows where the app is running.
 *
 * The same client runs in three shells:
 *  1. Muse Space (default): API calls go to the relative "./actions"
 *     endpoint with the family viewer's session; nothing to configure.
 *  2. Android APK (Capacitor WebView): bundled files are local, so the
 *     manager sets an absolute HTTPS API endpoint (+ optional bearer token)
 *     in manager settings; it is stored on that phone only.
 *  3. Standalone PWA on the family's own server: same as (2), plus the
 *     service worker in public/sw.js caches the shell for offline opening.
 *
 * UI code must not branch on the shell directly; it asks this module.
 * Medical logic never lives here. */
// @ts-ignore - asset import, resolved by the bundler to a URL string
import icon192Url from "./assets/icon-192.png";
// @ts-ignore - asset import, resolved by the bundler to a URL string
import icon512Url from "./assets/icon-512.png";
import { STORAGE_KEYS, migrateLegacyStorageKeys } from "./storage-keys";

/* Move any legacy name-bearing storage keys to the neutral keys before
   anything (api.ts included) reads the endpoint/token or the queue. */
migrateLegacyStorageKeys();

const API_ENDPOINT_KEY = STORAGE_KEYS.apiEndpoint;

/** Family sync server, prefilled in manager settings and changeable
 *  there. No token or pairing code is ever baked in. */
export const DEFAULT_SYNC_ENDPOINT = "https://sync.example.com/actions";
const API_TOKEN_KEY = STORAGE_KEYS.apiToken;

interface NativeNotification {
  id: number; title: string; body: string;
  schedule?: { at: Date; repeats?: boolean; every?: string; allowWhileIdle?: boolean };
  channelId?: string;
}
interface CapacitorGlobal {
  isNativePlatform?: () => boolean;
  getPlatform?: () => string;
  Plugins?: {
    App?: {
      /* NOT a Promise on the raw native bridge: Capacitor.addListener
         returns { remove } synchronously (the Promise-returning
         addListener exists only in the @capacitor/core JS wrapper,
         which this app deliberately does not bundle). Assuming a
         Promise here crashed boot on the family phone with
         "addListener(...).then is not a function". */
      addListener: (
        event: "backButton",
        cb: () => void,
      ) => unknown;
      exitApp?: () => void;
    };
    CapacitorHttp?: {
      request: (opts: {
        url: string; method: string;
        headers: Record<string, string>; data?: unknown;
        connectTimeout: number; readTimeout: number;
        responseType: "text";
      }) => Promise<{
        data: unknown; status: number;
        headers: Record<string, string>; url: string;
      }>;
    };
    SecureToken?: {
      get: () => Promise<{ token: string }>;
      set: (opts: { token: string }) => Promise<void>;
      remove: () => Promise<void>;
    };
    LocalNotifications?: {
      requestPermissions: () => Promise<{ display: string }>;
      checkPermissions: () => Promise<{ display: string }>;
      schedule: (opts: { notifications: NativeNotification[] }) => Promise<unknown>;
      cancel: (opts: { notifications: { id: number }[] }) => Promise<unknown>;
      getPending: () => Promise<{ notifications: { id: number }[] }>;
      createChannel?: (opts: Record<string, unknown>) => Promise<unknown>;
      checkExactNotificationSetting?: () => Promise<{ exact_alarm: string }>;
      changeExactNotificationSetting?: () => Promise<unknown>;
    };
  };
}

function capacitor(): CapacitorGlobal | null {
  const cap = (window as unknown as { Capacitor?: CapacitorGlobal }).Capacitor;
  if (cap) ensureNativeBridge(cap as unknown as Record<string, unknown>);
  return cap ?? null;
}

/* ---------- raw-bridge completion (1.8.5 field defect) ----------
 * Proven on the family phone 2026-12-26: pairing died with
 * "TypeError: w.Capacitor.nativePromise is not a function".
 * Root cause, from the delivered APK itself: assets/native-bridge.js
 * (the Capacitor 7.6.11 bridge init that defines nativePromise,
 * nativeCallback, fromNative and addListener) was MISSING from the
 * manually assembled APK. The native side still injected
 * window.Capacitor.PluginHeaders and generated Plugins.* proxies whose
 * bodies are literally `return w.Capacitor.nativePromise('CapacitorHttp',
 * 'request', options)` — so every plugin call (CapacitorHttp pairing/
 * sync, LocalNotifications, App, SecureToken) threw before reaching
 * native code. Same family as the 1.4.0 addListener crash: the app
 * assumed bridge functions that were never installed.
 *
 * Two layers now: (1) the APK ships assets/native-bridge.js again
 * (installability gate checks for it), and (2) this shim completes the
 * raw bridge from the one primitive that IS always present inside the
 * APK — window.androidBridge.postMessage(JSON) — replicating the
 * Capacitor 7.6.11 wire protocol exactly (callbackId / pluginId /
 * methodName / options out; Capacitor.fromNative({callbackId, success,
 * data|error, save}) back). It installs ONLY when nativePromise is
 * missing, so a healthy bridge is never touched; if the real bridge
 * init runs later it replaces these functions wholesale and later
 * calls stay consistent. */
interface BridgeStoredCall {
  callback?: (data: unknown, error?: unknown) => void;
  resolve?: (data: unknown) => void;
  reject?: (error: unknown) => void;
}
let bridgeShimInstalledFor: object | null = null;

export function ensureNativeBridge(cap: Record<string, unknown>): boolean {
  try {
    if (typeof cap.nativePromise === "function") return false;
    const win = window as unknown as {
      androidBridge?: {
        postMessage: (msg: string) => void;
        onmessage?: ((event: { data: string }) => void) | null;
      };
      document?: Document;
    };
    const androidBridge = win.androidBridge;
    if (!androidBridge || typeof androidBridge.postMessage !== "function") {
      return false;
    }
    if (bridgeShimInstalledFor === cap) return true;
    bridgeShimInstalledFor = cap;

    const callbacks = new Map<string, BridgeStoredCall>();
    let callbackIdCount = Math.floor(Math.random() * 134217728);

    const returnResult = (result: {
      callbackId?: string; success?: boolean;
      data?: unknown; error?: unknown; save?: boolean;
    }) => {
      try {
        const stored = result.callbackId !== undefined
          ? callbacks.get(result.callbackId) : undefined;
        if (stored) {
          let error = result.error;
          if (error && typeof error === "object") {
            const err = new Error(
              String((error as { message?: unknown }).message ?? ""));
            for (const k of Object.keys(error)) {
              if (k === "__proto__" || k === "constructor"
                || k === "prototype") continue;
              (err as unknown as Record<string, unknown>)[k] =
                (error as Record<string, unknown>)[k];
            }
            error = err;
          }
          if (typeof stored.callback === "function") {
            if (result.success) stored.callback(result.data);
            else stored.callback(null, error);
          } else if (typeof stored.resolve === "function") {
            if (result.success) stored.resolve(result.data);
            else stored.reject?.(error);
            if (result.callbackId !== undefined) {
              callbacks.delete(result.callbackId);
            }
          }
        }
        if (result.save === false && result.callbackId !== undefined) {
          callbacks.delete(result.callbackId);
        }
      } catch { /* a bad native result must never crash the app */ }
    };

    const toNative = (
      pluginName: string, methodName: string,
      options: unknown, stored?: BridgeStoredCall,
    ): string | null => {
      try {
        let callbackId = "-1";
        if (stored && (typeof stored.callback === "function"
          || typeof stored.resolve === "function")) {
          callbackId = String(++callbackIdCount);
          callbacks.set(callbackId, stored);
        }
        androidBridge.postMessage(JSON.stringify({
          callbackId, pluginId: pluginName, methodName,
          options: options ?? {},
        }));
        return callbackId;
      } catch { return null; }
    };

    cap.toNative = toNative;
    cap.fromNative = returnResult;
    cap.nativeCallback = (
      pluginName: string, methodName: string,
      options: unknown, callback?: BridgeStoredCall["callback"],
    ) => {
      if (typeof options === "function") {
        callback = options as BridgeStoredCall["callback"];
        options = null;
      }
      return toNative(pluginName, methodName, options, { callback });
    };
    cap.nativePromise = (
      pluginName: string, methodName: string, options: unknown,
    ) => new Promise((resolve, reject) => {
      const id = toNative(pluginName, methodName, options, { resolve, reject });
      if (id === null) reject(new Error("native bridge unavailable"));
    });
    cap.addListener = (
      pluginName: string, eventName: string,
      callback: BridgeStoredCall["callback"],
    ) => {
      const callbackId = toNative(
        pluginName, "addListener", { eventName }, { callback });
      return {
        remove: () => {
          toNative(pluginName, "removeListener",
            { callbackId, eventName }, { callback });
        },
      };
    };
    cap.removeListener = (
      pluginName: string, callbackId: string, eventName: string,
      callback?: BridgeStoredCall["callback"],
    ) => {
      toNative(pluginName, "removeListener",
        { callbackId, eventName }, { callback });
    };
    if (typeof cap.isNativePlatform !== "function") {
      cap.isNativePlatform = () => true;
    }
    if (typeof cap.getPlatform !== "function") {
      cap.getPlatform = () => "android";
    }
    if (typeof cap.isPluginAvailable !== "function") {
      cap.isPluginAvailable = (name: string) =>
        !!cap.Plugins && name in (cap.Plugins as object);
    }
    if (typeof cap.triggerEvent !== "function") {
      cap.triggerEvent = (eventName: string, _target?: unknown,
        eventData?: Record<string, unknown>) => {
        try {
          const doc = win.document;
          if (!doc) return;
          const ev = doc.createEvent("Events") as Event
            & Record<string, unknown>;
          ev.initEvent(eventName, false, false);
          if (eventData) {
            for (const k of Object.keys(eventData)) ev[k] = eventData[k];
          }
          doc.dispatchEvent(ev);
        } catch { /* event delivery is best-effort */ }
      };
    }
    /* Unconditional, mirroring the real bridge: the shim only installs
       when nativePromise is missing, so it owns the wire. A guarded
       assignment would leave a half-initialized bridge's onmessage
       (bound to a dead callback table) swallowing every reply and
       hanging pairing/sync silently. */
    androidBridge.onmessage = (event) => {
      try { returnResult(JSON.parse(event.data)); } catch { /* ignore */ }
    };
    return true;
  } catch { return false; }
}

/** True inside the Capacitor Android/iOS shell. */
export function isNativeShell(): boolean {
  try {
    const cap = capacitor();
    if (!cap) return false;
    if (cap.isNativePlatform?.() === true) return true;
    const plat = cap.getPlatform?.();
    if (plat === "android" || plat === "ios") return true;
    /* Bridge present but isNativePlatform missing/false (seen as a boot
       dead-end risk): native-only plugins prove the APK shell. */
    return !!(cap.Plugins?.CapacitorHttp || cap.Plugins?.SecureToken);
  } catch { return false; }
}

/** Boot recovery decision (1.8.0 field defect): inside the APK a failed
 *  first state fetch must never dead-end on an "offline" page while the
 *  phone is online. An endpoint saved without a pairing token is not a
 *  connection at all — recover to full local mode. A paired phone whose
 *  server is unreachable falls back to the local log only when no cached
 *  family state exists, so an empty local log never hides server data. */
export function bootRecoveryMode(input: {
  native: boolean; endpoint: string; hasToken: boolean; hasCache: boolean;
  wasPaired?: boolean;
}): "none" | "unpaired-local" | "paired-local-fallback" | "re-pair" {
  if (!input.native) return "none";
  /* A phone that synced before but whose token is now unreadable must
     keep its endpoint and be told to re-pair — never silently split
     into a diverging local-only log. */
  if (input.endpoint && !input.hasToken && input.wasPaired) return "re-pair";
  if (input.endpoint && !input.hasToken) return "unpaired-local";
  if (!input.hasCache) return "paired-local-fallback";
  return "none";
}

/** True when launched from the home screen (installed PWA / APK-like). */
export function isStandalone(): boolean {
  if (isNativeShell()) return true;
  const nav = window.navigator as Navigator & { standalone?: boolean };
  return window.matchMedia?.("(display-mode: standalone)").matches === true
    || nav.standalone === true;
}

/** Short Persian label of the current shell, for manager settings. */
export function shellLabelFa(): string {
  if (isNativeShell()) return "اپ اندروید (APK)";
  if (isStandalone()) return "نسخه نصب‌شده روی گوشی (PWA)";
  if (window.location.pathname.includes("/spaces/")) return "نسخه داخل Muse";
  return "نسخه وب";
}

/* ---------- API endpoint / token (APK + standalone shells) ---------- */

export function getApiEndpointOverride(): string {
  try { return localStorage.getItem(API_ENDPOINT_KEY) ?? ""; } catch { return ""; }
}
/* The sync token lives in Android secure storage (Keystore-backed
   AES-GCM, SecureTokenPlugin) inside the APK. It is loaded once into
   memory; every API call awaits that load, so the first request after
   boot never races ahead without the token. A legacy localStorage
   token is migrated into secure storage and then deleted. Outside the
   APK (browser/PWA) there is no hardware store, so localStorage is the
   documented fallback and the UI says so. */
let tokenCache: string | null = null;
let tokenReady: Promise<string> | null = null;

function secureTokenPlugin() {
  return capacitor()?.Plugins?.SecureToken ?? null;
}
export function hasSecureTokenStorage(): boolean {
  return isNativeShell() && secureTokenPlugin() !== null;
}
export function getApiToken(): string {
  if (tokenCache !== null) return tokenCache;
  try { return localStorage.getItem(API_TOKEN_KEY) ?? ""; } catch { return ""; }
}
export function loadApiToken(): Promise<string> {
  if (tokenCache !== null) return Promise.resolve(tokenCache);
  if (tokenReady) return tokenReady;
  tokenReady = (async () => {
    const plugin = secureTokenPlugin();
    let legacy = "";
    try { legacy = localStorage.getItem(API_TOKEN_KEY) ?? ""; } catch { /* ignore */ }
    if (plugin && isNativeShell()) {
      try {
        const { token } = await plugin.get();
        if (token) {
          tokenCache = token;
          try { localStorage.removeItem(API_TOKEN_KEY); } catch { /* ignore */ }
          return token;
        }
        if (legacy) {
          await plugin.set({ token: legacy });
          tokenCache = legacy;
          try { localStorage.removeItem(API_TOKEN_KEY); } catch { /* ignore */ }
          return legacy;
        }
      } catch { /* fall back to legacy value below */ }
    }
    tokenCache = legacy;
    return legacy;
  })();
  return tokenReady;
}
async function persistApiToken(token: string): Promise<void> {
  tokenCache = token;
  tokenReady = Promise.resolve(token);
  const plugin = secureTokenPlugin();
  if (plugin && isNativeShell()) {
    try {
      if (token) await plugin.set({ token });
      else await plugin.remove();
      try { localStorage.removeItem(API_TOKEN_KEY); } catch { /* ignore */ }
      return;
    } catch { /* fall through to localStorage fallback */ }
  }
  try {
    if (token) localStorage.setItem(API_TOKEN_KEY, token);
    else localStorage.removeItem(API_TOKEN_KEY);
  } catch { /* caller reports */ }
}

/** Only HTTPS endpoints are accepted. Plain http://localhost is a
 *  developer-only exception in a desktop browser — never in the APK or
 *  an installed PWA, where localhost is the phone itself (M5). */
export function apiEndpointError(value: string): string | null {
  const v = value.trim();
  if (!v) return null;
  let url: URL;
  try { url = new URL(v); } catch { return "آدرس سرور درست نیست؛ باید با https:// شروع شود."; }
  /* 1.8.3 field defect: the anonymized placeholder endpoint shipped
     prefilled in the APK, so pairing failed with a generic network
     error against a host that does not exist. A placeholder address
     must say so plainly, never read as a connection failure. The
     family APK build substitutes the real sync host. */
  if (url.hostname === "example.com" || url.hostname.endsWith(".example.com")) {
    return "آدرس سرور هنوز آدرس نمونه است؛ آدرس واقعی سرور خانواده را وارد کن.";
  }
  const local = url.hostname === "localhost" || url.hostname === "127.0.0.1";
  const devBrowser = !isNativeShell() && !isStandalone();
  if (url.protocol !== "https:" && !(local && url.protocol === "http:" && devBrowser)) {
    return "آدرس سرور باید https باشد تا دفتر خانواده رمزگذاری‌شده بماند.";
  }
  return null;
}

/** Safe cache cleanup: unregisters service workers and drops Cache
 *  Storage shells only. It NEVER touches localStorage, so the log,
 *  offline queue and settings on this phone are preserved. Used by the
 *  boot-error screen and automatically inside the APK, where a stale
 *  shell from an older install must not shadow the bundled assets. */
export async function clearShellCaches(): Promise<void> {
  try {
    if ("serviceWorker" in navigator) {
      const regs = await navigator.serviceWorker.getRegistrations();
      await Promise.all(regs.map((r) => r.unregister().catch(() => false)));
    }
  } catch { /* best effort */ }
  try {
    if ("caches" in window) {
      const keys = await caches.keys();
      await Promise.all(keys.map((k) => caches.delete(k).catch(() => false)));
    }
  } catch { /* best effort */ }
}

export function saveApiConfig(
  endpoint: string, token: string, tokenAlreadyPersisted = false,
): string | null {
  const err = apiEndpointError(endpoint);
  if (err) return err;
  try {
    if (endpoint.trim()) localStorage.setItem(API_ENDPOINT_KEY, endpoint.trim());
    else localStorage.removeItem(API_ENDPOINT_KEY);
  } catch { return "ذخیره روی این گوشی انجام نشد."; }
  if (!tokenAlreadyPersisted) void persistApiToken(token.trim());
  return null;
}

/** {base}/pair derived from the configured actions endpoint. */
export function pairUrlFor(endpoint: string): string | null {
  try {
    const url = new URL(endpoint.trim());
    url.pathname = url.pathname.replace(/\/actions\/?$/, "").replace(/\/$/, "") + "/pair";
    url.search = ""; url.hash = "";
    return url.toString();
  } catch { return null; }
}

/* ---------- sync transport: native HTTP inside the APK ----------
 * Real-phone evidence (1.7.0): pairing with a correct code failed with
 * «به سرور وصل نشد» and the request never reached the server. Cause
 * proven against the live server: a cross-origin POST with
 * content-type application/json (and Authorization for /actions) makes
 * the WebView send a CORS preflight first; the sync server answers
 * OPTIONS with 501 and no Access-Control headers, so the browser
 * blocks the real request before it is sent. CSP already allows
 * https: — CORS was the wall. Inside the APK every sync request
 * therefore goes through Capacitor's native HTTP plugin (bundled in
 * the Android core, no CORS, no preflight); capacitor.config also
 * enables the native fetch patch as a second layer. Outside the APK
 * (Space/PWA) plain fetch is used as before. */

export function hasNativeHttp(): boolean {
  return isNativeShell()
    && typeof capacitor()?.Plugins?.CapacitorHttp?.request === "function";
}

const SYNC_TIMEOUT_MS = 15000;

/** 1.8.9 field defect: Manager's phone network filters port 8445 — the
 *  app only connected with VPN on. The family server also listens on
 *  2096 (common alt-HTTPS port), same auth/DB. On a network failure
 *  syncFetch retries once on the alternate port; action writes carry
 *  clientMutationId idempotency, so a retry cannot double-record. */
export function alternateSyncUrl(input: string): string | null {
  try {
    const url = new URL(input);
    if (url.port === "8445") url.port = "2096";
    else if (url.port === "2096") url.port = "8445";
    else return null;
    return url.toString();
  } catch { return null; }
}

/** fetch-shaped transport for sync calls: native HTTP in the APK for
 *  absolute http(s) URLs, plain fetch everywhere else. */
export async function syncFetch(
  input: string, init: RequestInit = {},
): Promise<Response> {
  try {
    return await syncFetchOnce(input, init);
  } catch (error) {
    const alt = alternateSyncUrl(input);
    if (!alt) throw error;
    return syncFetchOnce(alt, init);
  }
}

async function syncFetchOnce(
  input: string, init: RequestInit = {},
): Promise<Response> {
  const plugin = capacitor()?.Plugins?.CapacitorHttp;
  const absolute = /^https?:\/\//i.test(input);
  if (!isNativeShell() || !plugin || !absolute) {
    return fetch(input, init);
  }
  const headers: Record<string, string> = {};
  new Headers(init.headers).forEach((v, k) => { headers[k] = v; });
  const body = typeof init.body === "string" ? init.body : undefined;
  /* Canonical CapacitorHttp shape: JSON bodies go as a raw object
     (the documented form), not a pre-stringified string. */
  let nativeData: unknown = body;
  if (body !== undefined) {
    try { nativeData = JSON.parse(body) as unknown; } catch { nativeData = body; }
  }
  const request = (async () => {
    try {
      return await plugin.request({
        url: input,
        method: (init.method ?? "GET").toUpperCase(),
        headers,
        ...(body !== undefined ? { data: nativeData } : {}),
        connectTimeout: SYNC_TIMEOUT_MS,
        readTimeout: SYNC_TIMEOUT_MS,
        responseType: "text",
      });
    } catch (nativeError) {
      /* Second layer: the config-enabled fetch patch also routes
         through native HTTP. If the direct plugin call rejects
         (bridge/plugin fault), one fetch attempt still gets a
         chance; its failure keeps the native error detail. */
      try {
        const res = await fetch(input, init);
        return {
          status: res.status,
          headers: (() => { const h: Record<string,string> = {};
            res.headers.forEach((v, k) => { h[k] = v; }); return h; })(),
          url: input,
          data: await res.text(),
        };
      } catch { throw nativeError; }
    }
  })();
  const native = init.signal
    ? await Promise.race([
        request,
        new Promise<never>((_resolve, reject) => {
          const signal = init.signal as AbortSignal;
          if (signal.aborted) reject(signal.reason ?? new Error("aborted"));
          else signal.addEventListener("abort",
            () => reject(signal.reason ?? new Error("aborted")),
            { once: true });
        }),
      ])
    : await request;
  const data = native.data;
  const text = typeof data === "string" ? data
    : data === null || data === undefined ? ""
    : JSON.stringify(data);
  return new Response(native.status === 204 ? null : text, {
    status: native.status,
    headers: native.headers ?? {},
  });
}

/** Family-server response adapter (1.8.7 field defect).
 *  The family sync server returns the bare action result
 *  ({ok, id, message} / the getState object), per SYNC-PROTOCOL.
 *  The action SDK client, however, unwraps `body.data` — so every
 *  family-server call resolved to `undefined`, the write path threw
 *  reading `.ok`, and records that HAD reached the server stayed in
 *  the offline queue forever, mislabeled «اینترنت نیست». Pairing
 *  worked only because it bypasses the SDK. Wrap a bare JSON result
 *  in {data: …} here, in the one adapter every call passes through.
 *  Error statuses pass through untouched (the SDK throws on them and
 *  the queue classifies by status); a body that already carries
 *  `data` or `error` is left alone. */
export async function wrapFamilyActionResponse(
  res: Response,
): Promise<Response> {
  if (!res.ok) return res;
  const text = await res.clone().text().catch(() => "");
  if (!text) return res;
  let body: unknown;
  try { body = JSON.parse(text) as unknown; } catch { return res; }
  if (!body || typeof body !== "object" || Array.isArray(body)) return res;
  /* The family server NEVER returns an SDK envelope, so every bare
     2xx JSON object wraps — even one carrying data/error fields.
     (Call-site guard: this runs only with a family endpoint set.) */
  const headers = new Headers(res.headers);
  headers.set("content-type", "application/json");
  headers.delete("content-length");
  headers.delete("content-encoding");
  return new Response(JSON.stringify({ data: body }), {
    status: res.status, headers,
  });
}

/** Classify a thrown sync error: did the server answer (HTTP status
 *  present — precise Persian, never «اینترنت نیست»), or did the
 *  request never arrive (network)? The queue uses this to decide
 *  whether one bad item may block the rest: a hard 4xx rejection
 *  (not 401/403/408/429) is parked in the failed inbox and the queue
 *  continues; network, auth, rate-limit and 5xx stop the flush.
 *  The caller applies that split on the returned status. */
export function classifySyncError(error: unknown): {
  kind: "server" | "network"; status?: number; messageFa: string;
} {
  const status = (error as { status?: unknown } | null)?.status;
  if (typeof status === "number" && status >= 400) {
    return { kind: "server", status, messageFa: syncHttpErrorMessage(status, "sync") };
  }
  const text = error instanceof Error ? error.message : String(error ?? "");
  const m = /\bfailed:?\s+(\d{3})\b/.exec(text)
    ?? /\bHTTP(?:\/[\d.]+)?\s+(\d{3})\b/i.exec(text)
    ?? /\bstatus(?:\s+code)?\s*[:=]?\s*(\d{3})\b/i.exec(text);
  if (m) {
    const s = Number(m[1]);
    if (s >= 400) {
      return { kind: "server", status: s, messageFa: syncHttpErrorMessage(s, "sync") };
    }
  }
  /* D8: HTTP 200 with a non-JSON body (wrong endpoint / captive
     portal) is a server-answer problem, not «no internet». */
  if (error instanceof SyntaxError
    || /unexpected token|not valid json|json.*parse|failed to parse/i.test(text)) {
    return {
      kind: "server",
      messageFa: "سرور جواب داد ولی جوابش خوانا نبود؛ نشانی سرور (…/actions) را در تنظیمات بررسی کن.",
    };
  }
  return { kind: "network", messageFa: syncNetworkErrorMessage(error) };
}

/** The server answered, but not with success: say which kind of
 *  failure it was, in plain Persian. A wrong/expired pairing code
 *  must never read as «could not connect». */
export function syncHttpErrorMessage(
  status: number, context: "pair" | "sync",
): string {
  if (context === "pair" && status === 403) {
    return "سرور این گوشی را قبول نکرد؛ کد جفت‌سازی ممکن است درست باشد ولی این گوشی قبلاً باطل شده باشد. از مدیر سرور کد تازه و بررسی دستگاه را بخواه.";
  }
  if (context === "pair" && (status === 400 || status === 401)) {
    return "کد جفت‌سازی درست نیست یا مهلتش تمام شده است؛ از مدیر سرور کد تازه بگیر و دوباره وارد کن.";
  }
  if (status === 401 || status === 403) {
    return "سرور این گوشی را قبول نکرد؛ اتصال این گوشی ممکن است باطل شده باشد. دوباره جفت‌سازی کن.";
  }
  if (status === 404) {
    return "سرور جواب داد ولی این نشانی روی سرور نیست؛ آدرس سرور در تنظیمات را بررسی کن.";
  }
  if (status === 429) {
    return "تلاش‌ها زیاد شده و سرور موقتاً جواب نمی‌دهد؛ چند دقیقه صبر کن و دوباره بزن.";
  }
  if (status >= 500) {
    return `خود سرور خطا داد (کد ${status})؛ اینترنت گوشی سالم است. کمی بعد دوباره بزن یا به مدیر سرور بگو.`;
  }
  return `سرور جواب غیرمنتظره داد (کد ${status})؛ دوباره بزن و اگر ماند به مدیر سرور بگو.`;
}

/** The request never got an answer: separate timeout / certificate /
 *  name-resolution / plain connection failure, plainly. */
export function syncNetworkErrorMessage(error: unknown): string {
  const text = error instanceof Error
    ? `${error.name} ${error.message}` : String(error ?? "");
  if (/timeout|timed out|abort/i.test(text)) {
    return "سرور در مهلت مقرر جواب نداد؛ اینترنت گوشی یا خود سرور کند یا قطع است. دوباره بزن.";
  }
  if (/ssl|certificate|cert_|handshake/i.test(text)) {
    return "اتصال امن به سرور برقرار نشد (گواهی سرور)؛ ساعت گوشی را بررسی کن و اگر ماند به مدیر سرور بگو.";
  }
  if (/unknownhost|unable to resolve|name not resolved|dns/i.test(text)) {
    return "نام سرور پیدا نشد؛ اینترنت گوشی را بررسی کن و آدرس سرور در تنظیمات را چک کن.";
  }
  /* Keep the real native detail (sanitized, no codes/tokens) so a
     screenshot of the failure names the cause instead of hiding it. */
  /* D17: mask any long token-like run, not only dashed/Bearer forms. */
  const detail = text.replace(/[A-Za-z0-9]{4,}-[A-Za-z0-9-]{4,}/g, "…")
    .replace(/Bearer\s+\S+/gi, "Bearer …")
    .replace(/[A-Za-z0-9_+/=-]{16,}/g,
      (m) => (/\d/.test(m) ? "…" : m)).slice(0, 140).trim();
  return "به سرور وصل نشد؛ اینترنت گوشی و آدرس سرور را بررسی کن."
    + (detail && detail !== "Error" ? ` (جزئیات فنی: ${detail})` : "");
}

/** Pair this phone with the family sync server using a one-time code.
 *  Protocol (docs/SYNC-PROTOCOL-fa.md): POST {origin}/pair
 *  {code, deviceName} -> {token, deviceId}. The code is used once and
 *  never stored; the returned token goes to secure storage. No token
 *  or key is baked into the APK or the source package. */
export async function pairWithSyncServer(
  endpoint: string, code: string, deviceName: string,
): Promise<{ ok: boolean; message: string }> {
  const err = apiEndpointError(endpoint);
  if (err || !endpoint.trim()) {
    return { ok: false, message: err ?? "اول آدرس سرور را بنویس." };
  }
  if (code.trim().length < 4) {
    return { ok: false, message: "کد جفت‌سازی را کامل بنویس." };
  }
  const pairUrl = pairUrlFor(endpoint);
  if (!pairUrl) return { ok: false, message: "آدرس سرور درست نیست." };
  try {
    const res = await syncFetch(pairUrl, {
      method: "POST",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ code: code.trim(), deviceName }),
      ...(typeof AbortSignal.timeout === "function"
        ? { signal: AbortSignal.timeout(SYNC_TIMEOUT_MS) } : {}),
    });
    if (!res.ok) {
      return {
        ok: false,
        message: `${syncHttpErrorMessage(res.status, "pair")} ثبت و محاسبه روی گوشی ادامه دارد.`,
      };
    }
    const data = await res.json() as { token?: unknown };
    if (typeof data.token !== "string" || data.token.length < 8) {
      return { ok: false, message: "سرور توکن نداد؛ جفت‌سازی انجام نشد." };
    }
    await persistApiToken(data.token);
    const saveErr = saveApiConfig(endpoint.trim(), data.token, true);
    if (saveErr) return { ok: false, message: saveErr };
    return {
      ok: true,
      message: "این گوشی جفت شد و همگام‌سازی از همین حالا شروع می‌شود؛ لازم نیست برنامه را ببندی.",
    };
  } catch (e) {
    return {
      ok: false,
      message: `${syncNetworkErrorMessage(e)} ثبت و محاسبه روی گوشی ادامه دارد.`,
    };
  }
}

/** Revoke this device on the server (POST {base}/revoke with the device
 *  token), then clear the local connection either way. If the server is
 *  unreachable the token may still be valid there; the message says so
 *  plainly instead of pretending. */
export async function revokeSyncDevice(): Promise<{ ok: boolean; message: string }> {
  const endpoint = getApiEndpointOverride();
  const token = await loadApiToken();
  let serverOk = false;
  if (endpoint && token) {
    const revokeUrl = pairUrlFor(endpoint)?.replace(/\/pair$/, "/revoke");
    if (revokeUrl) {
      try {
        const res = await syncFetch(revokeUrl, {
          method: "POST",
          headers: {
            "content-type": "application/json",
            authorization: `Bearer ${token}`,
          },
          body: "{}",
        });
        serverOk = res.ok;
      } catch { serverOk = false; }
    }
  }
  saveApiConfig("", "");
  saveSyncStatus({ lastSyncAt: null, lastErrorFa: null });
  return serverOk
    ? { ok: true, message: "این گوشی از سرور باطل شد و اتصالش پاک شد؛ برنامه در حالت محلی همین گوشی ادامه می‌دهد." }
    : { ok: false, message: "اتصال روی این گوشی پاک شد، ولی سرور جواب نداد؛ توکن این گوشی ممکن است هنوز روی سرور معتبر باشد. از مدیر سرور بخواه این دستگاه را آنجا باطل کند." };
}

/** Disconnect without revoking: local endpoint/token cleared, the log
 *  on this phone and on the server both stay. */
export function disconnectSync(): void {
  saveApiConfig("", "");
  saveSyncStatus({ lastSyncAt: null, lastErrorFa: null });
}

/* ---------- sync status (simple, for the mother) ---------- */
export interface SyncStatus {
  lastSyncAt: string | null;
  lastErrorFa: string | null;
}
export function loadSyncStatus(): SyncStatus {
  try {
    const raw = JSON.parse(
      localStorage.getItem(STORAGE_KEYS.syncStatus) ?? "null") as SyncStatus | null;
    return {
      lastSyncAt: typeof raw?.lastSyncAt === "string" ? raw.lastSyncAt : null,
      lastErrorFa: typeof raw?.lastErrorFa === "string" ? raw.lastErrorFa : null,
    };
  } catch { return { lastSyncAt: null, lastErrorFa: null }; }
}
export function saveSyncStatus(status: SyncStatus): void {
  try {
    localStorage.setItem(STORAGE_KEYS.syncStatus, JSON.stringify(status));
  } catch { /* status is best-effort */ }
}

/* ---------- PWA install prompt ---------- */

interface BeforeInstallPromptEvent extends Event {
  prompt: () => Promise<void>;
  userChoice: Promise<{ outcome: "accepted" | "dismissed" }>;
}
let deferredInstall: BeforeInstallPromptEvent | null = null;
const installListeners = new Set<() => void>();

export function canPromptInstall(): boolean { return deferredInstall !== null; }
export function onInstallAvailability(cb: () => void): () => void {
  installListeners.add(cb);
  return () => { installListeners.delete(cb); };
}
export async function promptInstall(): Promise<boolean> {
  if (!deferredInstall) return false;
  const ev = deferredInstall;
  deferredInstall = null;
  installListeners.forEach((cb) => cb());
  await ev.prompt();
  const choice = await ev.userChoice.catch(() => ({ outcome: "dismissed" as const }));
  return choice.outcome === "accepted";
}

/* ---------- PWA shell setup (manifest, theme, service worker) ---------- */

let pwaInstalled = false;
export function installPwaSupport(): void {
  if (pwaInstalled) return;
  pwaInstalled = true;

  window.addEventListener("beforeinstallprompt", (e) => {
    e.preventDefault();
    deferredInstall = e as BeforeInstallPromptEvent;
    installListeners.forEach((cb) => cb());
  });
  window.addEventListener("appinstalled", () => {
    deferredInstall = null;
    installListeners.forEach((cb) => cb());
  });

  // Runtime manifest: the Space bundler has no public/ folder, so the
  // manifest is injected here with the bundled icon URLs. In the APK /
  // standalone copy, public/manifest.webmanifest is the static twin.
  try {
    if (!document.querySelector('link[rel="manifest"]')) {
      const manifest = {
        name: "اپ دیابت کودک",
        short_name: "دیابت کودک",
        description: "ثبت قند، غذا و انسولین با بانک غذای ایرانی و محاسبه شفاف بر اساس دستور پزشک",
        lang: "fa", dir: "rtl",
        start_url: window.location.href.split("#")[0],
        scope: window.location.href.split("#")[0],
        display: "standalone", orientation: "portrait",
        background_color: "#f4f8f6", theme_color: "#0b6e63",
        icons: [
          { src: new URL(icon192Url as string, window.location.href).href, sizes: "192x192", type: "image/png", purpose: "any" },
          { src: new URL(icon512Url as string, window.location.href).href, sizes: "512x512", type: "image/png", purpose: "any" },
          { src: new URL(icon512Url as string, window.location.href).href, sizes: "512x512", type: "image/png", purpose: "maskable" },
        ],
      };
      const blob = new Blob([JSON.stringify(manifest)], { type: "application/manifest+json" });
      const link = document.createElement("link");
      link.rel = "manifest";
      link.href = URL.createObjectURL(blob);
      document.head.appendChild(link);
    }
    if (!document.querySelector('meta[name="theme-color"]')) {
      const meta = document.createElement("meta");
      meta.name = "theme-color";
      meta.content = "#0b6e63";
      document.head.appendChild(meta);
    }
  } catch { /* manifest injection is best-effort; the app works without it */ }

  // Service worker: only where sw.js is served from the app root (the
  // family's own deployment). Inside the Muse Space the worker could not
  // control this page anyway, and inside the APK the files are already
  // local, so registration is skipped in both.
  // Inside the APK the bundled assets are the shell; any service worker
  // or cache left by an older install is removed so it can never serve
  // a stale index pointing at assets that no longer exist (black page).
  if (isNativeShell()) void clearShellCaches();
  try {
    const inSpace = window.location.pathname.includes("/spaces/");
    if ("serviceWorker" in navigator && !inSpace && !isNativeShell()
      && (window.location.protocol === "https:" || window.location.hostname === "localhost")) {
      void navigator.serviceWorker.register("./sw.js").catch(() => undefined);
    }
  } catch { /* offline shell is an enhancement, never a blocker */ }
}

/* ---------- Android back button ---------- */

/** Registers the hardware back button in the Capacitor shell.
 *  Returns a cleanup function. In a browser this is a no-op and the
 *  history/popstate integration in App covers the back gesture. */
export function onNativeBack(handler: () => void): () => void {
  /* A plugin failure must never take the whole app down at boot:
     every shape the bridge may return is accepted ({ remove }
     synchronously from the native bridge, Promise<{ remove }> from
     the @capacitor/core wrapper, a callback-id string, undefined),
     and a synchronous throw is swallowed. Worst case the hardware
     back button keeps its default behavior; the app still opens. */
  let remove: (() => void) | null = null;
  let cancelled = false;
  const adopt = (handle: unknown) => {
    const fn = (handle as { remove?: unknown } | null)?.remove;
    if (typeof fn !== "function") return;
    if (cancelled) { try { (fn as () => void)(); } catch { /* ignore */ } }
    else remove = () => { try { (fn as () => void)(); } catch { /* ignore */ } };
  };
  try {
    const app = capacitor()?.Plugins?.App;
    if (typeof app?.addListener !== "function") return () => undefined;
    const result: unknown = app.addListener("backButton", handler);
    if (result && typeof (result as { then?: unknown }).then === "function") {
      void (result as Promise<unknown>).then(adopt).catch(() => undefined);
    } else {
      adopt(result);
    }
  } catch { /* back button is an enhancement, never a boot blocker */ }
  return () => { cancelled = true; remove?.(); remove = null; };
}

export function exitNativeApp(): void {
  try { capacitor()?.Plugins?.App?.exitApp?.(); } catch { /* browser: nothing */ }
}

/* ---------- local offline mode (APK without a family server) ---------- */

/** True in the APK when no server endpoint is configured: the log lives
 *  on this phone only and is NOT synced with the other parent's phone. */
export function isLocalMode(): boolean {
  return isNativeShell() && !getApiEndpointOverride();
}

/* ---------- native Android alarms (LocalNotifications plugin) ---------- */

export interface NativeAlarmItem {
  id: number; title: string; body: string;
  at: Date; repeatDaily?: boolean;
}

/** Stable native IDs for one-shot check alarms: hash of the alarm id
    into 10000..99999 (daily slots own 1001..1007), with linear probing
    so two alarms never share an ID and no alarm is dropped by a cap.
    Repeats of one alarm occupy consecutive IDs from its base. */
export function nativeCheckAlarmIds(
  alarmIds: string[], repeats: number,
): Map<string, number> {
  const used = new Set<number>();
  const out = new Map<string, number>();
  for (const id of alarmIds) {
    let hash = 0;
    for (let i = 0; i < id.length; i += 1) {
      hash = ((hash * 31) + id.charCodeAt(i)) >>> 0;
    }
    let base = 10000 + (hash % 80000);
    const fits = (b: number) => {
      for (let r = 0; r < repeats; r += 1) if (used.has(b + r)) return false;
      return b + repeats - 1 < 100000;
    };
    while (!fits(base)) base = base + repeats >= 100000 ? 10000 : base + repeats;
    for (let r = 0; r < repeats; r += 1) used.add(base + r);
    out.set(id, base);
  }
  return out;
}

function localNotifications() {
  return capacitor()?.Plugins?.LocalNotifications ?? null;
}

export function hasNativeAlarms(): boolean {
  return isNativeShell() && localNotifications() !== null;
}

export interface NativeAlarmOptions { sound: boolean; vibrate: boolean }

/** Android notification channels are immutable after creation, so each
    sound/vibrate combination gets its own channel; changing the manager
    toggles switches channel instead of silently keeping the old one. */
export function nativeAlarmChannelId(opts: NativeAlarmOptions): string {
  return `diabetes-alarms-${opts.sound ? "s" : "q"}${opts.vibrate ? "v" : "n"}`;
}

async function ensureAlarmChannel(
  plugin: NonNullable<ReturnType<typeof localNotifications>>,
  opts: NativeAlarmOptions,
): Promise<string> {
  const id = nativeAlarmChannelId(opts);
  try {
    await plugin.createChannel?.({
      id, name: "آلارم‌های دیابت کودک",
      description: "یادآوری قند، انسولین پایه و تست دوباره افت",
      importance: 5, visibility: 1, vibration: opts.vibrate,
      ...(opts.sound ? {} : { sound: null }),
    });
  } catch { /* channel exists or unsupported */ }
  return id;
}

/** Current POST_NOTIFICATIONS state without prompting. */
export async function nativeNotificationState(): Promise<string> {
  const plugin = localNotifications();
  if (!plugin) return "unknown";
  try { return (await plugin.checkPermissions()).display; }
  catch { return "unknown"; }
}

/** Immediate native notification (analysis result ready). ID lives
    outside the alarm reconcile range so sync never cancels it. */
export async function notifyNativeNow(
  title: string, body: string, opts: NativeAlarmOptions,
): Promise<boolean> {
  const plugin = localNotifications();
  if (!plugin || !isNativeShell()) return false;
  try {
    if (!(await requestNativeAlarmPermission())) return false;
    const channelId = await ensureAlarmChannel(plugin, opts);
    await plugin.schedule({
      notifications: [{
        id: 900001, title, body, channelId,
        schedule: { at: new Date(Date.now() + 1000), allowWhileIdle: true },
      }],
    });
    return true;
  } catch { return false; }
}

/** One-minute test alarm so the family can prove sound/vibrate with
    the app closed before relying on it. */
export async function scheduleNativeTestAlarm(
  opts: NativeAlarmOptions,
): Promise<boolean> {
  const plugin = localNotifications();
  if (!plugin || !isNativeShell()) return false;
  try {
    if (!(await requestNativeAlarmPermission())) return false;
    const channelId = await ensureAlarmChannel(plugin, opts);
    await plugin.schedule({
      notifications: [{
        id: 900002, title: "آلارم آزمایشی اپ دیابت",
        body: "اگر این را با برنامه بسته دیدی و شنیدی، آلارم‌ها درست تنظیم شده‌اند.",
        channelId,
        schedule: { at: new Date(Date.now() + 60000), allowWhileIdle: true },
      }],
    });
    return true;
  } catch { return false; }
}

/** Ask for POST_NOTIFICATIONS; returns true when granted. */
export async function requestNativeAlarmPermission(): Promise<boolean> {
  const plugin = localNotifications();
  if (!plugin) return false;
  try {
    const current = await plugin.checkPermissions();
    if (current.display === "granted") return true;
    const asked = await plugin.requestPermissions();
    const granted = asked.display === "granted";
    /* D9: tell the app so native alarms reschedule immediately. */
    if (granted) {
      try { window.dispatchEvent(new Event("diabetes-perm-granted")); } catch { /* ignore */ }
    }
    return granted;
  } catch { return false; }
}

/** Exact-alarm state on Android 12+: "granted" | "denied" | "unknown". */
export async function nativeExactAlarmState(): Promise<string> {
  const plugin = localNotifications();
  if (!plugin?.checkExactNotificationSetting) return "unknown";
  try {
    return (await plugin.checkExactNotificationSetting()).exact_alarm;
  } catch { return "unknown"; }
}

/** Open the system exact-alarm settings page for this app. */
export async function openNativeExactAlarmSettings(): Promise<void> {
  try { await localNotifications()?.changeExactNotificationSetting?.(); }
  catch { /* settings page unavailable */ }
}

/**
 * Replace this app's scheduled native alarms with `items`. The plugin
 * persists them across app close and device reboot (boot receiver);
 * exact timing needs the exact-alarm permission, otherwise Android may
 * deliver them inexact. No-ops outside the APK.
 */
let lastNativeAlarmKey = "";
export async function syncNativeAlarms(
  items: NativeAlarmItem[],
  opts: NativeAlarmOptions = { sound: true, vibrate: true },
): Promise<boolean> {
  const plugin = localNotifications();
  if (!plugin || !isNativeShell()) return false;
  const key = JSON.stringify([opts, items.map((i) => [
    i.id, i.title, i.body, i.at.getTime(), i.repeatDaily === true,
  ])]);
  if (key === lastNativeAlarmKey) return true;
  try {
    if (!(await requestNativeAlarmPermission())) return false;
    const channelId = await ensureAlarmChannel(plugin, opts);
    const future = items.filter((i) => i.at.getTime() > Date.now() - 60000);
    /* Schedule the new set FIRST (same IDs replace in place), then
       cancel only stale IDs. Cancelling everything first meant an app
       kill mid-reschedule lost every alarm until the next open. */
    if (future.length > 0) {
      await plugin.schedule({
        notifications: future.map((i) => ({
          id: i.id, title: i.title, body: i.body,
          channelId,
          schedule: {
            at: i.at, allowWhileIdle: true,
            ...(i.repeatDaily ? { repeats: true, every: "day" } : {}),
          },
        })),
      });
    }
    const keep = new Set(future.map((i) => i.id));
    for (let attempt = 0; attempt < 2; attempt += 1) {
      try {
        const pending = await plugin.getPending();
        const stale = pending.notifications.filter(
          (n) => n.id >= 1000 && n.id < 100000 && !keep.has(n.id));
        if (stale.length > 0) await plugin.cancel({ notifications: stale });
        break;
      } catch {
        if (attempt === 1) throw new Error("alarm reconcile failed");
      }
    }
    lastNativeAlarmKey = key;
    return true;
  } catch { return false; }
}
