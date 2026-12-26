import { describe, expect, test } from "bun:test";

/* Fake browser storage before importing platform (it migrates keys and
   reads endpoint/token at module load). */
const store = new Map<string, string>();
(globalThis as Record<string, unknown>).localStorage = {
  getItem: (k: string) => store.get(k) ?? null,
  setItem: (k: string, v: string) => { store.set(k, v); },
  removeItem: (k: string) => { store.delete(k); },
  key: (i: number) => [...store.keys()][i] ?? null,
  get length() { return store.size; },
};
(globalThis as Record<string, unknown>).sessionStorage =
  (globalThis as Record<string, unknown>).localStorage;
(globalThis as Record<string, unknown>).window = globalThis;

const platform = await import("./platform");

describe("sync pairing protocol", () => {
  test("pair URL derives from the actions endpoint", () => {
    expect(platform.pairUrlFor("https://sync.family.test/actions"))
      .toBe("https://sync.family.test/pair");
    expect(platform.pairUrlFor("https://sync.family.test/api/actions/"))
      .toBe("https://sync.family.test/api/pair");
    expect(platform.pairUrlFor("https://sync.family.test"))
      .toBe("https://sync.family.test/pair");
    expect(platform.pairUrlFor("not a url")).toBeNull();
  });

  test("endpoint must be HTTPS outside a dev browser", () => {
    expect(platform.apiEndpointError("https://sync.family.test/actions"))
      .toBeNull();
    expect(platform.apiEndpointError("http://sync.family.test/actions"))
      .not.toBeNull();
    expect(platform.apiEndpointError("")).toBeNull();
  });

  test("pairing success stores token, never the one-time code", async () => {
    const calls: { url: string; body: string }[] = [];
    (globalThis as Record<string, unknown>).fetch = async (
      url: string, init: { body: string },
    ) => {
      calls.push({ url, body: init.body });
      return {
        ok: true, status: 200,
        json: async () => ({ token: "device-token-123456", deviceId: "d1" }),
      };
    };
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "ONE-TIME-CODE", "گوشی مادر");
    expect(res.ok).toBe(true);
    expect(calls[0]?.url).toBe("https://sync.family.test/pair");
    expect(JSON.parse(calls[0]!.body)).toEqual(
      { code: "ONE-TIME-CODE", deviceName: "گوشی مادر" });
    const stored = [...store.values()].join(" ");
    expect(stored).toContain("device-token-123456");
    expect(stored).not.toContain("ONE-TIME-CODE");
  });

  test("pairing failure is plain Persian and local work continues", async () => {
    (globalThis as Record<string, unknown>).fetch = async () => ({
      ok: false, status: 401, json: async () => ({}),
    });
    const bad = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "WRONG-CODE", "گوشی");
    expect(bad.ok).toBe(false);
    expect(bad.message).toContain("کد جفت‌سازی درست نیست");
    (globalThis as Record<string, unknown>).fetch = async () => {
      throw new Error("offline");
    };
    const down = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "SOME-CODE", "گوشی");
    expect(down.ok).toBe(false);
    expect(down.message).toContain("ثبت و محاسبه روی گوشی ادامه دارد");
  });

  test("sync status round-trips and survives corrupt storage", () => {
    platform.saveSyncStatus({
      lastSyncAt: "2026-12-25T18:00:00.000Z", lastErrorFa: null,
    });
    expect(platform.loadSyncStatus().lastSyncAt)
      .toBe("2026-12-25T18:00:00.000Z");
    store.set("diabetes-app-sync-status", "{broken");
    expect(platform.loadSyncStatus()).toEqual(
      { lastSyncAt: null, lastErrorFa: null });
  });
});

