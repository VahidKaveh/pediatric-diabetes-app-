/* Manager PIN unlock for settings: every tap must end in a visible
 * outcome. In paired mode verifyPin goes to the family server; when
 * the server is unreachable (filtered port, VPN off) the request can
 * hang silently and the «باز کن» button looked dead on the real phone
 * (2026-12-26). The caller shows a busy state, this helper races the
 * verification against a timeout, and the result is always one of:
 * unlocked / wrong PIN / server did not answer / empty PIN.
 * A late answer after the timeout never unlocks: the race has
 * already settled as unreachable. Nothing here unlocks without a
 * verified PIN; local mode verifies on this phone through the same
 * call. */

export const PIN_UNLOCK_TIMEOUT_MS = 8000;

export const PIN_UNREACHABLE_FA =
  "سرور جواب نداد؛ رمز روی این گوشی بررسی نشد. اینترنت/VPN را بررسی کن و دوباره بزن.";

export type PinUnlockOutcome =
  | { kind: "unlocked" }
  | { kind: "wrong"; messageFa: string }
  | { kind: "unreachable"; messageFa: string }
  | { kind: "empty"; messageFa: string };

export async function verifyPinWithTimeout(
  pin: string,
  verify: (pin: string) => Promise<{ ok: boolean; message?: string }>,
  timeoutMs: number = PIN_UNLOCK_TIMEOUT_MS,
): Promise<PinUnlockOutcome> {
  const trimmed = pin.trim();
  if (!trimmed) {
    return { kind: "empty", messageFa: "اول رمز مدیر را بنویس." };
  }
  let timer: ReturnType<typeof setTimeout> | undefined;
  const timeout = new Promise<"timeout">((resolve) => {
    timer = setTimeout(() => resolve("timeout"), timeoutMs);
  });
  try {
    const res = await Promise.race([verify(trimmed), timeout]);
    if (res === "timeout") {
      return { kind: "unreachable", messageFa: PIN_UNREACHABLE_FA };
    }
    if (res.ok) return { kind: "unlocked" };
    /* Wrong PIN and lockout both come back as a clear server/local
       message; never replace a lockout explanation with a bare
       «wrong». */
    return {
      kind: "wrong",
      messageFa: res.message?.trim() || "رمز درست نیست.",
    };
  } catch {
    return { kind: "unreachable", messageFa: PIN_UNREACHABLE_FA };
  } finally {
    if (timer !== undefined) clearTimeout(timer);
  }
}
