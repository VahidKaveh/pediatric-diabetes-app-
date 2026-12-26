/* Reports section, two layers:
 * Layer 1 for the mother: a few big plain-Persian cards + «گزارش دکتر» and
 * «اشتراک‌گذاری» buttons. No jargon, no wall of numbers.
 * Layer 2 for the manager/doctor: ranges, comparison, charts, tables, meal
 * responses and the learning model, behind «جزئیات بیشتر».
 * Colors keep one meaning everywhere — green in range, amber near the
 * edge, red low/dangerous-high — and always carry a text label too. */
import { useEffect, useMemo, useState, type ReactNode } from "react";
import { computeLearning, DEFAULT_LEARNING } from "./learning";
import { ageFa } from "./jalali";
import { NumericInput } from "./numeric-input";
import {
  entriesCsv, formatJalali, jalaliDayStartIso, jalaliOf, mealFa,
  rangeStats, tehranTimeFa, type RangeStats, type ReportEntry,
} from "./report-stats";
import { downloadBlobFile } from "./source-package";

export interface ReportSettings {
  childName?: string; childBirthdateJalali?: string;
  coefficients: { breakfast: number; lunch: number; dinner: number; snack: number };
  basalUnits: number; basalTime: string;
  threshold: number; correctionDivisor: number;
  hypoThreshold: number; ketoneThreshold: number;
  childWeightKg?: number | null;
  doctorQuestions: string;
  snackRule: { insulinDurationHours: number };
  learning?: {
    enabled: boolean; resetAt: string | null;
    dismissedSuggestionIds?: string[];
  };
}

const fa = (n: number, digits = 0) =>
  n.toLocaleString("fa-IR", { maximumFractionDigits: digits });
const DAY = 86400000;

function Card(props: { children: ReactNode; tone?: "plain" | "warn" | "accent" }) {
  const bg = props.tone === "warn" ? "bg-[var(--warn-soft)]"
    : props.tone === "accent" ? "bg-[var(--accent-soft)]" : "bg-[var(--surface)]";
  return (
    <section className={`rounded-[var(--radius)] border border-[var(--border)] p-4 ${bg}`}>
      {props.children}
    </section>
  );
}
function BigButton(props: {
  children: ReactNode; onClick: () => void; ariaLabel?: string; soft?: boolean;
}) {
  return (
    <button type="button" aria-label={props.ariaLabel ?? String(props.children)}
      onClick={props.onClick}
      className={`w-full rounded-[var(--radius)] px-4 py-3 text-lg font-bold ${
        props.soft
          ? "bg-[var(--surface2)] text-[var(--text)] border border-[var(--border)]"
          : "bg-[var(--accent)] text-[var(--on-accent)]"}`}>
      {props.children}
    </button>
  );
}
function Chip(props: { label: string; active: boolean; onClick: () => void }) {
  return (
    <button type="button" aria-label={props.label} aria-pressed={props.active}
      onClick={props.onClick}
      className={`rounded-full px-4 py-2 font-bold border ${
        props.active
          ? "bg-[var(--accent)] text-[var(--on-accent)] border-[var(--accent)]"
          : "bg-[var(--surface2)] text-[var(--text)] border-[var(--border)]"}`}>
      {props.label}
    </button>
  );
}

/* C1: share-sheet capable save (plain <a download> goes nowhere in
   the Android WebView). */
async function download(name: string, content: string, type: string) {
  await downloadBlobFile(new Blob([content], { type }), name);
}
async function shareText(title: string, text: string): Promise<boolean> {
  try {
    if (navigator.share) { await navigator.share({ title, text }); return true; }
  } catch (e) {
    /* User cancelled the share sheet: do not silently copy instead. */
    if (e instanceof Error && e.name === "AbortError") return false;
  }
  try { await navigator.clipboard.writeText(text); return true; } catch { return false; }
}

