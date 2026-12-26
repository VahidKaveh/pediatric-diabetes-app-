import { describe, expect, test } from "bun:test";
import {
  nightSettingsInconsistent, nightStatusFa, syncNightSettings,
  withNightCheck, withNightCheckTime,
} from "./night-settings";

const base = (enabled: boolean, reminder: boolean, alarm: boolean,
  time = "03:00", alarmTime = "03:00") => ({
  nightCheckEnabled: enabled, nightCheckTime: time,
  reminders: { basal: true, night: reminder },
  alarms: { night: { enabled: alarm, time: alarmTime } },
});

describe("one night toggle", () => {
  test("all 8 combos migrate to the doctor toggle", () => {
    for (const enabled of [false, true]) {
      for (const reminder of [false, true]) {
        for (const alarm of [false, true]) {
          const synced = syncNightSettings(base(enabled, reminder, alarm));
          expect(synced.reminders.night).toBe(enabled);
          expect(synced.alarms.night.enabled).toBe(enabled);
          expect(synced.alarms.night.time).toBe("03:00");
          expect(nightSettingsInconsistent(synced)).toBe(false);
        }
      }
    }
  });
  test("inconsistent combos and split times are detected", () => {
    expect(nightSettingsInconsistent(base(true, false, true))).toBe(true);
    expect(nightSettingsInconsistent(base(false, true, false))).toBe(true);
    expect(nightSettingsInconsistent(base(true, true, true, "01:30", "03:00")))
      .toBe(true);
    expect(nightSettingsInconsistent(base(true, true, true, "04:30", "04:30")))
      .toBe(false);
  });
  test("toggle and time changes drive reminder + alarm together", () => {
    const on = withNightCheck(base(false, false, false, "01:30"), true);
    expect(on.reminders.night).toBe(true);
    expect(on.alarms.night).toEqual({ enabled: true, time: "01:30" });
    const moved = withNightCheckTime(on, "04:30");
    expect(moved.alarms.night.time).toBe("04:30");
    const off = withNightCheck(moved, false);
    expect(off.reminders.night).toBe(false);
    expect(off.alarms.night.enabled).toBe(false);
  });
  test("NightView text names partial state precisely", () => {
    expect(nightStatusFa(base(true, true, true)))
      .toContain("یادآوری و آلارم هر دو روشن‌اند");
    expect(nightStatusFa(base(false, false, false)))
      .toContain("روشن نیست");
    const partial = nightStatusFa(base(true, true, false));
    expect(partial).toContain("برنامه پزشک");
    expect(partial).toContain("آلارم شب خاموش است");
    const alarmOnly = nightStatusFa(base(false, false, true));
    expect(alarmOnly).toContain("برنامه پزشک برای چک شب روشن نیست");
    expect(alarmOnly).toContain("آلارم شب");
  });
});
