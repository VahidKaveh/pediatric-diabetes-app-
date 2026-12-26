/* Persian food search ranking.
   The exact word comes first, then foods starting with it, then derivatives
   and related items: searching «شیر» puts شیر ساده at the very top, شیرموز
   and شیربرنج below it, and شیرینی/شیره/سرشیر further down. Arabic ي/ك,
   ZWNJ vs space, diacritics and common synonyms are normalized away. */

export interface SearchableFood {
  id: string;
  name_fa: string;
  category_fa: string;
}

const FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹";

export function normalizeFa(s: string): string {
  return s
    .replace(/[يى]/g, "ی").replace(/ك/g, "ک").replace(/ة/g, "ه")
    .replace(/ؤ/g, "و").replace(/[إأآ]/g, "ا").replace(/ۀ/g, "ه")
    .replace(/[ً-ٰٟ]/g, "").replace(/ـ/g, "")
    .replace(/[‌‍]/g, " ")
    .replace(/[۰-۹]/g, (d) => String(FA_DIGITS.indexOf(d)))
    .replace(/[٠-٩]/g, (d) => String("٠١٢٣٤٥٦٧٨٩".indexOf(d)))
    .replace(/[/()،:؛\-–—+]/g, " ")
    .toLowerCase().replace(/\s+/g, " ").trim();
}

export const SEARCH_SYNONYMS: Record<string, string[]> = {
  "اوریو": ["بیسکویت کرم دار"],
  "کوکا": ["نوشابه"], "کوکاکولا": ["نوشابه"], "پپسی": ["نوشابه"],
  "ابمیوه": ["اب پرتقال", "اب سیب", "اب انگور"],
  "اب میوه": ["اب پرتقال", "اب سیب", "اب انگور"],
  "مویز": ["کشمش"], "قیسی": ["برگه زردالو"],
  "پاستیل": ["ابنبات"], "نیمرو": ["تخم مرغ"],
  "سوپ": ["اش"], "نودل": ["ماکارونی"], "اسپاگتی": ["ماکارونی"],
  "لاته": ["قهوه"], "هات چاکلت": ["شیر کاکائو"],
  "لبو": ["سیب زمینی اب پز"], "اناناس": ["چیپس میوه خشک"],
  "البالو": ["البالو خشک", "البالو پلو"],
  "کم چرب": ["کم چرب"], "تخم مرغ اب پز": ["تخم مرغ"],
};

/* For a bare common word the plain everyday food must come first,
   not the shortest-named variant (audit A M-10). */
const PREFERRED_FIRST: Record<string, string> = {
  "پنیر": "plain-cheese", "ماست": "yogurt-small", "چیپس": "chips",
  "مرغ": "chicken", "سبزی": "sabzi-khordan", "سالاد": "shirazi-salad",
  "کدو": "zucchini", "جو": "barley-bread", "بادام": "almond",
  "شیر": "milk", "نان": "sangak", "برنج": "cooked-rice",
  "تخم مرغ": "egg", "اب": "water", "چای": "unsweetened-tea",
  "نوشابه": "diet-soda",
};

/* Suffixes that turn the searched word into a different food (شیرینی، شیره،
   شیرمال، شیرازی): those rank below the food itself. */
const DERIVATIVE_SUFFIXES = ["ینی", "ه", "مال", "ازی", "ین", "ک", "چه"];

function tokenScore(words: string[], segments: string[], token: string): number {
  if (segments.some((seg) => seg === token)) return 0;
  const first = words[0] ?? "";
  if (first === token) return 1;
  if (first.startsWith(token)) {
    return DERIVATIVE_SUFFIXES.includes(first.slice(token.length)) ? 4.5 : 2;
  }
  let best = Infinity;
  for (const w of words) {
    const inWithout = segments.some(
      (seg) => seg.startsWith("بدون ") && seg.split(" ").includes(w));
    const penalty = inWithout ? 3 : 0;
    if (w === token) best = Math.min(best, 3 + penalty);
    else if (w.startsWith(token)) {
      best = Math.min(
        best, (DERIVATIVE_SUFFIXES.includes(w.slice(token.length)) ? 5.5 : 4) + penalty);
    } else if (token.length > 2 && w.includes(token)) {
      best = Math.min(best, 6 + penalty);
    }
  }
  return best;
}