describe("native back button (boot must never crash on a plugin)", () => {
  const setCapacitor = (app: unknown) => {
    (globalThis as Record<string, unknown>).Capacitor = {
      isNativePlatform: () => true,
      Plugins: { App: app },
    };
  };
  const clearCapacitor = () => {
    delete (globalThis as Record<string, unknown>).Capacitor;
  };

  test("raw native bridge shape: addListener returns { remove }, not a Promise", () => {
    /* Regression: APK 1.4.0 on the family phone died at boot with
       "t.addListener(...).then is not a function" because the raw
       Capacitor bridge returns the handle synchronously. */
    let removed = 0;
    let registered: (() => void) | null = null;
    setCapacitor({
      addListener: (_event: string, cb: () => void) => {
        registered = cb;
        return { remove: () => { removed += 1; } };
      },
    });
    let back = 0;
    const cleanup = platform.onNativeBack(() => { back += 1; });
    expect(registered).not.toBeNull();
    registered!();
    expect(back).toBe(1);
    cleanup();
    expect(removed).toBe(1);
    clearCapacitor();
  });

  test("@capacitor/core wrapper shape: addListener returns a Promise", async () => {
    let removed = 0;
    setCapacitor({
      addListener: async () => ({ remove: () => { removed += 1; } }),
    });
    const cleanup = platform.onNativeBack(() => undefined);
    await Promise.resolve();
    await Promise.resolve();
    cleanup();
    expect(removed).toBe(1);
    clearCapacitor();
  });

  test("callback-id string / undefined returns do not throw", () => {
    setCapacitor({ addListener: () => "callback-42" });
    expect(() => platform.onNativeBack(() => undefined)()).not.toThrow();
    setCapacitor({ addListener: () => undefined });
    expect(() => platform.onNativeBack(() => undefined)()).not.toThrow();
    clearCapacitor();
  });

  test("a throwing plugin does not throw out of onNativeBack", () => {
    setCapacitor({
      addListener: () => { throw new Error("plugin exploded"); },
    });
    expect(() => platform.onNativeBack(() => undefined)()).not.toThrow();
    clearCapacitor();
  });

  test("no Capacitor at all (browser) is a no-op", () => {
    clearCapacitor();
    expect(() => platform.onNativeBack(() => undefined)()).not.toThrow();
  });
});

describe("disconnect and revoke", () => {
  test("default endpoint is prefilled; disconnect clears local config", () => {
    expect(platform.DEFAULT_SYNC_ENDPOINT).toContain("/actions");
    platform.saveApiConfig(platform.DEFAULT_SYNC_ENDPOINT, "device-token-123456");
    platform.disconnectSync();
    expect(platform.getApiEndpointOverride()).toBe("");
    expect(platform.loadSyncStatus()).toEqual(
      { lastSyncAt: null, lastErrorFa: null });
  });

  test("revoke calls the server and clears local connection", async () => {
    platform.saveApiConfig("https://sync.family.test/actions", "device-token-123456");
    const calls: { url: string; auth: string }[] = [];
    (globalThis as Record<string, unknown>).fetch = async (
      url: string, init: { headers: Record<string, string> },
    ) => {
      calls.push({ url, auth: init.headers.authorization ?? "" });
      return { ok: true, status: 200, json: async () => ({}) };
    };
    const res = await platform.revokeSyncDevice();
    expect(res.ok).toBe(true);
    expect(calls[0]?.url).toBe("https://sync.family.test/revoke");
    expect(calls[0]?.auth).toBe("Bearer device-token-123456");
    expect(platform.getApiEndpointOverride()).toBe("");
  });

  test("revoke with server down says the token may still be valid", async () => {
    platform.saveApiConfig("https://sync.family.test/actions", "device-token-123456");
    (globalThis as Record<string, unknown>).fetch = async () => {
      throw new Error("offline");
    };
    const res = await platform.revokeSyncDevice();
    expect(res.ok).toBe(false);
    expect(res.message).toContain("ممکن است هنوز روی سرور معتبر باشد");
    expect(platform.getApiEndpointOverride()).toBe("");
  });
});

