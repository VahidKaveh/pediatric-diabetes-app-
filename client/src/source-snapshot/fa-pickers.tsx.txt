/* In-app Persian pickers replacing every native date/time/select input.
 * Android WebView native pickers AND native <select> dropdowns rendered
 * white-on-white (2026-12-26 screenshots, closed field readable but the
 * opened list near-white text on white). So there is NO native select
 * anywhere: FaSelect is a themed in-app bottom sheet — app surface
 * background, high-contrast text, selected row accent-filled with a
 * check — readable in light, dark and night themes. Dates are Jalali
 * everywhere visible, storage stays ISO Gregorian internally. Times are
 * Tehran 24h "HH:MM". */
import { useEffect, useRef, useState } from "react";
import {
  gregorianToJalali, isValidJalali, jalaliMonthDays, jalaliToGregorian,
  JALALI_MONTHS_FA, type JalaliDate,
} from "./jalali";

const fa = (n: number) => String(n).replace(/[0-9]/g,
  (c) => "۰۱۲۳۴۵۶۷۸۹"[Number(c)] ?? c);
const pad = (n: number) => String(n).padStart(2, "0");
const BTN = "flex w-full min-h-14 items-center justify-between gap-1"
  + " rounded-[var(--radius)] border-2 border-[var(--border)]"
  + " bg-[var(--surface)] px-3 py-3 text-center text-lg font-bold"
  + " text-[var(--text)]";

export interface FaSelectOption { value: string; label: string }

/** Themed in-app dropdown (bottom sheet). Never a native <select>. */
export function FaSelect(props: {
  label: string; value: string; options: FaSelectOption[];
  onChange: (value: string) => void; id?: string; placeholder?: string;
  className?: string;
}) {
  const [open, setOpen] = useState(false);
  const listRef = useRef<HTMLDivElement>(null);
  const selected = props.options.find((o) => o.value === props.value);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "Escape") setOpen(false);
    };
    document.addEventListener("keydown", onKey);
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    /* Bring the selected row into view inside the sheet. */
    const t = setTimeout(() => {
      listRef.current
        ?.querySelector('[aria-selected="true"]')
        ?.scrollIntoView({ block: "center" });
    }, 30);
    return () => {
      document.removeEventListener("keydown", onKey);
      document.body.style.overflow = prevOverflow;
      clearTimeout(t);
    };
  }, [open]);

  return (
    <>
      <button type="button" id={props.id} aria-label={props.label}
        aria-haspopup="listbox" aria-expanded={open}
        onClick={() => setOpen(true)}
        className={props.className ?? BTN}>
        <span className="flex-1 text-center">
          {selected?.label ?? props.placeholder ?? "انتخاب کن"}
        </span>
        <span aria-hidden="true" className="text-[var(--dim)]">▾</span>
      </button>
      {open && (
        <div className="fixed inset-0 z-50 flex items-end justify-center"
          role="presentation">
          <button type="button" aria-label="بستن فهرست انتخاب"
            onClick={() => setOpen(false)}
            className="absolute inset-0 bg-black/60" />
          <div role="dialog" aria-modal="true" aria-label={props.label}
            className="relative flex max-h-[78dvh] w-full max-w-xl flex-col"
            style={{
              background: "var(--surface)", color: "var(--text)",
              borderTop: "2px solid var(--border)",
              borderRadius: "24px 24px 0 0",
              boxShadow: "0 -12px 40px rgba(0,0,0,0.45)",
              paddingBottom: "env(safe-area-inset-bottom)",
            }}>
            <div className="flex items-center justify-between px-5 pb-2 pt-4">
              <p className="text-lg font-bold" style={{ color: "var(--text)" }}>
                {props.label}
              </p>
              <button type="button" aria-label="بستن"
                onClick={() => setOpen(false)}
                className="min-h-11 min-w-11 rounded-full text-xl font-bold"
                style={{ background: "var(--surface2)", color: "var(--text)" }}>
                ✕
              </button>
            </div>
            <div ref={listRef} role="listbox" aria-label={props.label}
              className="overflow-y-auto px-3 pb-4">
              {props.options.map((o) => {
                const isSel = o.value === props.value;
                return (
                  <button key={o.value} type="button" role="option"
                    aria-selected={isSel}
                    aria-label={o.label}
                    onClick={() => { props.onChange(o.value); setOpen(false); }}
                    className="mb-1 flex min-h-14 w-full items-center justify-between rounded-[var(--radius)] px-4 py-3 text-right text-lg font-bold"
                    style={isSel ? {
                      background: "var(--accent)", color: "var(--on-accent)",
                    } : {
                      background: "var(--surface2)", color: "var(--text)",
                    }}>
                    <span>{o.label}</span>
                    {isSel && <span aria-hidden="true" className="text-xl">✓</span>}
                  </button>
                );
              })}
            </div>
          </div>
        </div>
      )}
    </>
  );
}

