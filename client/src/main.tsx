import { spaceQueryClient } from "@hatch/space-sdk/client";
import { QueryClientProvider } from "@tanstack/react-query";
import { Component, StrictMode, type ReactNode } from "react";
import { createRoot } from "react-dom/client";
import { App } from "./App";
import { clearShellCaches } from "./platform";
import "./theme.css";

declare global {
  interface Window {
    __diabetesBootOk?: boolean;
    __diabetesBootError?: (msg: string) => void;
  }
}

/** Last-resort boundary: a render crash shows a bright Persian error
 *  with retry / safe-cache-clear instead of a blank black page. The
 *  log in localStorage is never touched by either button. */
class BootErrorBoundary extends Component<
  { children: ReactNode },
  { error: string | null }
> {
  override state = { error: null as string | null };
  static getDerivedStateFromError(error: unknown) {
    return {
      error: error instanceof Error ? error.message : "خطای نامشخص برنامه",
    };
  }
  override componentDidCatch() {
    window.__diabetesBootOk = true; // boundary UI is up; stop boot timer
  }
  override render() {
    if (!this.state.error) return this.props.children;
    return (
      <div
        dir="rtl"
        style={{
          minHeight: "100dvh", background: "#f4f8f6", color: "#17211e",
          display: "flex", alignItems: "center", justifyContent: "center",
          padding: 24, boxSizing: "border-box",
          fontFamily: "Tahoma, system-ui, sans-serif",
        }}
      >
        <div
          style={{
            maxWidth: 420, width: "100%", background: "#ffffff",
            border: "2px solid #b91c1c", borderRadius: 18, padding: 20,
          }}
        >
          <p style={{ fontSize: 22, fontWeight: "bold", color: "#b91c1c", margin: "0 0 10px" }}>
            برنامه باز نشد
          </p>
          <p style={{ fontSize: 17, lineHeight: 1.9, margin: "0 0 8px" }}>
            دفتر و ثبت‌های روی این گوشی پاک نشده‌اند. اول «دوباره تلاش کن» را بزن.
            اگر باز هم نشد، «پاک‌کردن کش امن» را بزن؛ این دکمه فقط فایل‌های موقت
            برنامه را پاک می‌کند و دفتر قند را دست نمی‌زند.
          </p>
          <p dir="ltr" style={{ fontSize: 13, color: "#42544a", wordBreak: "break-word", margin: "0 0 14px" }}>
            {this.state.error.slice(0, 300)}
          </p>
          <button
            type="button"
            onClick={() => window.location.reload()}
            style={{
              display: "block", width: "100%", minHeight: 56, fontSize: 19,
              fontWeight: "bold", background: "#0b6e63", color: "#ffffff",
              border: 0, borderRadius: 14, margin: "0 0 10px", cursor: "pointer",
            }}
          >
            دوباره تلاش کن
          </button>
          <button
            type="button"
            onClick={() => {
              void clearShellCaches().then(() => window.location.reload());
            }}
            style={{
              display: "block", width: "100%", minHeight: 56, fontSize: 19,
              fontWeight: "bold", background: "#e9f2ee", color: "#17211e",
              border: "2px solid #0b6e63", borderRadius: 14, cursor: "pointer",
            }}
          >
            پاک‌کردن کش امن (بدون حذف دفتر)
          </button>
        </div>
      </div>
    );
  }
}

/* Global native-selection guard: cancel selectstart/contextmenu on
 * every editable element (numeric, settings, time/date, text,
 * textarea) before Android can open its Cut/Copy/Translate toolbar
 * and white overlay. Capture phase, so no field can opt out. The
 * native Activity refuses the action mode as the second layer. */
for (const type of ["selectstart", "contextmenu"] as const) {
  document.addEventListener(type, (e) => {
    const t = e.target as HTMLElement | null;
    if (t?.closest?.("input, textarea, select, [contenteditable='true']")) {
      e.preventDefault();
    }
  }, true);
}

const rootEl = document.querySelector<HTMLElement>("[data-generated-space-root]");
if (!rootEl) {
  window.__diabetesBootError?.("missing generated space root element");
  throw new Error("missing generated space root element");
}

// If you edit this file: keep `<QueryClientProvider client={spaceQueryClient}>`
// wrapping the app (every space shares the SDK's QueryClient), and keep
// BOTH the `hatch-space-root` class AND the `data-hatch-space-root`
// attribute on the outer div. The SDK styles select on
// `.hatch-space-root[data-hatch-space-root]` to apply mobile safe-area
// insets (notches, gesture bars, etc.), correct viewport sizing, and the
// hosting header/chrome offsets — dropping either breaks layout silently.
createRoot(rootEl).render(
  <StrictMode>
    <QueryClientProvider client={spaceQueryClient}>
      <div className="hatch-space-root" data-hatch-space-root>
        <BootErrorBoundary>
          <App />
        </BootErrorBoundary>
      </div>
    </QueryClientProvider>
  </StrictMode>,
);
// First render scheduled: the boot shell is being replaced. If React
// crashes during render, the boundary above shows the error panel.
window.__diabetesBootOk = true;