describe("native HTTP sync transport (CORS preflight regression)", () => {
  const setNativeHttp = (request: unknown) => {
    (globalThis as Record<string, unknown>).Capacitor = {
      isNativePlatform: () => true,
      Plugins: { CapacitorHttp: { request } },
    };
  };
  const clearCapacitor = () => {
    delete (globalThis as Record<string, unknown>).Capacitor;
  };

  test("pairing inside the APK uses native HTTP, not WebView fetch", async () => {
    /* Regression: 1.7.0 on the family phone — WebView fetch died on
       the CORS preflight (server answers OPTIONS 501) and the pair
       request never reached the server. */
    let webFetchUsed = false;
    (globalThis as Record<string, unknown>).fetch = async () => {
      webFetchUsed = true;
      throw new Error("CORS blocked");
    };
    const calls: { url: string; method: string; data?: unknown }[] = [];
    setNativeHttp(async (opts: { url: string; method: string; data?: unknown }) => {
      calls.push(opts);
      return {
        status: 200, headers: { "content-type": "application/json" },
        url: opts.url,
        data: JSON.stringify({ token: "device-token-abcdef", deviceId: "d2" }),
      };
    });
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "ONE-TIME-CODE", "گوشی پدر");
    expect(res.ok).toBe(true);
    expect(webFetchUsed).toBe(false);
    expect(calls[0]?.url).toBe("https://sync.family.test/pair");
    expect(calls[0]?.method).toBe("POST");
    expect(calls[0]!.data).toEqual(
      { code: "ONE-TIME-CODE", deviceName: "گوشی پدر" });
    clearCapacitor();
  });

  test("invalid code over native HTTP gives the exact code error", async () => {
    setNativeHttp(async (opts: { url: string }) => ({
      status: 401, headers: { "content-type": "application/json" },
      url: opts.url, data: { ok: false, message: "unauthorized" },
    }));
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "WRONG-CODE", "گوشی");
    expect(res.ok).toBe(false);
    expect(res.message).toContain("کد جفت‌سازی درست نیست");
    expect(res.message).not.toContain("وصل نشد");
    clearCapacitor();
  });

  test("syncFetch carries Authorization natively for /actions", async () => {
    const seen: { headers: Record<string, string> }[] = [];
    setNativeHttp(async (opts: { url: string; headers: Record<string, string> }) => {
      seen.push(opts);
      return {
        status: 200, headers: { "content-type": "application/json" },
        url: opts.url, data: { ok: true },
      };
    });
    const res = await platform.syncFetch("https://sync.family.test/actions", {
      method: "POST",
      headers: {
        "content-type": "application/json",
        authorization: "Bearer device-token-abcdef",
      },
      body: JSON.stringify({ action: "getState", args: {} }),
    });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ ok: true });
    expect(seen[0]?.headers.authorization).toBe("Bearer device-token-abcdef");
    clearCapacitor();
  });

  test("alternate port: 8445 filtered networks fall back to 2096", async () => {
    expect(platform.alternateSyncUrl("https://sync.family.test:8445/actions"))
      .toBe("https://sync.family.test:2096/actions");
    expect(platform.alternateSyncUrl("https://sync.family.test:2096/pair"))
      .toBe("https://sync.family.test:8445/pair");
    expect(platform.alternateSyncUrl("https://sync.family.test/actions"))
      .toBeNull();
    const urls: string[] = [];
    setNativeHttp(async (opts: { url: string }) => {
      urls.push(opts.url);
      if (opts.url.includes(":8445")) throw new Error("ConnectException");
      return { status: 200, headers: {}, url: opts.url, data: { ok: true } };
    });
    const res = await platform.syncFetch(
      "https://sync.family.test:8445/actions", { method: "POST", body: "{}" });
    expect(res.status).toBe(200);
    expect(urls).toEqual([
      "https://sync.family.test:8445/actions",
      "https://sync.family.test:2096/actions",
    ]);
    clearCapacitor();
  });

  test("HTTP and network failures are told apart, plainly", () => {
    expect(platform.syncHttpErrorMessage(401, "pair"))
      .toContain("کد جفت‌سازی درست نیست");
    expect(platform.syncHttpErrorMessage(500, "pair")).toContain("خود سرور خطا داد");
    expect(platform.syncHttpErrorMessage(404, "sync")).toContain("این نشانی روی سرور نیست");
    expect(platform.syncHttpErrorMessage(429, "pair")).toContain("چند دقیقه صبر کن");
    expect(platform.syncNetworkErrorMessage(new Error("SocketTimeoutException")))
      .toContain("جواب نداد");
    expect(platform.syncNetworkErrorMessage(new Error("SSLHandshakeException")))
      .toContain("گواهی سرور");
    expect(platform.syncNetworkErrorMessage(new Error("UnknownHostException")))
      .toContain("نام سرور پیدا نشد");
    expect(platform.syncNetworkErrorMessage(new Error("offline")))
      .toContain("به سرور وصل نشد");
  });

  test("placeholder endpoint is named, not a network failure", async () => {
    expect(platform.apiEndpointError("https://sync.example.com/actions"))
      .toContain("آدرس نمونه");
    const res = await platform.pairWithSyncServer(
      "https://sync.example.com/actions", "ONE-TIME-CODE", "گوشی");
    expect(res.ok).toBe(false);
    expect(res.message).toContain("آدرس نمونه");
  });

  test("native plugin rejection falls back to fetch once", async () => {
    setNativeHttp(async () => { throw new Error("plugin bridge fault"); });
    (globalThis as Record<string, unknown>).fetch = async () => ({
      ok: true, status: 200,
      headers: new Headers({ "content-type": "application/json" }),
      text: async () => JSON.stringify({ token: "device-token-fallback" }),
      json: async () => ({ token: "device-token-fallback" }),
    });
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "ONE-TIME-CODE", "گوشی");
    expect(res.ok).toBe(true);
    clearCapacitor();
  });

  test("unknown network failure keeps sanitized native detail", () => {
    const msg = platform.syncNetworkErrorMessage(
      new Error("ConnectException: failed to connect to host/1.2.3.4:8445"));
    expect(msg).toContain("ConnectException");
  });
});