/* Glucose line chart with target band; tap a point for its detail. */
function GlucoseChart(props: {
  stats: RangeStats; hypoThreshold: number; ketoneThreshold: number;
}) {
  const [selected, setSelected] = useState<number | null>(null);
  const { readings, fromMs, toMs } = props.stats;
  if (readings.length === 0) {
    return <p className="font-bold">در این بازه اندازه‌گیری قندی ثبت نشده است.</p>;
  }
  const W = 640; const H = 260; const PAD = 44;
  const maxV = Math.max(300, ...readings.map((r) => r.value));
  const x = (atMs: number) => PAD + ((atMs - fromMs) / Math.max(1, toMs - fromMs)) * (W - PAD * 2);
  const y = (v: number) => H - PAD - (v / maxV) * (H - PAD * 2);
  /* One colour meaning, fixed ISPAD bands: green 70-180, amber
     181-250, red below 70 or above 250. */
  const color = (v: number) => v < 70 || v > 250 ? "#dc2626"
    : v > 180 ? "#d97706" : "#059669";
  /* Break the line across long gaps: fingersticks are not a sensor. */
  const segments: typeof readings[] = [];
  for (const r of readings) {
    const last = segments[segments.length - 1];
    if (!last || r.atMs - last[last.length - 1]!.atMs > 12 * 3600000) {
      segments.push([r]);
    } else last.push(r);
  }
  const sel = selected !== null ? readings[selected] : null;
  return (
    <div>
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full" role="img"
        aria-label="نمودار قند در زمان؛ بازه سبز یعنی قند ۷۰ تا ۱۸۰">
        <rect x={PAD} y={y(180)} width={W - PAD * 2} height={y(70) - y(180)}
          fill="#059669" opacity="0.14" />
        {[70, 180, 250].map((v) => (
          <g key={v}>
            <line x1={PAD} x2={W - PAD} y1={y(v)} y2={y(v)}
              stroke="currentColor" opacity="0.35" strokeDasharray="5 4" />
            <text x={PAD - 4} y={y(v) + 4} textAnchor="end" fontSize="13" fill="currentColor">
              {fa(v)}
            </text>
          </g>
        ))}
        <text x={W - PAD} y={y(180) - 4} textAnchor="end" fontSize="13" fill="currentColor">
          بازه خوب ۷۰ تا ۱۸۰
        </text>
        {segments.filter((s) => s.length > 1).map((s, i) => (
          <polyline key={i} points={s.map((r) => `${x(r.atMs)},${y(r.value)}`).join(" ")}
            fill="none" stroke="var(--accent)" strokeWidth="2.5" />
        ))}
        {readings.map((r, i) => (
          <circle key={`${r.atMs}-${i}`} cx={x(r.atMs)} cy={y(r.value)} r={selected === i ? 8 : 5}
            fill={color(r.value)} stroke="#fff" strokeWidth="1.5"
            onClick={() => setSelected(i)} style={{ cursor: "pointer" }}>
            <title>{`${formatJalali(new Date(r.atMs).toISOString())} ${tehranTimeFa(new Date(r.atMs).toISOString())} — قند ${r.value} ${r.label}`}</title>
          </circle>
        ))}
        <text x={W - PAD} y={H - 8} textAnchor="end" fontSize="13" fill="currentColor">
          {formatJalali(new Date(fromMs).toISOString())}
        </text>
        <text x={PAD} y={H - 8} fontSize="13" fill="currentColor">
          {formatJalali(new Date(toMs - 1).toISOString())}
        </text>
      </svg>
      <p className="text-sm font-bold text-[var(--dim)]">
        سبز: ۷۰ تا ۱۸۰، زرد: ۱۸۱ تا ۲۵۰، قرمز: زیر ۷۰ یا بالای ۲۵۰. خط بین تست‌های دور از هم قطع می‌شود. روی هر نقطه بزن تا جزئیاتش بیاید.
      </p>
      {sel && (
        <p role="status" className="mt-2 rounded-[var(--radius)] bg-[var(--surface2)] px-4 py-3 text-lg font-bold">
          {formatJalali(new Date(sel.atMs).toISOString())}، ساعت {tehranTimeFa(new Date(sel.atMs).toISOString())} تهران
          — قند {fa(sel.value)}{sel.label ? ` (${sel.label})` : ""}
          {sel.value < 54 ? " — افت شدید (زیر ۵۴)"
            : sel.value < 70 ? " — افت قند"
              : sel.value > 250 ? " — بالای ۲۵۰"
                : sel.value > 180 ? " — بالای بازه" : " — داخل بازه"}
        </p>
      )}
    </div>
  );
}

