// Typed RPC client. Types come straight from `server/src/actions.ts` — no
// codegen. `createActionClient` returns a proxy that POSTs `{action, args}`
// to `./actions` and returns the typed response.
//
// `import type { Actions }` is type-only by design: the client bundle never
// pulls in any server runtime (bun:sqlite, file APIs, etc.). With
// `verbatimModuleSyntax: true`, dropping `type` is a compile error.
//
// Shells (see platform.ts):
// - Muse Space: default relative "./actions" endpoint, family session
//   cookies do the authentication. This is the normal path.
// - Android APK / standalone PWA: the manager may set an absolute HTTPS
//   endpoint and an optional bearer token in manager settings; both live
//   only in this phone's localStorage and are applied here, in the one
//   adapter every call passes through. The backend behind that endpoint
//   must implement the same {action, args} protocol and authenticate the
//   family itself — see docs/README-APK-fa.md. No endpoint/token is ever
//   baked into the bundle or the source package.

import type { Actions } from "../../server/src/actions";
import { createActionClient } from "@hatch/space-sdk/client";
import {
  getApiEndpointOverride, isLocalMode, loadApiToken, syncFetch,
  wrapFamilyActionResponse,
} from "./platform";
import { localApi } from "./local-db";

/* The endpoint is read on EVERY call, never captured at module load:
   pairing, disconnecting or revoking in manager settings must take
   effect immediately. Capturing it once created a split-brain after
   pairing (isLocalMode() flipped to server mode while `api` still
   wrote to the local DB and the sync status claimed success). */
type ServerApi = ReturnType<typeof createActionClient<typeof Actions>>;
const serverClients = new Map<string, ServerApi>();
function serverApiFor(endpointOverride: string): ServerApi {
  const cached = serverClients.get(endpointOverride);
  if (cached) return cached;
  const client = createActionClient<typeof Actions>({
    ...(endpointOverride ? { endpoint: endpointOverride } : {}),
    fetch: (async (input: RequestInfo | URL, init?: RequestInit) => {
      const headers = new Headers(init?.headers);
      if (endpointOverride) {
        const token = await loadApiToken();
        if (token) headers.set("authorization", `Bearer ${token}`);
      }
      /* Inside the APK this routes through native HTTP: a WebView fetch
         to the family server dies on the CORS preflight (the server
         answers OPTIONS 501), so sync never reached it. In the Space
         the relative endpoint keeps plain fetch. */
      const res = await syncFetch(String(input), { ...init, headers });
      /* Family server returns the bare action result; the SDK
         unwraps body.data. Without this wrap every call resolved
         to undefined and saved records stranded in the queue
         (1.8.6 field defect). Space endpoint keeps plain shape. */
      return endpointOverride ? wrapFamilyActionResponse(res) : res;
    }) as typeof fetch,
  });
  serverClients.set(endpointOverride, client);
  return client;
}
function currentApi(): ServerApi {
  return (isLocalMode()
    ? localApi
    : serverApiFor(getApiEndpointOverride())) as ServerApi;
}

// Re-exported for convenience so client code can do
//
//     import { api, type ApiResponse } from "./api";
//     type Article = ApiResponse<typeof api, "listArticles">["articles"][number];
//
// They are also available directly from "@hatch/space-sdk/client".
export type { ApiRequest, ApiResponse } from "@hatch/space-sdk/client";

/* APK without a configured family server: local offline mode on this
   phone (local-db.ts), clearly labeled in the UI as not synced. With an
   endpoint configured, the same UI talks to the family server instead.
   The proxy re-resolves the target per call (see above). */
export const api = new Proxy({} as ServerApi, {
  get(_target, prop) {
    const target = currentApi() as unknown as Record<string | symbol, unknown>;
    const value = target[prop];
    return typeof value === "function"
      ? (value as (...args: unknown[]) => unknown).bind(target)
      : value;
  },
});