describe("boot recovery (1.8.0 false-offline dead-end)", () => {
  test("endpoint without token recovers to full local mode", () => {
    expect(platform.bootRecoveryMode({ native: true, endpoint: "https://x/actions", hasToken: false, hasCache: false })).toBe("unpaired-local");
    expect(platform.bootRecoveryMode({ native: true, endpoint: "https://x/actions", hasToken: false, hasCache: true })).toBe("unpaired-local");
  });
  test("paired phone, server down, no cache opens local log", () => {
    expect(platform.bootRecoveryMode({ native: true, endpoint: "https://x/actions", hasToken: true, hasCache: false })).toBe("paired-local-fallback");
    expect(platform.bootRecoveryMode({ native: true, endpoint: "", hasToken: false, hasCache: false })).toBe("paired-local-fallback");
  });
  test("cached family state is never hidden by empty local log", () => {
    expect(platform.bootRecoveryMode({ native: true, endpoint: "https://x/actions", hasToken: true, hasCache: true })).toBe("none");
  });
  test("web/Space shell keeps its own error page", () => {
    expect(platform.bootRecoveryMode({ native: false, endpoint: "https://x/actions", hasToken: false, hasCache: false })).toBe("none");
  });
});
describe("boot recovery re-pair", () => {
  test("previously synced phone with unreadable token keeps endpoint", () => {
    expect(platform.bootRecoveryMode({ native: true, endpoint: "https://x/actions", hasToken: false, hasCache: false, wasPaired: true })).toBe("re-pair");
  });
});