/** Lower is better; Infinity means "not a match". */
export function foodSearchRank(food: SearchableFood, queryNorm: string): number {
  const nameNorm = normalizeFa(food.name_fa);
  const segments = food.name_fa.split(/[/()]/).map(normalizeFa).filter(Boolean);
  const words = nameNorm.split(" ").filter(Boolean);
  const scoreFor = (q: string): number => {
    const tokens = q.split(" ").filter(Boolean);
    if (tokens.length === 0) return Infinity;
    let total = 0;
    for (const token of tokens) {
      const sc = tokenScore(words, segments, token);
      if (!Number.isFinite(sc)) {
        // Last resort: the category name contains the exact word
        // (substring category matches pulled شیرینی‌ها into «شیر»).
        if (normalizeFa(food.category_fa).split(" ").includes(token)) {
          total += 8; continue;
        }
        return Infinity;
      }
      total += sc;
    }
    if (nameNorm === q) total -= 10;
    else if (segments.some((seg) => seg === q)) total -= 9;
    else if (nameNorm.startsWith(`${q} `)) total -= 5;
    return total;
  };
  let best = scoreFor(queryNorm);
  /* Glued spelling (عدسپلو، قورمهسبزی، سیبزمینی) must find the food:
     compare with spaces removed on both sides (audit A M-9). */
  const qNoSpace = queryNorm.replace(/ /g, "");
  if (qNoSpace.length >= 3) {
    const nameNoSpace = nameNorm.replace(/ /g, "");
    if (nameNoSpace === qNoSpace) best = Math.min(best, -8);
    else if (segments.some((seg) => seg.replace(/ /g, "") === qNoSpace)) {
      best = Math.min(best, -7);
    } else if (nameNoSpace.startsWith(qNoSpace)) best = Math.min(best, 0.5);
    else if (nameNoSpace.includes(qNoSpace)) best = Math.min(best, 2.5);
  }
  if (PREFERRED_FIRST[queryNorm] === food.id) best = Math.min(best, -6);
  (SEARCH_SYNONYMS[queryNorm] ?? []).forEach((alt, i) => {
    const altNorm = normalizeFa(alt);
    const sc = scoreFor(altNorm);
    const direct = nameNorm === altNorm || nameNorm.startsWith(`${altNorm} `)
      || segments.some((seg) => seg === altNorm || seg.startsWith(`${altNorm} `));
    if (Number.isFinite(sc) && direct) {
      best = Math.min(best, -4 + i + Math.max(0, sc) * 0.01);
    }
  });
  const firstToken = queryNorm.split(" ")[0] ?? "";
  if (firstToken !== queryNorm) {
    for (const alt of SEARCH_SYNONYMS[firstToken] ?? []) {
      best = Math.min(best, scoreFor(normalizeFa(alt)) + 0.5);
    }
  }
  return best;
}

/** Ranked matches for a raw (unnormalized) query, best first. */
export function searchFoods<T extends SearchableFood>(foods: T[], rawQuery: string): T[] {
  const q = normalizeFa(rawQuery);
  if (!q) return [];
  return foods
    .map((f) => ({ f, rank: foodSearchRank(f, q) }))
    .filter((x) => Number.isFinite(x.rank))
    .sort((a, b) => {
      if (a.rank !== b.rank) return a.rank - b.rank;
      if (a.f.name_fa.length !== b.f.name_fa.length) {
        return a.f.name_fa.length - b.f.name_fa.length;
      }
      return a.f.name_fa.localeCompare(b.f.name_fa, "fa");
    })
    .map((x) => x.f);
}

export interface FrequentFoodEntry {
  kind: string; occurredAt: string;
  payload: Record<string, unknown>;
}
export interface FrequentFood {
  foodId: string; factor: number; count: number; lastAtMs: number;
}
/* Child's actual recent foods, used only until the log has its
   own frequency. Last portion is a prefilled default, never fixed. */
export const FREQUENT_SEED_IDS = [
  "barley-bread", "cooked-rice", "estamboli", "chicken", "doogh",
  "cucumber", "mixed-nuts", "egg", "plain-cheese",
];
export function frequentFoods(
  entries: FrequentFoodEntry[], limit = 8,
): FrequentFood[] {
  const byId = new Map<string, FrequentFood>();
  const sorted = [...entries].sort(
    (a, b) => b.occurredAt.localeCompare(a.occurredAt));
  for (const e of sorted) {
    if (e.kind !== "meal") continue;
    const items = Array.isArray(e.payload.items) ? e.payload.items : [];
    const atMs = new Date(e.occurredAt).getTime();
    for (const raw of items) {
      const it = raw as Record<string, unknown>;
      const foodId = typeof it.foodId === "string" ? it.foodId : "";
      const factor = typeof it.factor === "number" && it.factor > 0
        ? it.factor : 1;
      if (!foodId || foodId.startsWith("unknown:")) continue;
      const cur = byId.get(foodId);
      if (cur) cur.count += 1;
      else byId.set(foodId, { foodId, factor, count: 1, lastAtMs: atMs });
    }
  }
  const ranked = [...byId.values()].sort((a, b) =>
    b.count - a.count || b.lastAtMs - a.lastAtMs);
  const out = ranked.slice(0, limit);
  for (const id of FREQUENT_SEED_IDS) {
    if (out.length >= limit) break;
    if (!out.some((x) => x.foodId === id)) {
      out.push({ foodId: id, factor: 1, count: 0, lastAtMs: 0 });
    }
  }
  return out;
}
