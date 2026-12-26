/* Regenerates docs/TEST-MATRIX-fa.md from the scenario matrix.
 * Run from the repo root: bun server/src/generate-test-matrix.ts */
import { SCENARIOS, runScenario } from "./dose-scenarios";

const outcomeFa: Record<string, string> = {
  hypo: "افت قند", no_separate: "نزن، لازم نیست", normal: "این‌قدر بزن",
  recheck: "اول قند را دوباره بگیر", ask: "از مدیر بپرس",
};
const mealFa: Record<string, string> = {
  breakfast: "صبحانه", lunch: "ناهار", dinner: "شام", snack: "میان‌وعده",
};

const rows = SCENARIOS.map((s) => {
  const r = runScenario(s);
  const pass = r.outcome === s.expectedOutcome && r.suggestedUnits === s.expectedUnits;
  const history = s.elapsedH === null || s.prevUnits <= 0
    ? "نامشخص"
    : `${s.prevUnits} واحد، ${s.elapsedH} ساعت پیش`;
  const flags = [
    s.activity ? "فعالیت" : "", s.illness ? "بیماری" : "",
    s.highFatProtein ? "چرب/پروتئینی" : "",
    s.hasUnknownCarbs ? "نامشخص" : "",
    s.trend === "falling" ? "روند کاهشی" : "",
  ].filter(Boolean).join("، ") || "—";
  return `| ${s.name} | ${mealFa[s.meal]} | ${s.glucose} | ${s.carbsG} | ${history} | ${flags} | ${outcomeFa[s.expectedOutcome]} ${s.expectedUnits} | ${outcomeFa[r.outcome]} ${r.suggestedUnits} | ${pass ? "قبول" : "رد"} |`;
});

const doc = `# ماتریس تست موتور محاسبه

تولید خودکار از \`server/src/dose-scenarios.ts\` با
\`bun server/src/generate-test-matrix.ts\`؛ همان سناریوها در
\`server/src/dose-engine.test.ts\` به‌صورت خودکار assert می‌شوند
(همراه با پیمایش کامل ۱۰ قند × ۹ کربوهیدرات × ۶ فاصله × ۳ دوز قبلی
= ۱۶۲۰ حالت و قواعد ثابت: دوز منفی هرگز و افت زیر ۷۰؛ سابقه نامشخص
معمولاً «از مدیر بپرس» است، با استثنای میان‌وعده کوچکِ وعده‌بعدی‌نزدیک
طبق قاعده تأییدشده؛ قند بالا حساب معمولی است مگر فاصله از تزریق قبلی
کمتر از ۶۰ دقیقه باشد که «از مدیر بپرس» می‌شود).

تنظیمات مبنای ماتریس: ضریب نمونه خنثی ۱٫۰ همه وعده‌ها (فیکسچر تست، نه دستور پزشک)، اصلاحی بالای ۱۵۰ با
فرمول (قند−۱۵۰)÷۱۰۰×ضریب، گردکردن پایین زیر مرز و بالا بالای مرز،
افت زیر ۷۰، قاعده میان‌وعده پیش‌فرض (مدت اثر ۴ ساعت، کم‌کردن
انسولین فعال). عددها از تنظیمات مدیر خوانده می‌شوند و در موتور
هاردکد نیستند؛ این جدول فقط با این تنظیمات معتبر است.

| سناریو | وعده | قند | کربوهیدرات (گرم) | تزریق قبلی | وضعیت | خروجی مورد انتظار (واحد) | خروجی واقعی (واحد) | نتیجه |
|---|---|---|---|---|---|---|---|---|
${rows.join("\n")}

مواردی که در تست واحد نیست و در سرور اعمال می‌شود: محافظ دوز تکراری
اتمیک در SQL (ارسال هم‌زمان دو گوشی هر دو قبول نمی‌شوند)، ثبت دستی
گذشته با ساعت تهران و گروه‌بندی روز تهران نزدیک نیمه‌شب
(\`tehranDayKey\` در تست)، غذای برچسبی و صفر صریح و نامشخص در
اعتبارسنجی سرور (بازسازی جمع واحد غذا از خود اقلام).
`;

await Bun.write("docs/TEST-MATRIX-fa.md", doc);
console.log(`wrote docs/TEST-MATRIX-fa.md (${SCENARIOS.length} scenarios)`);