describe("raw bridge without nativePromise (1.8.5 field defect)", () => {
  /* Regression: 1.8.5 on the family phone — assets/native-bridge.js
     was missing from the APK, so the injected Plugins.* proxies
     (`return w.Capacitor.nativePromise(...)`) threw
     "w.Capacitor.nativePromise is not a function" and pairing died.
     This simulates exactly that shell: Capacitor + generated-style
     proxies + androidBridge.postMessage, NO nativePromise /
     nativeCallback / fromNative / addListener. */
  const installRawBridge = (
    handler: (call: { pluginId: string; methodName: string;
      options: Record<string, unknown> }) =>
      { success: boolean; data?: unknown; error?: unknown; save?: boolean },
  ) => {
    const sent: { callbackId: string; pluginId: string;
      methodName: string; options: Record<string, unknown> }[] = [];
    const g = globalThis as Record<string, unknown>;
    const cap: Record<string, unknown> = {};
    // Generated proxy bodies, verbatim shape from the dex.
    const proxy = (plugin: string, method: string) =>
      (options: unknown) => (cap.nativePromise as (
        p: string, m: string, o: unknown) => Promise<unknown>)(
        plugin, method, options);
    cap.Plugins = {
      CapacitorHttp: { request: proxy("CapacitorHttp", "request") },
      SecureToken: {
        get: proxy("SecureToken", "get"),
        set: proxy("SecureToken", "set"),
        remove: proxy("SecureToken", "remove"),
      },
      LocalNotifications: {
        checkPermissions: proxy("LocalNotifications", "checkPermissions"),
        requestPermissions: proxy("LocalNotifications", "requestPermissions"),
        schedule: proxy("LocalNotifications", "schedule"),
        cancel: proxy("LocalNotifications", "cancel"),
        getPending: proxy("LocalNotifications", "getPending"),
        createChannel: proxy("LocalNotifications", "createChannel"),
      },
      App: {
        addListener: (event: string, cb: () => void) =>
          (cap.addListener as (p: string, e: string, c: () => void) =>
            unknown)("App", event, cb),
        exitApp: proxy("App", "exitApp"),
      },
    };
    g.Capacitor = cap;
    g.androidBridge = {
      postMessage: (msg: string) => {
        const call = JSON.parse(msg);
        sent.push(call);
        const result = handler(call);
        queueMicrotask(() => {
          (cap.fromNative as (r: unknown) => void)({
            callbackId: call.callbackId, pluginId: call.pluginId,
            methodName: call.methodName, ...result,
          });
        });
      },
    };
    return { cap, sent };
  };
  const clearRawBridge = () => {
    const g = globalThis as Record<string, unknown>;
    delete g.Capacitor;
    delete g.androidBridge;
  };

  test("pairing works through the shim: CapacitorHttp + SecureToken", async () => {
    let storedToken = "";
    const { sent } = installRawBridge((call) => {
      if (call.pluginId === "CapacitorHttp") {
        return { success: true, data: {
          status: 200, headers: {}, url: call.options.url,
          data: JSON.stringify({ token: "device-token-shim-1" }),
        } };
      }
      if (call.pluginId === "SecureToken" && call.methodName === "set") {
        storedToken = String(call.options.token);
        return { success: true, data: {} };
      }
      if (call.pluginId === "SecureToken" && call.methodName === "get") {
        return { success: true, data: { token: storedToken } };
      }
      return { success: false, error: { message: "unimplemented" } };
    });
    (globalThis as Record<string, unknown>).fetch = async () => {
      throw new Error("WebView fetch must not be used");
    };
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "ONE-TIME-CODE", "گوشی پدر");
    expect(res.ok).toBe(true);
    expect(sent.map((c) => `${c.pluginId}.${c.methodName}`))
      .toContain("CapacitorHttp.request");
    expect(storedToken).toBe("device-token-shim-1");
    clearRawBridge();
  });

  test("wrong code through the shim gives the exact code error", async () => {
    installRawBridge((call) => call.pluginId === "CapacitorHttp"
      ? { success: true, data: { status: 401, headers: {},
          url: call.options.url, data: { ok: false } } }
      : { success: true, data: { token: "" } });
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "WRONG-CODE", "گوشی");
    expect(res.ok).toBe(false);
    expect(res.message).toContain("کد جفت‌سازی درست نیست");
    expect(res.message).not.toContain("nativePromise");
    clearRawBridge();
  });

  test("native alarms schedule through the shim", async () => {
    const { sent } = installRawBridge((call) => {
      if (call.methodName === "checkPermissions"
        || call.methodName === "requestPermissions") {
        return { success: true, data: { display: "granted" } };
      }
      if (call.methodName === "getPending") {
        return { success: true, data: { notifications: [] } };
      }
      return { success: true, data: {} };
    });
    const ok = await platform.syncNativeAlarms([{
      id: 1001, title: "قند", body: "تست",
      at: new Date(Date.now() + 3600_000),
    }]);
    expect(ok).toBe(true);
    expect(sent.map((c) => c.methodName)).toContain("schedule");
    clearRawBridge();
  });

  test("sound/vibrate toggles pick distinct channels; analysis notify id is outside alarm reconcile range", async () => {
    expect(platform.nativeAlarmChannelId({ sound: true, vibrate: true }))
      .toBe("diabetes-alarms-sv");
    expect(platform.nativeAlarmChannelId({ sound: false, vibrate: true }))
      .toBe("diabetes-alarms-qv");
    expect(platform.nativeAlarmChannelId({ sound: true, vibrate: false }))
      .toBe("diabetes-alarms-sn");
    const { sent } = installRawBridge((call) => {
      if (call.methodName === "checkPermissions"
        || call.methodName === "requestPermissions") {
        return { success: true, data: { display: "granted" } };
      }
      return { success: true, data: {} };
    });
    const ok = await platform.notifyNativeNow("نتیجه تحلیل", "آماده شد",
      { sound: false, vibrate: true });
    expect(ok).toBe(true);
    const sched = sent.find((c) => c.methodName === "schedule");
    const notif = (sched?.options as { notifications: { id: number; channelId: string }[] })
      .notifications[0]!;
    expect(notif.id).toBeGreaterThanOrEqual(100000);
    expect(notif.channelId).toBe("diabetes-alarms-qv");
    const chan = sent.find((c) => c.methodName === "createChannel");
    expect((chan?.options as { vibration: boolean }).vibration).toBe(true);
    clearRawBridge();
  });

  test("App backButton listener registers and removes via shim", async () => {
    const { cap, sent } = installRawBridge(() =>
      ({ success: true, data: {}, save: true }));
    let pressed = 0;
    const cleanup = platform.onNativeBack(() => { pressed += 1; });
    expect(sent[0]?.pluginId).toBe("App");
    expect(sent[0]?.methodName).toBe("addListener");
    expect(sent[0]?.options).toEqual({ eventName: "backButton" });
    // Native delivers the event on the saved callback.
    (cap.fromNative as (r: unknown) => void)({
      callbackId: sent[0]!.callbackId, pluginId: "App",
      methodName: "addListener", success: true, data: {}, save: true,
    });
    expect(pressed).toBe(1);
    cleanup();
    expect(sent.map((c) => c.methodName)).toContain("removeListener");
    clearRawBridge();
  });

  test("healthy bridge is never touched by the shim", () => {
    const nativePromise = async () => ({});
    const cap: Record<string, unknown> = { nativePromise, Plugins: {} };
    (globalThis as Record<string, unknown>).androidBridge = {
      postMessage: () => undefined,
    };
    expect(platform.ensureNativeBridge(cap)).toBe(false);
    expect(cap.nativePromise).toBe(nativePromise);
    clearRawBridge();
  });

  test("no androidBridge (browser) installs nothing", () => {
    const cap: Record<string, unknown> = { Plugins: {} };
    expect(platform.ensureNativeBridge(cap)).toBe(false);
    expect(cap.nativePromise).toBeUndefined();
  });
});