function Bars(props: {
  title: string;
  items: { label: string; value: number | null; suffix?: string }[];
  color?: string;
  /** Fixed scale (100 for percents) instead of relative-to-max. */
  maxValue?: number;
}) {
  const max = props.maxValue ?? Math.max(1, ...props.items.map((i) => i.value ?? 0));
  return (
    <div>
      <h4 className="mb-2 font-bold">{props.title}</h4>
      <div className="space-y-1">
        {props.items.map((i) => (
          <div key={i.label} className="flex items-center gap-2 text-base">
            <span className="w-28 shrink-0 font-bold">{i.label}</span>
            <span className="h-5 flex-1 rounded bg-[var(--surface2)]">
              <span className="block h-5 rounded"
                style={{
                  width: `${i.value === null || i.value === 0 ? 0 : Math.max(2, (i.value / max) * 100)}%`,
                  background: props.color ?? "var(--accent)",
                }} />
            </span>
            <span className="w-20 shrink-0 text-left font-bold">
              {i.value === null ? "داده نیست" : `${fa(i.value)}${i.suffix ?? ""}`}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
}

type RangeKey = "today" | "3" | "7" | "14" | "30" | "90" | "custom";
const RANGE_LABELS: [RangeKey, string][] = [
  ["today", "امروز"], ["3", "۳ روز"], ["7", "۷ روز"], ["14", "۱۴ روز"],
  ["30", "۳۰ روز"], ["90", "۹۰ روز"], ["custom", "بازه دستی"],
];

export function ReportsView(props: {
  s: ReportSettings;
  entries: ReportEntry[];
  state: { settingsHistory: { id: number; changedAt: string; reason: string; doctorConfirmed: boolean; doctorConfirmedClaimed?: boolean }[] };
  go: (v: never) => void;
  hasMore: boolean; loadingMore: boolean; onLoadMore: () => void;
}) {
  const { s, entries } = props;
  const child = s.childName?.trim() || "کودک";
  const [range, setRange] = useState<RangeKey>("7");
  const [showDetails, setShowDetails] = useState(false);
  const [notice, setNotice] = useState("");
  const todayJ = jalaliOf(new Date().toISOString());
  const [fromJ, setFromJ] = useState({ jy: todayJ.jy, jm: todayJ.jm, jd: 1 });
  const [toJ, setToJ] = useState(todayJ);

  const [nowMs, setNowMs] = useState(() => Date.now());
  useEffect(() => {
    const id = setInterval(() => setNowMs(Date.now()), 60000);
    return () => clearInterval(id);
  }, []);
  const [shareArmed, setShareArmed] = useState(false);
  const customError = (() => {
    if (range !== "custom") return "";
    const fromIso = jalaliDayStartIso(fromJ.jy, fromJ.jm, fromJ.jd);
    const toIso = jalaliDayStartIso(toJ.jy, toJ.jm, toJ.jd);
    if (!fromIso || !toIso) return "تاریخ شمسی درست نیست؛ روز، ماه و سال را دوباره چک کن.";
    if (fromIso > toIso) return "تاریخ «از» بعد از تاریخ «تا» است؛ جابه‌جاشان کن.";
    if (new Date(toIso).getTime() > nowMs) return "تاریخ «تا» در آینده است؛ تا امروز را انتخاب کن.";
    return "";
  })();
  /* Calendar periods: «۷ روز» is exactly 7 Jalali dates ending today,
     never a rolling 168 hours spanning 8 dates. */
  const { fromMs, toMs, rangeLabel } = useMemo(() => {
    const todayStartIso = jalaliDayStartIso(todayJ.jy, todayJ.jm, todayJ.jd);
    const todayStart = todayStartIso ? new Date(todayStartIso).getTime() : nowMs;
    if (range === "custom") {
      const fromIso = jalaliDayStartIso(fromJ.jy, fromJ.jm, fromJ.jd);
      const toIso = jalaliDayStartIso(toJ.jy, toJ.jm, toJ.jd);
      if (fromIso && toIso && !customError) {
        return {
          fromMs: new Date(fromIso).getTime(),
          toMs: new Date(toIso).getTime() + DAY,
          rangeLabel: `${formatJalali(fromIso)} تا ${formatJalali(toIso)}`,
        };
      }
      return { fromMs: todayStart, toMs: todayStart + DAY, rangeLabel: "بازه دستی نامعتبر" };
    }
    if (range === "today") {
      return { fromMs: todayStart, toMs: todayStart + DAY, rangeLabel: "امروز" };
    }
    const days = Number(range);
    return {
      fromMs: todayStart - (days - 1) * DAY,
      toMs: todayStart + DAY,
      rangeLabel: `${fa(days)} روز تقویمی اخیر`,
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [range, fromJ, toJ, nowMs, customError]);

  const opts = { hypoThreshold: s.hypoThreshold, ketoneThreshold: s.ketoneThreshold };
  const stats = useMemo(
    () => rangeStats(entries, fromMs, toMs, opts),
    // eslint-disable-next-line react-hooks/exhaustive-deps
    [entries, fromMs, toMs]);
  /* Previous period: for «امروز», yesterday up to this same hour —
     a partial today is never compared with a full yesterday. */
  const prevStats = useMemo(() => {
    if (range === "today") {
      const elapsed = Math.min(DAY, Math.max(0, nowMs - fromMs));
      return rangeStats(entries, fromMs - DAY, fromMs - DAY + elapsed, opts);
    }
    return rangeStats(entries, fromMs - (toMs - fromMs), fromMs, opts);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [entries, fromMs, toMs, range, nowMs]);
  const learningSettings = { ...DEFAULT_LEARNING, ...(s.learning ?? {}) };
  const learned = useMemo(() => computeLearning(entries, {
    settings: { enabled: learningSettings.enabled, resetAt: learningSettings.resetAt },
    beforeIso: new Date().toISOString(),
    insulinDurationHours: s.snackRule.insulinDurationHours,
    correctionDivisor: s.correctionDivisor,
    coefficients: s.coefficients,
    hypoThreshold: s.hypoThreshold,
  }), [entries, s, learningSettings.enabled, learningSettings.resetAt]);
  const rangeEpisodes = learned.episodes.filter((ep) => {
    const t = new Date(ep.atIso).getTime();
    return t >= fromMs && t < toMs;
  });
  const snackHighs = rangeEpisodes.filter(
    (ep) => ep.meal === "snack" && ep.certain && ep.outcome === "high");

  /* Layer-1 sentences for the mother, from real numbers only. */
  const summaryCards: { text: string; tone: "plain" | "warn" | "accent" }[] = [];
  if (stats.readings.length === 0) {
    summaryCards.push({
      text: `در ${rangeLabel} هنوز قندی ثبت نشده است. از ثبت قند شروع کن؛ گزارش خودش ساخته می‌شود.`,
      tone: "warn",
    });
  } else {
    summaryCards.push({
      text: `از ${fa(stats.readings.length)} تست ${range === "today" ? "امروز" : `در ${rangeLabel}`}، ${fa(stats.inRangeCount)} تست داخل بازه خوب بود. بازه خوب یعنی قند ۷۰ تا ۱۸۰. ${stats.below54Count === 0 && stats.above250Count === 0 ? "هیچ تستی زیر ۵۴ یا بالای ۲۵۰ نبود." : `تست زیر ۵۴: ${fa(stats.below54Count)} تست (افت شدید). تست بالای ۲۵۰: ${fa(stats.above250Count)} تست.`} زیر ۵۴ یعنی افت شدید و بالای ۲۵۰ یعنی قند خیلی بالا؛ هر دو را جدی بگیر.`,
      tone: "plain",
    });
    summaryCards.push({
      text: stats.hypoEvents === 0 && stats.lowReadings === 0
        ? "افت قند ثبت نشده است."
        : `${fa(stats.hypoEvents)} بار افت قند ثبت شده؛ در کل ${fa(stats.lowReadings)} تست زیر ${fa(s.hypoThreshold)} بود.`,
      tone: stats.hypoEvents === 0 && stats.lowReadings === 0 ? "accent" : "warn",
    });
    if (stats.ketoneHighs > 0) {
      summaryCards.push({
        text: stats.ketoneResults.length > 0
          ? `${fa(stats.ketoneHighs)} تست بالای آستانه کتون (${fa(s.ketoneThreshold)}) بود و ${fa(stats.ketoneResults.length)} نتیجه کتون ثبت شده است.`
          : `${fa(stats.ketoneHighs)} تست بالای آستانه کتون (${fa(s.ketoneThreshold)}) بود و نتیجه کتونی ثبت نشده است. اگر قند بالا ماند یا بیمار بود، کتون را تست کن.`,
        tone: "warn",
      });
    }
    if (snackHighs.length > 0) {
      const ep = snackHighs[snackHighs.length - 1]!;
      summaryCards.push({
        text: `میان‌وعده قند را بالا برد: از ${fa(ep.startGlucose)} به ${fa(ep.endGlucose ?? 0)} رسید. این فقط یک پیشنهاد برای بررسی با پزشک است؛ دوز خودکار عوض نمی‌شود مگر مدیر با تأیید پزشک اعمالش را روشن کند.`,
        tone: "warn",
      });
    }
    if (stats.avg !== null && prevStats.avg !== null) {
      const prevLabel = range === "today"
        ? "دیروز تا همین ساعت" : "دوره قبل";
      const partialNote = range === "today"
        ? " (امروز هنوز تمام نشده؛ مقایسه با دیروز تا همین ساعت است)"
        : range === "custom" ? "" : " (دوره فعلی شامل امروزِ ناتمام است)";
      const lowsWorse = stats.lowReadings > prevStats.lowReadings;
      const inRangeWorse = (stats.inRangePct ?? 0) < (prevStats.inRangePct ?? 0);
      const verdict = stats.avg < prevStats.avg && lowsWorse
        ? "میانگین پایین‌تر است ولی افت‌ها بیشتر شده؛ این بهتر حساب نمی‌شود."
        : stats.avg < prevStats.avg && !inRangeWorse
          ? "یعنی بهتر شده."
          : stats.avg === prevStats.avg ? "یعنی مثل قبل است." : "";
      summaryCards.push({
        text: `میانگین قند ${range === "today" ? "امروز" : `در ${rangeLabel}`} ${fa(stats.avg)} است (${fa(stats.readings.length)} تست، ${fa(stats.lowReadings)} تست زیر ${fa(s.hypoThreshold)})؛ ${prevLabel} ${fa(prevStats.avg)} بود (${fa(prevStats.readings.length)} تست، ${fa(prevStats.lowReadings)} تست زیر ${fa(s.hypoThreshold)}). ${verdict}${partialNote}`,
        tone: verdict === "یعنی بهتر شده." ? "accent" : lowsWorse ? "warn" : "plain",
      });
    } else if (stats.avg !== null) {
      summaryCards.push({
        text: `میانگین قند ${range === "today" ? "امروز" : `در ${rangeLabel}`} ${fa(stats.avg)} است (${fa(stats.readings.length)} تست). برای مقایسه، دوره قبل تست کافی ندارد.`,
        tone: "plain",
      });
    }
    if (stats.fatProtein.highMeals > 0) {
      summaryCards.push({
        text: stats.fatProtein.lateHigh > 0
          ? `غذای پرچرب ${fa(stats.fatProtein.highMeals)} بار ثبت شده و ${fa(stats.fatProtein.lateHigh)} بار قند ۳ تا ۵ ساعت بعد بالا رفته است (بالا رفتن دیررس یعنی اثر غذا دیرتر می‌رسد). اندازه‌گیری دیررس را نگه دار.`
          : `غذای پرچرب ${fa(stats.fatProtein.highMeals)} بار ثبت شده؛ از ${fa(stats.fatProtein.lateChecked)} اندازه‌گیری دیررس (۳ تا ۵ ساعت بعد غذا)، بالا رفتن دیررس دیده نشده است.`,
        tone: stats.fatProtein.lateHigh > 0 ? "warn" : "plain",
      });
    }
    if (stats.coverage.pct < 70 || stats.readings.length < 6) {
      summaryCards.push({
        text: `اندازه‌گیری کم است: فقط ${fa(stats.coverage.daysWithReadings)} روز از ${fa(stats.coverage.daysTotal)} روز تست دارد (${fa(stats.readings.length)} تست)؛ نتیجه‌ها را با احتیاط بخوان.`,
        tone: "warn",
      });
    }
    if (stats.pendingMeals + stats.notInjectedMeals > 0) {
      summaryCards.push({
        text: `${fa(stats.pendingMeals + stats.notInjectedMeals)} وعده تأییدنشده یا تزریق‌نشده در این بازه هست و در مجموع‌های گزارش حساب نشده است.`,
        tone: "warn",
      });
    }
  }

  const doctorText = () => {
    const historyInRange = props.state.settingsHistory.filter((h) => {
      const ms = new Date(h.changedAt).getTime();
      return ms >= fromMs && ms < toMs;
    });
    const totalInsulin = stats.rapidUnits + stats.basalUnits;
    const perKg = s.childWeightKg && s.childWeightKg > 0 && stats.days > 0
      ? Math.round((totalInsulin / stats.days / s.childWeightKg) * 100) / 100
      : null;
    const incomplete = props.hasMore && range !== "today";
    const lines = [
      `گزارش قند و انسولین ${child}${ageFa(s.childBirthdateJalali, new Date()) ? ` (${ageFa(s.childBirthdateJalali, new Date())})` : ""} — ${rangeLabel} (${formatJalali(new Date(fromMs).toISOString())} تا ${formatJalali(new Date(toMs - 1).toISOString())}، ساعت‌ها به وقت تهران)`,
      `تاریخ تولید گزارش: ${formatJalali(new Date().toISOString())} ساعت ${tehranTimeFa(new Date().toISOString())} تهران`,
      incomplete ? "هشدار: سابقه قدیمی‌تر هنوز بارگذاری نشده و این گزارش ممکن است ناقص باشد." : "",
      `تنظیمات فعلی: پایه ${s.basalUnits} واحد ساعت ${s.basalTime}؛ ضریب صبحانه ${s.coefficients.breakfast}، ناهار ${s.coefficients.lunch}، شام ${s.coefficients.dinner}، میان‌وعده ${s.coefficients.snack}؛ اصلاحی بالای ${s.threshold} با (قند−${s.threshold})÷${s.correctionDivisor}×ضریب؛ حد افت ${s.hypoThreshold}؛ آستانه کتون ${s.ketoneThreshold}.`,
      historyInRange.length
        ? `تغییر تنظیمات در این بازه: ${historyInRange.map((h) => `${formatJalali(h.changedAt)} ${tehranTimeFa(h.changedAt)} — ${h.reason}${h.doctorConfirmedClaimed ?? h.doctorConfirmed ? " (با دستور پزشک)" : " (بدون هماهنگی پزشک)"}`).join("؛ ")}`
        : "تغییر تنظیمات در این بازه ثبت نشده است.",
      `تست‌ها: ${stats.readings.length} (پوشش ${stats.coverage.daysWithReadings} از ${stats.coverage.daysTotal} روز، میانگین ${stats.coverage.perDay} تست در روز) | میانگین ${stats.avg ?? "—"} | میانه ${stats.median ?? "—"} | کمترین ${stats.min ?? "—"} | بیشترین ${stats.max ?? "—"}`,
      `باندهای قند (شمارش و درصد تست‌ها، نه سنسور): ${stats.bands.map((b) => `${b.label}: ${b.count} تست (${b.pct ?? "—"}٪)`).join(" | ")}`,
      `داخل بازه ۷۰ تا ۱۸۰ ${stats.inRangePct ?? "—"}٪ | زیر ۷۰ ${stats.belowPct ?? "—"}٪ | بالای ۱۸۰ ${stats.abovePct ?? "—"}٪ | رویداد افت ${stats.hypoEvents} | تست زیر ${s.hypoThreshold}: ${stats.lowReadings} | قند بالای آستانه کتون ${stats.ketoneHighs}`,
      stats.ketoneResults.length
        ? `نتیجه‌های کتون ثبت‌شده: ${stats.ketoneResults.map((k) => `${formatJalali(k.atIso)} ${tehranTimeFa(k.atIso)}: ${k.resultFa}`).join("؛ ")}`
        : "نتیجه کتونی در این بازه ثبت نشده است.",
      `روزهای بیماری ثبت‌شده: ${stats.sickDays}${stats.sickDayDates.length ? ` (${stats.sickDayDates.join("، ")})` : ""}`,
      stats.hba1cEstimate !== null
        ? `HbA1c تخمینی از میانگین قند: حدود ${stats.hba1cEstimate}٪ (تقریبی، جای آزمایش را نمی‌گیرد)`
        : "برای HbA1c تخمینی داده کافی نیست.",
      `میانگین‌ها: ${Object.entries(stats.labelAvg).map(([k, v]) => `${k} ${v.avg ?? "—"} (${v.count} تست)`).join(" | ")}`,
      `مجموع کربوهیدرات ${stats.totalCarbsG} گرم${stats.unknownCarbsMeals ? ` (در ${stats.unknownCarbsMeals} وعده کربوهیدرات نامعلوم بود و این مجموع کامل نیست)` : ""} | انسولین سریع ${stats.rapidUnits} واحد | پایه ${stats.basalUnits} واحد | میانگین روزانه سریع ${Math.round((stats.rapidUnits / stats.days) * 10) / 10} و پایه ${Math.round((stats.basalUnits / stats.days) * 10) / 10} واحد${perKg !== null ? ` | مجموع انسولین ${perKg} واحد به ازای کیلو در روز (وزن ${s.childWeightKg} کیلو)` : ""} | وعده ${stats.mealsCount} | میان‌وعده ${stats.snacksCount}`,
      stats.pendingMeals + stats.notInjectedMeals > 0
        ? `وعده تأییدنشده (pending): ${stats.pendingMeals} | تزریق‌نشده: ${stats.notInjectedMeals} — این‌ها در مجموع کربوهیدرات و انسولین بالا حساب نشده‌اند.`
        : "",
      stats.unverifiedCount > 0
        ? `رکورد وارداتی تأییدنشده: ${stats.unverifiedCount} — در آمار حساب نشده‌اند.` : "",
      "",
      "جدول روزانه:",
      ...stats.daily.map((d) =>
        `${d.label}: میانگین ${d.avg ?? "—"} (${d.count} تست)، سریع ${d.rapid}، پایه ${d.basal}، کربوهیدرات ${d.carbsG} گرم`),
      "",
      `اثر دیررس چربی/پروتئین: وعده پرچرب ${stats.fatProtein.highMeals} | نامشخص ${stats.fatProtein.unknownMeals} | اندازه‌گیری دیررس ${stats.fatProtein.lateChecked} | بالا رفتن دیررس ${stats.fatProtein.lateHigh} | میانگین بالا رفتن ${stats.fatProtein.avgLateRise ?? "—"} | پیشنهاد عملی انجام‌شده در ${stats.fatProtein.tipDoneMeals} وعده`,
      ...stats.fatProtein.episodes.map((ep) =>
        `${formatJalali(ep.atIso)} ${tehranTimeFa(ep.atIso)} ${ep.meal}: چربی ${ep.fatG ?? "نامشخص"} گرم، پروتئین ${ep.proteinG ?? "نامشخص"} گرم، قند ${ep.startGlucose ?? "—"} ← دیررس ${ep.lateGlucose ?? "ثبت نشده"}${ep.lateMinutes !== null ? ` (${ep.lateMinutes} دقیقه بعد)` : ""}${ep.tipDone ? "، پیشنهاد عملی انجام شد" : ""}${ep.itemsFa ? ` — ${ep.itemsFa}` : ""}`),
      `یادگیری اثر دیررس (۲۱ روز اخیر تا امروز، نه فقط این بازه): سوگیری ${Math.round(learned.lateFatProteinBias)}، وعده با تست دیررس ${learned.lateEpisodes}، بالا ${learned.lateHighCount}؛ با پیشنهاد عملی میانگین بالا رفتن ${learned.tipStats.withTip.avgLateRise ?? "—"} (${learned.tipStats.withTip.episodes} وعده)، بدون پیشنهاد ${learned.tipStats.withoutTip.avgLateRise ?? "—"} (${learned.tipStats.withoutTip.episodes} وعده).`,
      "",
      "وعده‌ها و میان‌وعده‌های مسئله‌ساز (فهرست پاسخ وعده‌ها فقط ۲۱ روز اخیر را پوشش می‌دهد):",
      ...(rangeEpisodes.filter((ep) => ep.certain && ep.outcome !== "ok").map((ep) =>
        `${formatJalali(ep.atIso)} ${tehranTimeFa(ep.atIso)} ${mealFa(ep.meal)}: ${ep.startGlucose} ← ${ep.endGlucose} (${ep.carbsG} گرم، انسولین ${ep.insulinGiven})${ep.itemsFa ? ` — ${ep.itemsFa}` : ""}`)),
      "",
      `مدل یادگیری (۲۱ روز اخیر): اعتماد به اثر باقی‌مانده انسولین ${Math.round(learned.iobTrust * 100)}٪، میانگین خطای پیش‌بینی ${learned.meanAbsError ?? "—"}، مشاهده کامل ${learned.certainEpisodes}.`,
      ...learned.suggestions
        .filter((x) => !(learningSettings.dismissedSuggestionIds ?? []).includes(x.id))
        .map((x) => `پیشنهاد مدل برای تصمیم پزشک: ${x.textFa} (${x.evidenceFa})`),
      s.doctorQuestions ? `پرسش‌های خانواده: ${s.doctorQuestions}` : "",
      "این گزارش فقط ثبت خانواده است و پیشنهاد تغییر دوز ندارد؛ تغییر تنظیمات با تصمیم پزشک است.",
    ];
    return lines.filter(Boolean).join("\n");
  };

  const doctorHtml = () => {
    const esc = (v: string) => v.replace(/&/g, "&amp;").replace(/</g, "&lt;");
    return `<!doctype html><html lang="fa" dir="rtl"><head><meta charset="utf-8">
<title>گزارش پزشک</title><style>
body{font-family:Vazirmatn,Tahoma,sans-serif;margin:24px;color:#17211e;line-height:1.9}
h1{font-size:20px}table{width:100%;border-collapse:collapse}
td,th{border:1px solid #bbb;padding:6px;text-align:center}
@media print{body{margin:10mm}}
</style></head><body>
<h1>گزارش قند و انسولین ${esc(child)}${ageFa(s.childBirthdateJalali, new Date()) ? ` (${esc(ageFa(s.childBirthdateJalali, new Date()) ?? "")})` : ""} — ${esc(rangeLabel)}</h1>
<pre style="white-space:pre-wrap;font-family:inherit">${esc(doctorText())}</pre>
</body></html>`;
  };

  const rangeEntries = entries.filter((e) => {
    const t = new Date(e.occurredAt).getTime();
    return t >= fromMs && t < toMs;
  });

  return (
    <div className="space-y-4">
      <h2 className="text-2xl font-bold">گزارش‌ها</h2>
      <div className="no-print flex flex-wrap gap-2" role="group" aria-label="بازه گزارش">
        {RANGE_LABELS.map(([key, label]) => (
          <Chip key={key} label={label} active={range === key}
            onClick={() => setRange(key)} />
        ))}
      </div>
      <p className="font-bold text-[var(--dim)]">
        {rangeLabel}: {formatJalali(new Date(fromMs).toISOString())} تا {formatJalali(new Date(toMs - 1).toISOString())}
        {range !== "today" && range !== "custom" ? " (شامل امروزِ ناتمام)" : ""}
      </p>
      {range === "custom" && (
        <Card>
          <p className="mb-2 font-bold">بازه دستی با تاریخ شمسی</p>
          {(["از", "تا"] as const).map((which) => {
            const value = which === "از" ? fromJ : toJ;
            const set = which === "از" ? setFromJ : setToJ;
            return (
              <div key={which} className="mb-2 flex items-center gap-2">
                <span className="w-8 font-bold">{which}</span>
                {(["jd", "jm", "jy"] as const).map((field) => (
                  <NumericInput key={field} integer
                    aria-label={`${which} — ${field === "jd" ? "روز" : field === "jm" ? "ماه" : "سال"} شمسی`}
                    value={String(value[field])}
                    isValidText={(t) => /^[0-9۰-۹٠-٩]+$/.test(t.trim())
                      && t.trim().length <= (field === "jy" ? 4 : 2)}
                    onChange={(v) => {
                      const n = Number(v.replace(/[۰-۹]/g,
                        (c) => String("۰۱۲۳۴۵۶۷۸۹".indexOf(c)))
                        .replace(/[٠-٩]/g,
                          (c) => String("٠١٢٣٤٥٦٧٨٩".indexOf(c))));
                      if (v.trim() !== "" && Number.isFinite(n)) {
                        set({ ...value, [field]: n });
                      }
                    }}
                    className="w-20 rounded-[var(--radius)] border-2 border-[var(--border)] bg-[var(--surface)] px-3 py-2 text-center text-lg font-bold" />
                ))}
                <span className="text-sm text-[var(--dim)]">روز / ماه / سال</span>
              </div>
            );
          })}
          {customError
            ? <p role="alert" className="mt-2 font-bold text-[var(--danger)]">{customError}</p>
            : <p className="mt-2 font-bold">بازه از {formatJalali(new Date(fromMs).toISOString())} تا {formatJalali(new Date(toMs - 1).toISOString())} است و آمار همین حالا بر همان اساس است.</p>}
        </Card>
      )}

      {summaryCards.map((c, i) => (
        <Card key={i} tone={c.tone}>
          <p className="text-lg font-bold leading-relaxed">{c.text}</p>
        </Card>
      ))}

      {stats.readings.length === 0 && (
        <div className="no-print">
          <BigButton ariaLabel="ثبت قند" onClick={() => {
            (props.go as (v: string) => void)("glucose");
          }}>ثبت قند</BigButton>
        </div>
      )}
      <div className="no-print grid grid-cols-2 gap-3">
        <BigButton ariaLabel="گزارش دکتر" onClick={async () => {
          await download("gozaresh-doctor.html", doctorHtml(), "text/html;charset=utf-8");
          setNotice("اگر پنجره اشتراک/ذخیره باز شد مقصد را انتخاب کن؛ فایل گزارش دکتر همان‌جاست (در چاپ می‌توانی PDF ذخیره کنی).");
        }}>گزارش دکتر</BigButton>
        <BigButton soft ariaLabel="اشتراک‌گذاری گزارش" onClick={async () => {
          if (!shareArmed) {
            setShareArmed(true);
            setNotice("این متن نام و داده سلامت دارد؛ فقط برای پزشک یا خانواده بفرست. برای ادامه دوباره «اشتراک‌گذاری» را بزن.");
            return;
          }
          setShareArmed(false);
          const ok = await shareText(`گزارش قند ${child}`, doctorText());
          setNotice(ok ? "اگر پنجره اشتراک باز شد، مقصد را انتخاب کن؛ وگرنه متن گزارش کپی شد." : "اشتراک‌گذاری انجام نشد؛ از گزارش دکتر فایل بگیر.");
        }}>اشتراک‌گذاری</BigButton>
      </div>
      {notice && <p role="status" className="font-bold">{notice}</p>}
      {props.hasMore && range !== "today" && (
        <Card tone="warn">
          <p className="mb-2 font-bold">سابقه قدیمی‌تر هنوز بارگذاری نشده؛ برای بازه‌های بلند اول آن را بیاور تا گزارش کامل شود.</p>
          <BigButton soft ariaLabel="بارگذاری سابقه قدیمی‌تر" onClick={props.onLoadMore}>
            {props.loadingMore ? "در حال بارگذاری…" : "بارگذاری سابقه قدیمی‌تر"}
          </BigButton>
        </Card>
      )}

      <div className="no-print">
        <BigButton soft ariaLabel={showDetails ? "بستن جزئیات" : "جزئیات بیشتر"}
          onClick={() => setShowDetails(!showDetails)}>
          {showDetails ? "بستن جزئیات" : "جزئیات بیشتر"}
        </BigButton>
      </div>

      {showDetails && (
        <div className="space-y-4">
          <Card>
            <h3 className="mb-2 text-lg font-bold">قند در زمان — {rangeLabel}</h3>
            <GlucoseChart key={`${range}-${fromMs}`} stats={stats} hypoThreshold={s.hypoThreshold}
              ketoneThreshold={s.ketoneThreshold} />
            <dl className="mt-3 grid grid-cols-2 gap-3 text-lg">
              <div><dt className="text-[var(--dim)]">میانگین قند</dt><dd className="font-bold">{stats.avg !== null ? fa(stats.avg) : "داده نیست"}</dd></div>
              <div><dt className="text-[var(--dim)]">میانه قند</dt><dd className="font-bold">{stats.median !== null ? fa(stats.median) : "داده نیست"}</dd></div>
              <div><dt className="text-[var(--dim)]">کمترین / بیشترین</dt><dd className="font-bold">{stats.min !== null ? `${fa(stats.min)} / ${fa(stats.max ?? 0)}` : "داده نیست"}</dd></div>
              <div><dt className="text-[var(--dim)]">پوشش داده</dt><dd className="font-bold">{fa(stats.coverage.daysWithReadings)} از {fa(stats.coverage.daysTotal)} روز ({fa(stats.coverage.pct)}٪)، {fa(stats.coverage.perDay, 1)} تست در روز</dd></div>
              <div><dt className="text-[var(--dim)]">HbA1c تخمینی</dt><dd className="font-bold">{stats.hba1cEstimate !== null ? `حدود ${fa(stats.hba1cEstimate, 1)}٪ (تقریبی)` : "داده کافی نیست"}</dd></div>
              <div><dt className="text-[var(--dim)]">مقایسه با دوره قبل هم‌طول</dt>
                <dd className="font-bold">
                  میانگین {prevStats.avg !== null ? fa(prevStats.avg) : "—"} ← {stats.avg !== null ? fa(stats.avg) : "—"}؛
                  داخل بازه {prevStats.inRangePct !== null ? `${fa(prevStats.inRangePct)}٪` : "—"} ← {stats.inRangePct !== null ? `${fa(stats.inRangePct)}٪` : "—"}
                </dd></div>
              <div><dt className="text-[var(--dim)]">کربوهیدرات و انسولین</dt>
                <dd className="font-bold">{fa(stats.totalCarbsG)} گرم، سریع {fa(stats.rapidUnits, 1)}، پایه {fa(stats.basalUnits, 1)} واحد</dd></div>
            </dl>
          </Card>

          <Card>
            <Bars title="قندها در هر باند (درصد تست‌ها)" maxValue={100}
              items={stats.bands.map((b) => ({
                label: `${b.label} (${fa(b.count)} تست)`, value: b.pct, suffix: "٪",
              }))} />
            <div className="mt-4">
              <Bars title="میانگین قند هر بخش روز"
                items={Object.entries(stats.labelAvg).map(([label, v]) => ({
                  label: `${label} (${fa(v.count)} تست)`, value: v.avg,
                }))} />
            </div>
          </Card>

          <Card>
            <Bars title="انسولین سریع روزانه (واحد)"
              items={stats.daily.map((d) => ({ label: d.label, value: d.rapid }))} />
            <div className="mt-4">
              <Bars title="کربوهیدرات روزانه (گرم)" color="#d97706"
                items={stats.daily.map((d) => ({ label: d.label, value: d.carbsG }))} />
            </div>
          </Card>

          <Card>
            <h3 className="mb-2 text-lg font-bold">الگوی ساعت و روز هفته</h3>
            <Bars title="میانگین قند در ساعت‌های روز (تهران)"
              items={stats.hourPattern.filter((h) => h.count > 0).map((h) => ({
                label: `ساعت ${fa(h.hour)} (${fa(h.count)})`, value: h.avg,
              }))} />
            <div className="mt-4">
              <Bars title="میانگین قند روزهای هفته"
                items={stats.weekdayPattern.map((d) => ({
                  label: `${d.day} (${fa(d.count)})`, value: d.avg,
                }))} />
            </div>
          </Card>

          <Card>
            <h3 className="mb-2 text-lg font-bold">پاسخ وعده‌ها و یادگیری مدل</h3>
            <p className="mb-2">
              اعتماد به اثر باقی‌مانده انسولین: {fa(Math.round(learned.iobTrust * 100))}٪؛
              میانگین خطای پیش‌بینی: {learned.meanAbsError !== null ? fa(learned.meanAbsError) : "داده کافی نیست"}؛
              مشاهده کامل: {fa(learned.certainEpisodes)}؛
              اعتماد مدل: {learned.confidence === "high" ? "بالا" : learned.confidence === "medium" ? "متوسط" : "هنوز کم"}.
            </p>
            <ul className="space-y-2">
              {[...rangeEpisodes].reverse().slice(0, 20).map((ep) => (
                <li key={String(ep.mealEntryId)} className="border-t border-[var(--border)] pt-2">
                  <span className="font-bold">
                    {formatJalali(ep.atIso)} {tehranTimeFa(ep.atIso)} — {mealFa(ep.meal)}
                  </span>
                  {" "}{fa(ep.startGlucose)} ← {ep.endGlucose !== null ? fa(ep.endGlucose) : "بدون اندازه‌گیری بعدی"}
                  {" "}({fa(ep.carbsG, 1)} گرم، انسولین {fa(ep.insulinGiven, 1)} واحد
                  {ep.residual !== null ? `، خطای پیش‌بینی ${fa(ep.residual)}` : ""})
                  {ep.itemsFa ? ` — ${ep.itemsFa}` : ""}
                  {!ep.certain && <span className="font-bold text-[var(--warn)]"> نامطمئن؛ در یادگیری حساب نشد.</span>}
                </li>
              ))}
              {rangeEpisodes.length === 0 && (
                <li>{toMs < Date.now() - 21 * DAY
                  ? "این بازه قدیمی‌تر از ۲۱ روز اخیر است و فهرست پاسخ وعده‌ها آن را پوشش نمی‌دهد؛ از روی این فهرست نتیجه نگیر."
                  : "در این بازه وعده‌ای با پاسخ ثبت نشده است."}</li>
              )}
            </ul>
            {learned.suggestions.length > 0 && (
              <div className="mt-3">
                <p className="font-bold">پیشنهادهای مدل برای تصمیم پزشک:</p>
                <ul className="list-inside list-disc">
                  {learned.suggestions.map((x) => (
                    <li key={x.id}>{x.textFa} <span className="text-[var(--dim)]">({x.evidenceFa})</span></li>
                  ))}
                </ul>
              </div>
            )}
          </Card>

          <Card>
            <h3 className="mb-2 text-lg font-bold">غذاهای پرچرب و بالا رفتن دیررس</h3>
            <p className="mb-2">
              وعده پرچرب/پرپروتئین: {fa(stats.fatProtein.highMeals)}؛
              اندازه‌گیری دیررس: {fa(stats.fatProtein.lateChecked)}؛
              بالا رفتن دیررس: {fa(stats.fatProtein.lateHigh)}؛
              میانگین بالا رفتن: {stats.fatProtein.avgLateRise !== null
                ? fa(stats.fatProtein.avgLateRise) : "داده کافی نیست"}؛
              پیشنهاد عملی انجام‌شده: {fa(stats.fatProtein.tipDoneMeals)} وعده؛
              چربی/پروتئین نامشخص: {fa(stats.fatProtein.unknownMeals)} وعده.
            </p>
            <ul className="space-y-2">
              {[...stats.fatProtein.episodes].reverse().slice(0, 20).map((ep, i) => (
                <li key={`${ep.atIso}-${i}`} className="border-t border-[var(--border)] pt-2">
                  <span className="font-bold">
                    {formatJalali(ep.atIso)} {tehranTimeFa(ep.atIso)} — {ep.meal}
                  </span>
                  {" "}چربی {ep.fatG !== null ? `${fa(ep.fatG, 1)} گرم` : "نامشخص"}،
                  پروتئین {ep.proteinG !== null ? `${fa(ep.proteinG, 1)} گرم` : "نامشخص"}؛
                  قند {ep.startGlucose !== null ? fa(ep.startGlucose) : "—"}
                  {" ← "}دیررس {ep.lateGlucose !== null ? fa(ep.lateGlucose) : "ثبت نشده"}
                  {ep.lateMinutes !== null ? ` (${fa(ep.lateMinutes)} دقیقه بعد)` : ""}
                  {ep.tipDone ? " — پیشنهاد عملی انجام شد" : ""}
                  {ep.lateHigh ? " — بالا رفتن دیررس" : ""}
                  {ep.itemsFa ? ` — ${ep.itemsFa}` : ""}
                </li>
              ))}
              {stats.fatProtein.episodes.length === 0 && (
                <li>در این بازه غذای پرچرب/پرپروتئین ثبت نشده است.</li>
              )}
            </ul>
          </Card>

          <Card>
            <h3 className="mb-3 text-lg font-bold">خروجی داده خانواده</h3>
            <div className="grid grid-cols-2 gap-3">
              <BigButton soft ariaLabel="دانلود CSV گزارش" onClick={async () => {
                await download("diabetes-log.csv", entriesCsv(rangeEntries), "text/csv;charset=utf-8");
                setNotice("اگر پنجره اشتراک/ذخیره باز شد مقصد را انتخاب کن؛ فایل CSV در Excel هم باز می‌شود.");
              }}>CSV / Excel</BigButton>
              <BigButton soft ariaLabel="دانلود JSON همین بازه" onClick={async () => {
                await download(`diabetes-range-${range}.json`,
                  JSON.stringify({
                    exportedAt: new Date().toISOString(),
                    exportedAtJalali: formatJalali(new Date().toISOString()),
                    incompleteOlderHistory: props.hasMore && range !== "today",
                    settings: s, entries: rangeEntries,
                  }, null, 2),
                  "application/json");
                setNotice("فایل JSON همین بازه آماده شد؛ این پشتیبان کامل نیست و برای بازیابی نیست. پشتیبان کامل از تنظیمات مدیر است.");
              }}>JSON همین بازه</BigButton>
              <BigButton soft ariaLabel="چاپ یا PDF گزارش دکتر" onClick={async () => {
                await download("gozaresh-doctor.html", doctorHtml(), "text/html;charset=utf-8");
                setNotice("اگر پنجره اشتراک/ذخیره باز شد مقصد را انتخاب کن؛ فایل چاپی A4 را باز کن و از چاپ، PDF ذخیره کن.");
              }}>چاپ A4 / PDF</BigButton>
              <BigButton soft ariaLabel="کپی متن گزارش دکتر" onClick={async () => {
                const ok = await shareText("گزارش پزشک", doctorText());
                setNotice(ok ? "متن گزارش کپی/اشتراک‌گذاری شد." : "کپی انجام نشد.");
              }}>متن گزارش</BigButton>
            </div>
            <p className="mt-2 text-sm text-[var(--dim)]">
              JSON بالا فقط همین بازه است، نه پشتیبان کامل. پشتیبان کامل و بازیابی از تنظیمات مدیر انجام می‌شود و رکورد تکراری نمی‌سازد.
            </p>
          </Card>
        </div>
      )}
    </div>
  );
}