export function TimePickerFa(props: {
  label: string; value: string; onChange: (hhmm: string) => void;
  id?: string;
}) {
  const m = props.value.match(/^(\d{2}):(\d{2})$/);
  const hour = m ? Number(m[1]) : 0;
  const minute = m ? Number(m[2]) : 0;
  return (
    <div className="grid grid-cols-2 gap-2" dir="rtl">
      <label className="block">
        <span className="mb-1 block text-sm font-bold">ساعت</span>
        <FaSelect id={props.id} label={`${props.label} — ساعت`}
          value={String(hour)}
          options={Array.from({ length: 24 }, (_, h) => ({
            value: String(h), label: fa(h),
          }))}
          onChange={(v) => props.onChange(`${pad(Number(v))}:${pad(minute)}`)} />
      </label>
      <label className="block">
        <span className="mb-1 block text-sm font-bold">دقیقه</span>
        <FaSelect label={`${props.label} — دقیقه`}
          value={String(minute)}
          options={Array.from({ length: 60 }, (_, mi) => ({
            value: String(mi), label: fa(mi).padStart(2, "۰"),
          }))}
          onChange={(v) => props.onChange(`${pad(hour)}:${pad(Number(v))}`)} />
      </label>
    </div>
  );
}

/** Jalali date picker; value/onChange are ISO Gregorian date or "". */
export function JalaliDatePickerFa(props: {
  label: string; value: string; onChange: (isoDate: string) => void;
  yearFrom?: number; yearTo?: number;
}) {
  const j = props.value ? gregorianToJalali(props.value) : null;
  const nowJ = gregorianToJalali(new Date().toISOString().slice(0, 10))
    ?? { year: 1405, month: 1, day: 1 };
  const cur: JalaliDate = j ?? nowJ;
  const yFrom = props.yearFrom ?? nowJ.year - 2;
  const yTo = props.yearTo ?? nowJ.year + 5;
  const set = (next: JalaliDate) => {
    const clamped = {
      ...next,
      day: Math.min(next.day, jalaliMonthDays(next.year, next.month)),
    };
    if (isValidJalali(clamped)) props.onChange(jalaliToGregorian(clamped));
  };
  return (
    <div>
      <div className="grid grid-cols-3 gap-2" dir="rtl">
        <label className="block">
          <span className="mb-1 block text-sm font-bold">روز</span>
          <FaSelect label={`${props.label} — روز`} placeholder="روز"
            value={j ? String(cur.day) : ""}
            options={Array.from({ length: jalaliMonthDays(cur.year, cur.month) },
              (_, i) => i + 1).map((d) => ({
                value: String(d), label: fa(d),
              }))}
            onChange={(v) => set({ ...cur, day: Number(v) })} />
        </label>
        <label className="block">
          <span className="mb-1 block text-sm font-bold">ماه</span>
          <FaSelect label={`${props.label} — ماه`} placeholder="ماه"
            value={j ? String(cur.month) : ""}
            options={JALALI_MONTHS_FA.map((name, i) => ({
              value: String(i + 1), label: name,
            }))}
            onChange={(v) => set({ ...cur, month: Number(v) })} />
        </label>
        <label className="block">
          <span className="mb-1 block text-sm font-bold">سال</span>
          <FaSelect label={`${props.label} — سال`} placeholder="سال"
            value={j ? String(cur.year) : ""}
            options={Array.from({ length: yTo - yFrom + 1 }, (_, i) => yFrom + i)
              .map((y) => ({ value: String(y), label: fa(y) }))}
            onChange={(v) => set({ ...cur, year: Number(v) })} />
        </label>
      </div>
      {props.value && j && (
        <button type="button" aria-label={`پاک کردن ${props.label}`}
          onClick={() => props.onChange("")}
          className="mt-1 text-sm font-bold text-[var(--dim)] underline">
          پاک کردن تاریخ
        </button>
      )}
    </div>
  );
}

/** Tehran wall datetime "YYYY-MM-DDTHH:MM" edited as Jalali + time. */
export function DateTimePickerFa(props: {
  label: string; wall: string; onChange: (wall: string) => void;
}) {
  const m = props.wall.match(/^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/);
  const date = m?.[1] ?? "";
  const time = m?.[2] ?? "12:00";
  return (
    <div className="space-y-2">
      <JalaliDatePickerFa label={props.label} value={date}
        yearFrom={1400} yearTo={1410}
        onChange={(iso) => { if (iso) props.onChange(`${iso}T${time}`); }} />
      <TimePickerFa label={props.label} value={time}
        onChange={(t) => { if (date) props.onChange(`${date}T${t}`); }} />
    </div>
  );
}