describe("raw bridge native error path", () => {
  test("success:false from native rejects the plugin promise", async () => {
    const g = globalThis as Record<string, unknown>;
    const cap: Record<string, unknown> = {};
    cap.Plugins = {
      CapacitorHttp: {
        request: (o: unknown) => (cap.nativePromise as (
          p: string, m: string, x: unknown) => Promise<unknown>)(
          "CapacitorHttp", "request", o),
      },
    };
    g.Capacitor = cap;
    g.androidBridge = {
      postMessage: (msg: string) => {
        const call = JSON.parse(msg);
        queueMicrotask(() => {
          (cap.fromNative as (r: unknown) => void)({
            callbackId: call.callbackId, pluginId: call.pluginId,
            methodName: call.methodName, success: false,
            error: { message: "SocketTimeoutException", code: "TIMEOUT" },
            save: false,
          });
        });
      },
    };
    const res = await platform.pairWithSyncServer(
      "https://sync.family.test/actions", "SOME-CODE", "گوشی");
    expect(res.ok).toBe(false);
    expect(res.message).toContain("جواب نداد");
    delete g.Capacitor;
    delete g.androidBridge;
  });
});

describe("family-server response wrap (1.8.6 queue defect)", () => {
  test("bare action result is wrapped in {data} for the SDK", async () => {
    const res = new Response(
      JSON.stringify({ ok: true, id: 3, message: "ثبت شد." }),
      { status: 200, headers: { "content-type": "application/json" } });
    const wrapped = await platform.wrapFamilyActionResponse(res);
    expect(await wrapped.json()).toEqual({
      data: { ok: true, id: 3, message: "ثبت شد." },
    });
  });
  test("bare getState object is wrapped; business refusal too", async () => {
    const st = new Response(JSON.stringify({ settings: {}, entries: [] }),
      { status: 200 });
    expect((await (await platform.wrapFamilyActionResponse(st)).json()).data)
      .toEqual({ settings: {}, entries: [] });
    const no = new Response(
      JSON.stringify({ ok: false, message: "رد شد." }), { status: 200 });
    expect((await (await platform.wrapFamilyActionResponse(no)).json()).data)
      .toEqual({ ok: false, message: "رد شد." });
  });
  test("already-wrapped, error-status and non-JSON pass through", async () => {
    const ok = new Response(JSON.stringify({ data: { ok: true } }),
      { status: 200 });
    /* Family server never sends an envelope: even a data field wraps. */
    expect(await (await platform.wrapFamilyActionResponse(ok)).json())
      .toEqual({ data: { data: { ok: true } } });
    const unauth = new Response(
      JSON.stringify({ ok: false, message: "unauthorized" }),
      { status: 401 });
    const passed = await platform.wrapFamilyActionResponse(unauth);
    expect(passed.status).toBe(401);
    expect(await passed.json()).toEqual(
      { ok: false, message: "unauthorized" });
    const plain = new Response("hello", { status: 200 });
    expect(await (await platform.wrapFamilyActionResponse(plain)).text())
      .toBe("hello");
  });
});

