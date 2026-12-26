/* One source of truth for the doctor's night check.
 *
 * Defect fixed (2026-12-26): «چک شب» was three unrelated ticks —
 * nightCheckEnabled (doctor plan), reminders.night and
 * alarms.night.enabled — plus two separate times. Turning any one on
 * left the others off, so the night section said «روشن نیست» while an
 * alarm was set, or said «فعال» while no alarm would ever ring.
 *
 * Rule now: the doctor-plan toggle drives everything. On = reminder
 * on + alarm on at nightCheckTime. Off = reminder off + alarm off
 * (the app never invents a night plan). Stored inconsistent combos
 * are migrated to the doctor toggle on load; saving an inconsistent
 * combo is a validation error. */

export interface NightSettingsLike {
  nightCheckEnabled?: unknown;
  nightCheckTime?: unknown;
  reminders?: { night?: unknown } & Record<string, unknown>;
  alarms?: {
    night?: { enabled?: unknown; time?: unknown };
  } & Record<string, unknown>;
}

const TIME_RE = /^([01]\d|2[0-3]):[0-5]\d$/;

export function nightTimeOf(s: NightSettingsLike): string {
  return typeof s.nightCheckTime === "string" && TIME_RE.test(s.nightCheckTime)
    ? s.nightCheckTime : "03:00";
}

/** True when the three ticks / two times disagree with each other. */
export function nightSettingsInconsistent(s: NightSettingsLike): boolean {
  const enabled = s.nightCheckEnabled === true;
  const reminder = s.reminders?.night === true;
  const alarm = s.alarms?.night?.enabled === true;
  const alarmTime = typeof s.alarms?.night?.time === "string"
    ? s.alarms.night.time : null;
  if (reminder !== enabled || alarm !== enabled) return true;
  if (enabled && (alarmTime === null || alarmTime !== nightTimeOf(s))) return true;
  return false;
}

/** Migrate any stored combo to the doctor toggle (the only truth). */
export function syncNightSettings<T extends Record<string, unknown>>(s: T): T {
  const like = s as NightSettingsLike;
  const enabled = like.nightCheckEnabled === true;
  const time = nightTimeOf(like);
  const reminders = (like.reminders && typeof like.reminders === "object")
    ? like.reminders : {};
  const alarms = (like.alarms && typeof like.alarms === "object")
    ? like.alarms : {};
  const alarmNight = (alarms.night && typeof alarms.night === "object")
    ? alarms.night : {};
  return {
    ...s,
    nightCheckEnabled: enabled,
    nightCheckTime: time,
    reminders: { ...reminders, night: enabled },
    alarms: { ...alarms, night: { ...alarmNight, enabled, time } },
  };
}

/** Apply the one doctor toggle in the settings form. */
export function withNightCheck<T extends Record<string, unknown>>(
  s: T, enabled: boolean,
): T {
  return syncNightSettings({ ...s, nightCheckEnabled: enabled });
}

/** Changing the night-check time moves the alarm with it. */
export function withNightCheckTime<T extends Record<string, unknown>>(
  s: T, time: string,
): T {
  /* Invalid input never moves the alarm to an invented time. */
  if (!TIME_RE.test(time)) return syncNightSettings(s);
  return syncNightSettings({ ...s, nightCheckTime: time });
}

const faTime = (t: string) => t.replace(/[0-9]/g,
  (d) => "۰۱۲۳۴۵۶۷۸۹"[Number(d)] ?? d);

/** Precise night-section sentence: a partial state is named as such,
    never flattened into «فعال» or «روشن نیست». */
export function nightStatusFa(s: NightSettingsLike): string {
  const enabled = s.nightCheckEnabled === true;
  const reminder = s.reminders?.night === true;
  const alarm = s.alarms?.night?.enabled === true;
  const time = faTime(nightTimeOf(s));
  const alarmTime = typeof s.alarms?.night?.time === "string"
    ? faTime(s.alarms.night.time) : time;
  if (enabled && reminder && alarm && alarmTime === time) {
    return `چک شب طبق برنامه پزشک: ساعت ${time} تهران؛ یادآوری و آلارم هر دو روشن‌اند.`;
  }
  if (!enabled && !reminder && !alarm) {
    return "برنامه چک شب در تنظیمات روشن نیست؛ اپ خودش برنامه شب نمی‌سازد. اگر دکتر چک شب گفته، مدیر در تنظیمات روشنش می‌کند.";
  }
  const parts: string[] = [];
  parts.push(enabled
    ? `برنامه پزشک برای چک شب ساعت ${time} روشن است`
    : "برنامه پزشک برای چک شب روشن نیست");
  parts.push(reminder ? "یادآوری تست شب روشن است" : "یادآوری تست شب خاموش است");
  parts.push(alarm
    ? `آلارم شب ساعت ${alarmTime} روشن است`
    : "آلارم شب خاموش است");
  if (enabled && alarm && alarmTime !== time) {
    parts.push("ساعت آلارم با ساعت چک شب یکی نیست");
  }
  return `${parts.join("؛ ")}. برای یکی‌کردنشان، مدیر در تنظیمات تیک «چک شب طبق برنامه پزشک» را خاموش و روشن کند و ذخیره کند.`;
}