describe("sync error classification", () => {
  test("server-answered errors are precise, never «اینترنت نیست»", () => {
    const e = Object.assign(new Error("action addEntry failed"), { status: 500 });
    const cls = platform.classifySyncError(e);
    expect(cls.kind).toBe("server");
    expect(cls.status).toBe(500);
    expect(cls.messageFa).toContain("خود سرور خطا داد");
    expect(cls.messageFa).not.toContain("اینترنت نیست");
    const auth = platform.classifySyncError(
      Object.assign(new Error("failed"), { status: 401 }));
    expect(auth.kind).toBe("server");
    expect(auth.messageFa).toContain("قبول نکرد");
  });
  test("status embedded in SDK message is recovered", () => {
    const cls = platform.classifySyncError(
      new Error("action addEntry failed: 400 {\"ok\":false}"));
    expect(cls.kind).toBe("server");
    expect(cls.status).toBe(400);
  });
  test("plain network failure stays network", () => {
    const cls = platform.classifySyncError(new Error("Failed to fetch"));
    expect(cls.kind).toBe("network");
    expect(cls.messageFa).toContain("وصل نشد");
  });
});

describe("wrap envelope edge shapes", () => {
  test("bare result carrying an error field still wraps", async () => {
    const res = new Response(
      JSON.stringify({ ok: false, error: "رد شد.", message: "رد شد." }),
      { status: 200 });
    expect((await (await platform.wrapFamilyActionResponse(res)).json()).data)
      .toEqual({ ok: false, error: "رد شد.", message: "رد شد." });
  });
});
