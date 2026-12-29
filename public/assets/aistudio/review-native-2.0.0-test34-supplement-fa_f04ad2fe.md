# گزارش تکمیلی بازبینی سخت‌گیرانهٔ ۲.۰.۰-native-test34

**مخزن:** `VahidKaveh/pediatric-diabetes-app-` — شاخهٔ `main` — HEAD `4d5a4c62a12d` (`4d5a4c62a12d…`)، `versionName = 2.0.0-native-test34`، `versionCode = 64`، بستهٔ `ir.ckar.diabetesapp`.
**بازه:** یک کامیت خطی روی test33 (`b86eb9c0d66e`): `4d5a4c62a12d` «fix(test34): review fixes, basal low rule, deferred correction, fast sync, in-app update» (۲۹ دسامبر ۱۲:۲۱ تهران) — ۴۴ فایل، +۱۶۸۲/−۳۴۱. ۸۲ فایل `main`، ۴۵ فایل تست (تازه: `Test34FixesTest.kt`)، **۴۰۷ `@Test`** (test33: ۳۹۷).
**سرور:** `server/src`، `client/src`، `docs/` و `drizzle/` بایت‌به‌بایت همان test33/test13 مانده‌اند (`diff -rq` خالی). پس سرور مرجع هنوز گردکردن جهت‌دار و اسکیمای قدیمی (`settingsSchema`) را دارد.
**روش:** چهار بازبینی مستقل روی اسنپ‌شات یخ‌زده (`gh34/pristine/c34`): محاسبات و ایمنی دوز، بک‌اند/همگام‌سازی/حریم خصوصی، هوشمندی، UI/UX و پلتفرم. Kotlin در این محیط کامپایل/اجرا نشد (JDK/Android SDK نیست)؛ هر ادعای کامپایلی/دستگاهی با آن برچسب آمده. handlerهای واقعی `server/src/actions.ts` روی SQLite درون‌حافظه با bun پروب شدند و `RoutineLearning` به پایتون پورت شد. پروب‌ها در `scratch/s34-{calc,backend,smart,uiux}/`.

این فایل فقط چکیده و جدول یکپارچهٔ اقدام است؛ جزئیات با نقل کد و خروجی پروب در چهار گزارش آمده: `s34-calc.md` (۲۰۲ خط)، `s34-backend.md` (۳۲۰)، `s34-smart.md` (۳۱۱)، `s34-uiux.md` (۲۴۴).

---

## حکم

**آماده نیست — و مثل test33 هنوز بیلد نمی‌شود.** test34 چند چیز مهم را واقعاً بست (گزارش پزشک دیگر «نزدم/تأییدنشده» را انسولین نمی‌شمارد، گیت شب ۲۲:۳۰–۰۴:۵۹، حذف «یادآوری محمد» از صفحهٔ قفل، `useFixedCoefficient`، `actualReason` ویرایش، تک‌پول همگام‌سازی، رفع `hypoInProgress`، قید فاصله‌ها، نشان‌دادن پیشنهاد ANALYSIS و سوییچ‌های یادگیری، حفظ کلیدهای حذف‌شدهٔ سرور در pull، رانر تست خودکشف)، ولی چهار چیز عوض نشده و چند رگرسیون تازه آمده:

1. **بیلد (C33-02 / U33-01، بحرانی، باز):** فونت‌های `vazirmatn_regular/medium/bold` در `Theme.kt:123-127` و `ReportExporter.kt:106,109` ارجاع دارند ولی `app/src/main/res/font/` و هیچ `.ttf/.otf` در gh34 نیست → `Unresolved reference: font`؛ چون `run-unit-tests.sh` اول `:app:compileDebugUnitTestKotlin` را اجرا می‌کند، هیچ‌یک از ۴۰۷ تست هم اجراشدنی نیست.
2. **گردکردن (C33-01، بحرانی، باز):** `roundDoctor` «نزدیک‌ترین» و سرور جهت‌دار؛ handler-run روی test34: رد شدن ۳۵٫۹٪ وعدهٔ اصلی، ۳۸٫۱٪ میان‌وعده، ۴۵٫۶٪ اصلاحی، ۵۵٫۸٪ subtract و ۶۱٫۶٪ ادغام+subtract؛ `g=316 REJECT`، `g=250 OK`. تصمیم فاز-۰ (پورت به سرور یا برگشت چهار نقطهٔ Kotlin) هنوز گرفته نشده.
3. **پیام خانواده (B33-01، بحرانی، نیمه‌باز):** مسیر آفلاین صادق شد، ولی مسیر آنلاین گوشی مالک هنوز `updateSettings` با `familyMessages` می‌زند؛ سرور `ok:true` می‌دهد و کلید را می‌اندازد؛ UI «ارسال شد» می‌گوید، ردیف تاریخچه می‌سازد و `settingsUpdatedAt` جلو می‌رود (CAS گوشی دیگر می‌شکند). گوشی هدف هرگز پیام را نمی‌بیند.
4. **قاعدهٔ تازهٔ «قند زیر ۸۰ ⇒ پایهٔ امروز −۱» (C34-04 / S34-01، مهم/بحرانی):** حالا خودکار و بی تأیید مدیر روی **هر** قند زیر ۸۰ امروز (نه فقط ناشتا؛ حتی بعد از وعده یا انسولین سریع) در کارت خانه، اعلان آلارم و ثبت تیرکشن اعمال می‌شود؛ با متن دستور روی صفحه (`AppController.kt:1054` «ناشتای زیر ۸۰») و doc («فقط پیشنهاد، با تأیید مدیر») نمی‌خواند و اگر پایه ساعت ۱۱ تزریق و ثبت‌نشده باشد، قند پایین ۱۴ → ثبت «۲۰» به‌جای «۲۱» و گزارش اشتباه به پزشک (`DoctorTitration.kt:203-258`, `AppController.kt:517-522, 2612-2629, 2706-2717`).
5. **«به‌روزرسانی درون‌برنامه‌ای» بی‌منبع داده (B34-01 / C34-07 / S34-14):** دانلودر از نظر امنیتی درست است (https، sha256، نام بسته، versionCode، گواهی امضا، FileProvider، `REQUEST_INSTALL_PACKAGES`)، ولی `appUpdate` نه در `settingsSchema` سرور است نه جایی نوشته می‌شود؛ `getState` strip می‌کند و pull هم نگه نمی‌دارد → کارت «نسخه تازه» هرگز ظاهر نمی‌شود.
6. **«همگام‌سازی سریع» دلتا نیست (B34-02 / U34-09):** همان پول کامل `getState` (limit=1000 + ۱۰۰ ردیف `settingsHistory`) هر **۱۵ ثانیه** (به‌جای ۱۲۰) با `store.upsert` همه‌چیز و `refreshAll`/`scheduleAlarms`/ویجت، بی‌تشخیص تغییر: پروب [9] ۴۷۰KB/پول ≈ **۱۰۸MB در ساعت**؛ بدون `NET_CAPABILITY_VALIDATED`.
7. **رگرسیون‌های تازهٔ test34:** گیت شب ۲۲:۳۰–۰۴:۵۹ در مسیر «اصلاحی دو ساعت بعد غذا» اعمال نشده (شام ۲۱:۳۰ + خواندن ۲۳:۳۰ g=316 → `inject/2` در حالی که standalone همان لحظه `blocked`؛ C34-01)؛ هر کارت Inject یک پیش‌نویس محلی می‌سازد که با ساعت دستی گذشته `dueAt` را در گذشته می‌گذارد و ۳ ثانیه بعد آلارم «انسولین را زدی؟» شلیک می‌کند (C34-02) و Back از نتیجه برای همان میان‌وعده `ASK`/بن‌بست می‌سازد (C34-03 / U34-02)؛ پیش‌نویس‌های pending در یادگیری روتین/آلارم قبل وعده/`nextMealUnlogged`/گزارش پزشک چکه می‌کنند (S34-02)؛ سوییچ تازهٔ «اعمال یادگیری روی دوز میان‌وعده» مسیر `applyToDose` را زنده کرد که سرور اختلاف >۰٫۰۰۱ را رد می‌کند و پورت Kotlin با `learning.ts` اثبات نشده (S34-03)؛ حذف پس از رمز مدیر داخل `launchBusy` است و `busyGuard` همان `true` → بی‌صدا بی‌اثر (B34-04)؛ دکمهٔ «ده دقیقه دیگر می‌زنم» در مسیر اصلاحی از صفحهٔ قند مرده است (U34-01).
8. **حریم خصوصی:** هیچ‌کدام از R33ها بسته نشد؛ تازه: `Test34FixesTest.kt:158-163` («Live witness shape») اعداد واقعی رویداد خانواده را عمومی کرده (۶۴@۰۳:۱۰، ۸۹@۰۳:۲۶، پایه ۲۲→۲۱، ۲۴۰ با ۱٫۷)؛ ۳۱۶ و ۲۰۲۶-۱۲-۲۸ همچنان در ۳۹/۱۱۵ خط؛ `keystore.properties@bca1306`، `STATE-fa@9367e6` و `source-texts@9587aa` هنوز raw ۲۰۰؛ `.tsbuildinfo.server` و `client/src/source-snapshot` در HEAD؛ هر دو مخزن public و ۱۷۰ کامیت با ایمیل شخصی. (R34-01/R34-02)

---

## چه چیزی در test34 واقعاً بهتر شد

| مورد | شاهد |
|---|---|
| گزارش پزشک فقط انسولین واقعاً تزریق‌شده را می‌شمارد (C33-07/S33-01/U33-05) | `DoctorReport.kt:72-77,118,121-124,224-225` (`givenUnits` فقط `status=="injected"`؛ `basal` فقط `done`)؛ پرت [5] |
| پنجرهٔ «دو ساعت بعد غذا» ۹۰–۱۵۰ یکدست و برچسب خواب یادگرفته‌شده (C33-08/C33-09) | `NextStep.kt:337`؛ `AppController.kt:2630-2635`؛ `Alarms.kt:728-729,924-925` |
| گیت شب ۲۲:۳۰–۰۴:۵۹ + میان‌وعدهٔ صفر واحد (C33-04) و `hypoInProgress` در هر دو اصلاحی (C33-13) | `StandaloneCorrection.kt:24-29,78-92`؛ `SnackRule.kt:370-373`؛ `PostMealCorrection.kt:104-110` |
| اعلان `advice` از sweep کهنه معاف شد (C33-06)؛ متن «قند خیلی بالا» بی‌عدد (C33-05) | `AlarmFollowUp.kt:206-216`؛ `AlarmScheduler.kt:174-181`؛ `AppController.kt:2466-2470` |
| `fixedCoefficient` فقط با `useFixedCoefficient` برنده است (C33-11/B33-06) | `SettingsCodec.kt:40-49`؛ تست `fixedCoefficientOnlyWhenUseFixed` |
| تک‌پول همگام‌سازی + `syncMutex` (B33-05)؛ `actualReason` در ویرایش (B33-03)؛ `deleteFailed` ردیف synced (B33-04) | `AppController.kt:4740-4795, 3889-3905, 4621-4677` |
| صف بی‌PIN پیام خانواده حذف و متن‌ها صادق شد (B33-01 نیمه)؛ «یادآوری قند» به‌جای نام کودک (R33-01) | `AppController.kt:5265-5346,5400-5415`؛ `AlarmNotifications.kt:75,162` |
| کلیدهای حذف‌شدهٔ سرور در pull نگه داشته می‌شوند: `routineLearning`، `familyMessages`، `educationProgress`، `bypassSilentDnd`، لغو رضایت AI (S33-02 نیمه، B33-07/08/09) | `AppController.kt:5076-5113` |
| تحلیل AI پیشنهادها را نشان می‌دهد و accept/reject می‌کند؛ سوییچ‌های یادگیری و نمایش `learningSuggestion` (S33-04/S33-10) | `AppController.kt:1091-1130, 5544-5595, 5600-5645`؛ `ManagerScreens.kt:602-630, 760-810` |
| تست‌های پویا (کشف خودکار کلاس‌ها، ۴۰ کلاس + `DomainGoldenTestsKt`، بدون کاهش پوشش) و ۱۰ `@Test` تازه | `tools/run-unit-tests.sh:19-31`؛ `Test34FixesTest.kt` |

---

## جدول یکپارچهٔ اقدام (فازبندی‌شده برای ایجنت)

جزئیات هر شناسه، محل دقیق خطوط، کار خواسته‌شده و معیار پذیرش/تست در فایل همان بازبینی است (`C34-*` در `s34-calc.md`، `B34-*`/`R34-*` در `s34-backend.md`، `S34-*` در `s34-smart.md`، `U34-*`/`D34-*` در `s34-uiux.md`).

### فاز ۰ — تصمیم‌هایی که فقط پزشک/خانواده می‌گیرد (قبل از کد)

| تصمیم | گزینه‌ها | اثر |
|---|---|---|
| گردکردن (C33-01) | الف) سرور به `roundDoctor` («نزدیک‌ترین»، نیم فقط قند>۱۸۰ بالا) پورت و deploy شود؛ ب) چهار نقطهٔ Kotlin به جهت‌دار برگردند و گلدن‌ها اصلاح شوند | تا این یکی سند نشود، هر دور ۲۹–۶۲٪ دوزها در سرور رد می‌شود |
| قانون «قند زیر ۸۰ ⇒ پایه −۱» (C34-04/S34-01) | آیا واقعاً شامل هر قند پایین امروز است یا فقط ناشتا/چک ۰۳:۰۰؟ و آیا خودکار روی ثبت تیرکشن بنشیند یا فقط پیشنهاد مدیر باشد؟ | متن دستور روی صفحه و doc الان با کد نمی‌خوانند |
| سوییچ `applyToDose` یادگیری (S34-03) | تا اثبات تطابق `Learning.kt` با `learning.ts` بسته بماند یا تست/هارنس ساخته شود | روشن‌کردنش ثبت میان‌وعده را در صف FAILED می‌نشاند |
| قید فاصله‌های روتین (S34-04) | فاصلهٔ حداقلی bedtime–night–fasting | الان bedtime ۰۰:۳۰ + چک ۰۳:۰۰ مجاز است |
| توزیع به‌روزرسانی (B34-01/C34-07) | منبع امضاشدهٔ `appUpdate` روی سرور یا حذف موقت قابلیت | الان قابلیت مرده است |

### فاز ۱ — Kotlin: بلوکرها و مهم‌ها (بدون نیاز به سرور)

| شناسه | شدت | خلاصه | معیار باز |
|---|---|---|---|
| C33-02/U33-01 | بحرانی | فونت‌های `vazirmatn_*` را در `res/font` اضافه کن (یا ارجاع‌ها را بردار) تا بیلد و ۴۰۷ تست اجرا شوند | `:app:compileDebugUnitTestKotlin` موفق |
| C34-04/S34-01 | مهم/بحرانی | قانون پایهٔ کم: متن/سند/امضا؛ ثبت همان عددی که نمایش داده شد؛ نه بازمحاسبهٔ لحظهٔ ثبت | تست‌های `basalLowRule…`، `recordedBasalEqualsShownBasal…` |
| C34-01 | مهم | گیت شب ۲۲:۳۰–۰۴:۵۹ را به `decidePostMealCorrection` هم بده (شام ۲۱:۳۰ + خواندن ۲۳:۳۰ g=316 → `blocked`) | `postMealCorrectionBlockedAtNight` |
| C34-02/S34-02 | مهم | مبدأ آلارم draft تأیید را `decidedAt` بگیر نه `occurredAtMs` دستی؛ draft از یادگیری/آلارم/گزارش کنار بماند | `upcomingAlarms` ≥ now+14m؛ تست چکه‌نکردن draft |
| C34-03/U34-02 | مهم | draft همان تصمیم در بازمحاسبه مستثنا یا با Back بسته شود؛ ردیف pending orphan نساز | `backThenFixSnackQuantityGetsUpdatedDose` |
| U34-01 | بالا | `onDefer` و انتخابگر ساعت واقعی در مسیر اصلاحی از `Destination.RESULT` وصل شوند | دکمهٔ «ده دقیقه دیگر می‌زنم» آنجا دوز را به‌روز کند |
| B34-04 | بالا | حذف پس از رمز مدیر: `deleteEntryFromLog` بیرون `launchBusy` یا اجرای پس از `unlockManager` | تست `deleteAfterManagerPinDeletes` |
| S34-03 | بالا | تا اثبات پاریتی، روشن‌کردن `applyToDose` بسته؛ اختلاف `snackBiasUnits` (۱٫۰/۱٫۲) رفع یا TODO/تست | هارنس TS/Kotlin روی همان fixture |
| B34-02/U34-09 | بالا | «fast sync» واقعاً دلتا (یا polling هوشمند با NET_CAPABILITY_VALIDATED و تشخیص تغییر؛ بازگشت به ۱۲۰ ثانیه) | پول <۵۰KB/h در حالت بی‌تغییر |
| B34-01/C34-07 | بالا | اگر فاز ۰ به سرور نرسید، دکمه/کارت به‌روزرسانی را از UI بردار | کارت مخفی یا منبع داده واقعی |
| R34-01 | بالا | اعداد واقعی `Test34FixesTest` و ۳۱۶/۲۰۲۶-۱۲-۲۸ از مخزن پاک؛ تاریخ/اعداد مصنوعی | grep تمیز؛ مخزن public تمیز |
| C34-05 | متوسط | ردیف اصلاحیِ ادغام‌شده تا رفع گردکردن `LOCAL_ONLY` بماند یا پس از رفع ارسال شود | handler `OK` برای g=316 |
| C34-06/B34-03/S34-10 | متوسط | `fastingWindowMigrated` در سرور پذیرفته یا مهاجرت یک‌باره؛ `applyBackupSettings` کلیدها را نگه دارد | `fasting0730SurvivesPull` |
| B34-05 | متوسط | گیت کلاینت حذف `meal pending` را هم manager-only کند (سرور این کار را می‌کند) | تست `deletePendingMealNeedsManager` |
| S34-04/S34-05 | متوسط | قید `FASTING→BREAKFAST` فانتوم؛ قید bedtime/night؛ هیسترزیس پینگ‌پنگ | شبیه‌سازی T1–T7 |
| S34-11/S34-12 | متوسط | ادعای «ارسال شد» و «فقط به گوشی انتخاب‌شده می‌رسد» تا تحویل واقعی نمی‌رسد؛ `educationProgress` همگام‌سازی | متن یا کارکرد یکی شود |
| U34-06/07/08 | متوسط | به‌روزرسانی: ریدایرکت HTTPS، قفل دکمه/تک‌دانلود، پیشرفت و پیام یکدست | تست‌های گیت نسخه |
| C34-08..12، B34-06..11، R34-03/04، S34-06..09/13..18، U34-03..05/10..15 | متوسط/کم | بقیۀ موارد جدول‌های تفصیلی (ریدایرکت، متن‌ها، تست‌ها، حذف کد مرده) | معیار هر ردیف در فایل مربوطه |
| D34-06 + حذف‌های باز D33 | کم | حذف کد/فیلد مرده (`labelSampleEvents`، `NON_URGENT_PRE_FI…`، دیالوگ‌ها و رشته‌های بی‌استفاده) | grep خالی |

### فاز ۲ — سرور (نیاز به deploy)

| شناسه | شدت | خلاصه |
|---|---|---|
| C33-01/S33-20 | بحرانی | تصمیم گردکردن؛ در گزینهٔ الف سرور `roundDoctor` |
| B33-01 | بحرانی | اکشن/کلید `familyMessages` در `settingsSchema` و تحویل واقعی بین گوشی‌ها |
| B34-01/S34-14 | بالا | اکشن `latestAppUpdate`/کلید `appUpdate` امضاشده |
| B34-03/C34-06/S34-10 | متوسط | پذیرش `fastingWindowMigrated`، `routineLearning`، `educationProgress`، `alarms.bypassSilentDnd` |
| S34-07/S34-08 | متوسط/کم | `decideAnalysisSuggestion` از `updateLearningState`؛ `aiPending` |
| B34-02 | بالا | دلتای واقعی `getState` برای ۱۰۸MB/h |

### فاز ۳ — حریم خصوصی و بهداشت مخزن (کار خودت)

| کار | وضعیت زنده ۲۹ دسامبر |
|---|---|
| چرخش رمز/کلید keystore امروز | انجام نشده |
| خصوصی‌کردن `pediatric-diabetes-app-` و `VahidKaveh/Diabet` (یا حذف Diabet) | هر دو public (۱۷۰ کامیت با ایمیل شخصی) |
| پاک‌سازی `keystore.properties`/`STATE-fa.md`/`source-texts.ts` از تاریخچه (orphan یا filter-repo + تیکت GitHub) | raw در `bca1306b69` (۲۴۳B)، `9367e61b59` (۱۰٬۷۰۹B)، `9587aa4cc9` (۲۶٬۵۱۲B) هنوز ۲۰۰ |
| حذف `.tsbuildinfo.server` و `client/src/source-snapshot` از HEAD | هنوز هست (۱۶۵KB / ۱۰۰ فایل) |
| حذف اعداد واقعی: ۳۱۶، ۲۰۲۶-۱۲-۲۸، ۶۴/۸۹/پایه ۲۲→۲۱/۲۴۰ و «(Vahab)» | ۳۹/۱۱۵ خط + بمب تازهٔ `Test34FixesTest:158-163` |
| به‌روزرسانی ادعاهای نادرست README/SECURITY/ROADMAP | ادعاهای حذف و نسخه هنوز ناقص |

---

## شمارش نهایی

- **C34:** ۰ بحرانی تازه، ۴ مهم، ۳ متوسط، ۵ کم؛ از C33: ۷ رفع کامل، ۹ نیمه، ۶ باز (شامل گردکردن و فونت).
- **B34/R34:** ۱ بحرانی باقی‌مانده (B33-01)، ۵ بالا، ۴ متوسط، ۶ کم.
- **S34:** ۱ بحرانی (S34-01)، ۲ بالا، ۷ متوسط، ۸ کم؛ از S33: ۶ رفع، ۱۲ نیمه، ۴ باز.
- **U34:** ۰ بحرانی تازه (بحرانی همان U33-01 فونت)، ۲ بالا، ۹ متوسط، ۴ کم، ۱ حذف؛ از U33: ۱۴ رفع، ۷ نیمه، ۱۳ باز؛ ۵ حذف باز.
## محاسبات و ایمنی دوز — بازبینی سخت‌گیرانهٔ test34

**مبنا:** اسنپ‌شات `/workspace/work/diabetes-app/gh34/pristine/c34` (`versionName = 2.0.0-native-test34`، `versionCode = 64`، `app/build.gradle.kts:34-35`). نسبت به test33 (`gh33/pristine/pediatric-diabetes-app--b86eb9c0d66e`): ۴۵ فایل تغییر/اضافه؛ `server/src`، `client/` و `docs/` بایت‌به‌بایت دست‌نخورده‌اند (تأیید با `diff -rq`). ۸۲ فایل Kotlin اصلی، ۴۴ فایل تست دارای `@Test`، ۴۰۷ `@Test` (۳۹۷ + ۱۰ در `Test34FixesTest.kt`). **روش:** خوانش خط‌به‌خط diff دامنه/یکپارچگی/پلتفرم/تست؛ به‌روزرسانی پورت TS موتور Kotlin به test34 (`scratch/s34-calc/harness/engine-s34.ts`)؛ اجرای پاریتی/نرخ‌ها با bun (`rates-s34.ts`, `extra-s34.ts`, `handler-sweep-s34.ts`, `probe-s34-extra.ts`) روی **handlerهای واقعی** `server/src/actions.ts` (همان سرور test33) با SQLite درون‌حافظه. **JDK/kotlinc این‌جا نیست؛ Kotlin هرگز کامپایل/اجرا نشده**؛ هر ادعای مربوط به بیلد/دستگاه «تأییدنشده» است. هیچ فایلی در اسنپ‌شات تغییر نکرد.

### حکم

test34 چند مورد مهم test33 را واقعاً بست — گزارش پزشک دیگر «نزدم/تأییدنشده» را انسولین نمی‌شمارد (C33-07)، گیت شب به ۲۲:۳۰–۰۴:۵۹ گسترش یافت و «میان‌وعدهٔ صفر واحد» را هم گرفت (C33-04)، اعلان advice از sweep معاف شد (C33-06)، `hypoInProgress` به هر دو تصمیم اصلاحی آمد (C33-13)، پنجرهٔ برچسب «دو ساعت بعد» با پنجرهٔ اصلاحی یکی شد (C33-09)، خواب یادگرفته در برچسب/آلارم اعمال شد (C33-08) و `fixedCoefficient` دیگر ضریب هر وعده را نمی‌بلعد (C33-11) — و تست‌های `Test34FixesTest` عمدتاً درست‌اند. **ولی هستهٔ گردکردن دست‌نخورده مانده (C33-01، بحرانی): ۳۵٫۹٪/۳۸٫۱٪/۴۵٫۶٪/۵۵٫۸–۶۱٫۶٪ دوزها در handler سرور رد می‌شود و منبع فونت هنوز در مخزن نیست (C33-02، بیلد).** تازه: گیت شب ۲۲:۳۰ در مسیر «اصلاحی دو ساعت بعد غذا» اعمال نشده (C34-01)، هر کارت Inject یک draft محلی می‌سازد که با ساعت دستیِ گذشته آلارم «زدی؟» را فوراً شلیک می‌کند (C34-02) و Back از نتیجه را برای همان میان‌وعده قفل می‌کند (C34-03)، و قانون «قند زیر ۸۰ ⇒ پایه امروز −۱» به هر قند پایین امروز (نه فقط ناشتا) گسترش یافته بی‌آنکه در متن دستور/سند بیاید و ثبت پایه می‌تواند با عددی که نشان داده شد فرق کند (C34-04). **حکم: آماده نیست؛ C33-01، C33-02، C34-01..C34-04 بلوکر/مهم‌اند.**

---

### چه چیزی درست شد (test34)

- **گزارش پزشک (C33-07):** `DoctorReport.kt:72-74,75-77,118,121-124,224-225` — `givenUnits` فقط `status == "injected"`؛ `basal` فقط `status == "done"`؛ `insulinUnits` در گزارش غذا فقط injected. پرت [5]: `basal=null` (بود ۲۱)، `lunch rapid=5` (بود ۱۰)، `correction=3`.
- **پنجرهٔ دو ساعت بعد (C33-09):** `NextStep.kt:337` `90.0..150.0`؛ `Test27RemainingFixesTest.kt:15-33` بازنویسی شد. پرت [3]: صبحانه ۱۰:۰۰ +۱۵۰ → «دو ساعت بعد غذا» + postmeal `inject/1`؛ +۱۵۱..۱۸۱ → «قبل ناهار» + `blocked`.
- **گیت شب ۲۲:۳۰–۰۴:۵۹:** `StandaloneCorrection.kt:24-29` (`isNightCorrectionBlockedMs`)، `78-85`؛ `SnackRule.kt:370-373` (میان‌وعدهٔ صفر واحد). پرت [2]: ۲۲:۳۰/۲۳:۰۰ `blocked`/`ask`؛ ۰۰:۰۰–۰۴:۵۹ `blocked`/`ask`.
- **hypoInProgress (C33-13):** `PostMealCorrection.kt:43,104-110`؛ `StandaloneCorrection.kt:37,86-92`؛ `AppController.kt:2181,2195`؛ پرت [4]: هر دو `blocked/0`.
- **sweep اعلان advice (C33-06):** `AlarmFollowUp.kt:206-216`؛ `AlarmScheduler.kt:174-181` (`postTime/nowMs` پاس داده می‌شود)؛ `Test34FixesTest.adviceNotificationNotSweptAsStaleAlarm`.
- **متن کارت «قند خیلی بالا» (C33-05):** `AppController.kt:2466-2470` عدد فرمول حذف شد.
- **خواب یادگرفته (C33-08):** `AppController.kt:2633-2635` (`lastLearnedTimes["bedtime"] ?: settings.alarms.bedtime.time`)؛ `Alarms.kt:728-731,924-928` (`checkAlarms` با `effAlarms`).
- **`fixedCoefficient` (C33-11):** `SettingsCodec.kt:40-49` فقط وقتی `useFixedCoefficient` روشن است برنده؛ `Test34FixesTest.fixedCoefficientOnlyWhenUseFixed`.
- **صف بی‌pin پیام خانواده (C33-12 نیمه):** `AppController.kt:5320-5333,5400-5406`؛ `Test29ControllerTest:205-221`. کلیدهای حذف‌شدهٔ سرور روی pull از نسخهٔ محلی حفظ می‌شوند: `AppController.kt:5079-5110` (شامل `bypassSilentDnd` و revocation رضایت AI).
- **کانال اعلان advice (C33-15 نیمه):** `AlarmNotifications.kt:143-147` از `channelForKind(kind, sound, vibrate, bypassSilentDnd)`.
- **درخت تست:** `tools/run-unit-tests.sh` کلاس‌ها را از `debugUnitTest` کشف می‌کند (دیگر کلاس rename/new جا نمی‌افتد)؛ ۱۰ `@Test` جدید `Test34FixesTest.kt`.

---

### جدول اقدام برای ایجنت

| شناسه | نوع | شدت | محل (فایل:خط) | کار دقیق | معیار پذیرش/تست |
|---|---|---|---|---|---|
| **C34-01** | اضافه/اصلاح | مهم | `domain/PostMealCorrection.kt:33-44,176-179`؛ `integration/AppController.kt:2175-2196` | گیت شب (`isNightCorrectionBlockedMs` برای `nowMs` و `wallNowMs`) را به `decidePostMealCorrection` هم اضافه کن و متن/`shortFa` هم‌خوان بده؛ یا در `saveGlucoseInternal` اگر `postMealDecision` در پنجرهٔ شب بود آن را BLOCKED کن. امروز شام ۲۱:۳۰ یا ۲۰:۳۰ خواندن ۲۳:۳۰/۲۲:۳۰ با گیت ۲۲:۳۰–۰۴:۵۹ که خود اپ تعریف کرده، اصلاحی خودکار می‌دهد. | تست `postMealCorrectionBlockedAtNight`: شام ۲۱:۳۰ + خواندن ۲۳:۳۰ g=316 → `blocked/0`؛ `extra-s34.out [2]` دیگر `postmeal=inject/2` نداشته باشد؛ شام ۱۹:۳۰ + خواندن ۲۱:۳۰ همچنان `inject`. |
| **C34-02** | اضافه/اصلاح | مهم | `integration/AppController.kt:1997-2026` (`savePendingDraft`)؛ `:2395,3165`؛ `domain/Alarms.kt:742-756`؛ `platform/AlarmFollowUp.kt:119-135` | مبدأ آلارم `confirmInsulin` را «زمان ساخت draft» (`decidedAt`) بگیر نه `occurredAtMs` (ساعت دستیِ گذشته)، یا `dueAt = max(occurredAtMs, decidedAt) + 15m`. امروز هر Inject (test34) draft محلی می‌سازد و با ساعت دستی گذشته `reconcileAlarms` آن را `max(due, now+3s)` می‌گذارد → ۳ ثانیه بعد آلارم فوری «انسولین را زدی؟» روی صفحهٔ نتیجه. | تست: `decideMeal` با `mealManualTimeHhMm = 2h گذسته` → `upcomingAlarms` confirm `atMs >= now+14m` (نه گذشته)؛ مسیر عادی بدون ساعت دستی `now+15m`؛ `deferPendingInsulin` طبق قبل `now+10m`. |
| **C34-03** | اصلاح | مهم | `integration/AppController.kt:1941-1947` (`back` از RESULT)، `:1878-1881` (`navigate HOME`)؛ `:2964-2975` (`pendingInsulin`)؛ `domain/SnackRule.kt:333-339`؛ `domain/DoseEngine.kt:205-208` | draft همان تصمیم را در بازمحاسبهٔ بعدی از `pendingInsulin` مستثنا کن (یا با Back آن را به‌روز/بازنویسی کن، نه ردیف دوم). امروز پس از Back از کارت Inject، `decisionEntryId = null` می‌شود و draft خودِ وعده به‌عنوان «انسولین تأییدنشده» دیده می‌شود: میان‌وعده → `ASK` («یک انسولین ثبت شده ولی هنوز معلوم نیست…»)، وعدهٔ اصلی → دوز درست ولی هشدار کاذب. یعنی «برگشتم مقدار برنج را درست کنم» به بن‌بست می‌رسد مگر از خانه کارت را ببندد. | تست `backThenFixSnackQuantityGetsUpdatedDose`: میان‌وعده ۱ واحد → Back → تغییر مقدار → `Inject` با دوز جدید و بدون هشدار pending؛ تست main meal بدون هشدار کاذب. |
| **C34-04** | اصلاح | مهم | `domain/DoctorTitration.kt:197-258,274-292`؛ `integration/AppController.kt:2612-2628,1054`؛ `:2703-2715` (`recordBasalWithTime`)؛ `README.md:7,13` | (۱) قانون جدید «هر قند کمتر از ۸۰ امروز ⇒ پایه امروز −۱» با متن دستور روی صفحه (`ruleFa:1054`: «ناشتای زیر ۸۰») و README یکی نیست و سند/امضای پزشک ندارد؛ یا فقط ناشتا + چک ۰۳:۰۰ را بگیر یا متن‌ها و سند را به‌روز کن. (۲) ثبت پایه (`recordBasalWithTime`) باید همان عددی را ثبت کند که در کارت/آلارم **نشان داده شد** (یا «عدد واقعی چه بود؟»)، نه بازمحاسبهٔ `effectiveBasal()` در لحظهٔ ثبت: قند ۷۵ ثبت‌شده بین تزریق ۲۲ و ثبت آن، پایه را بی‌صدا ۲۱ ثبت می‌کند. (۳) کمبود: کاهش بعد از ساعت پایه (مثلاً قند ۱۴:۰۰ و پایه ۱۱:۰۰ که ثبت نشده) هم امروز پایه را کم می‌کند. | تست `basalLowRuleDocumentedAndMatchesRuleFa` (متن `ruleFa`/README با شرط کد یکی)؛ تست `recordedBasalEqualsShownBasalAfterLateLow` (کارت ۲۲ → تزریق ۲۲ → قند ۷۵ بعدش → ثبت ۲۲)؛ تست `lowAfterBasalTimeDoesNotReduce` یا سند تصمیم. |
| **C34-05** | اضافه/اصلاح | متوسط | `integration/AppController.kt:3203-3238` (`closeMergedCorrectionRows`، شاخهٔ draft `:3229-3231`)؛ `server/src/actions.ts:1648-1662,990-997` | ردیف اصلاحیِ ادغام‌شده حالا از `savePendingDraft` (LOCAL_ONLY) به `addEntry status=not_injected` صفر-غذا به سرور می‌رود؛ handler با همان واگرایی گردکردن ردش می‌کند: پرت [7] `g=316 → REJECT «عدد نهایی با فرمول تنظیمات نمی‌خواند.»` (g=200 → OK). این یک مسیر نوشتنِ FAILED تازه در صف است. با رفع C33-01 حل می‌شود؛ تا آن‌وقت یا این ردیف را فقط محلی نگه دار یا پس از تأیید گردکردن بفرست. | پس از C33-01: `handler` برای «ادغام‌شده g=316/220/300» `OK`؛ تست `mergedAwayCorrectionNotQueuedOrAccepted`؛ اگر تا آن‌وقت: این ردیف `LOCAL_ONLY`/بدون صف بماند. |
| **C34-06** | اصلاح | متوسط | `integration/SettingsCodec.kt:188-195,295-298`؛ `server/src/actions.ts:123-222` | پرچم `fastingWindowMigrated` که `settingsToMap` می‌نویسد در `settingsSchema` سرور نیست و strip می‌شود (پرت `probe-s34-extra.out`: `getState has fastingWindowMigrated? false`). پس هر pull دوباره `fasting.time == "07:30"` را به `09:00` مهاجرت می‌دهد: اگر مدیر عمداً ناشتا را ۰۷:۳۰ بگذارد، همگام‌سازی بعدی بی‌صدا ۰۹:۰۰ می‌کند. پرچم را در `alarms` سرور بپذیر یا مهاجرت را به یک‌بار (وجودنداشتن تنظیمات قدیمی) مشروط کن. | `probe`: پس از `updateSettings` با `fasting=07:30` و پرچم، `getState` `fasting.time == "07:30"` و `settingsFromMap` همان ۰۷:۳۰ بدهد؛ تست `fasting0730SurvivesPull`. |
| **C34-07** | اصلاح | متوسط | `integration/AppController.kt:907-918,1376-1389`؛ `integration/AndroidPorts.kt:396-530`؛ `server/src/actions.ts:123-222` | گیت نسخه/امنیت نصب خوب است (https اجباری، sha256، packageName، `archiveCode == expectedVersionCode && > appVersionCode()`, مقایسهٔ گواهی امضا با برنامهٔ فعلی، `REQUEST_INSTALL_PACKAGES` در `AndroidManifest.xml:13`، مسیر `updates/` در `file_paths.xml:4`، authority `fileProvider` یکی) — **ولی هیچ جایی `appUpdate` را نمی‌دهد:** `settingsSchema` سرور `appUpdate/apkUrl/sha256/versionCode` را ندارد و strip می‌کند، پس `settingsMap?.obj("appUpdate")` همیشه null و کارت به‌روزرسانی هرگز ظاهر نمی‌شود (بدون تغییر سرور/اکشن توزیع، قابلیت مرده است). یک فیلد/اکشن امضاشده (فقط مدیر) برای انتشار بسته اضافه کن و تکرار گیت را در تست قفل کن. | `probe`: `updateSettings` با `appUpdate` → `getState` همان را برگرداند (یا اکشن `latestAppUpdate`)؛ تست `updateGateRejectsNonHttps/WrongSha/OlderVersion/DifferentSigner`. |
| **C34-08** | اصلاح | کم | `platform/Receivers.kt:70-98` | حذف pre-fire sync برای آلارم‌های غیرفوری: روی گوشی دوم که دفترش عقب است، یادآور عادی (دو‌ساعتگی/ناشتا) حتی اگر گوشی دیگر همان چک را ثبت کرده باشد اول زنگ می‌زند و بعد با sync پاک می‌شود (comment خودش می‌گوید «fire() sync را در صف می‌گذارد که اگر جای دیگر کامل شده dismiss کند»). این عقب‌گرد عمدی از رفتار test33 است؛ اگر می‌ماند در `docs/` ثبت و تست رفتاری اضافه شود. | تست `nonUrgentAlarmFiresThenDismissedAfterSync`؛ سند تصمیم؛ حداکثر یک زنگ اضافه روی گوشی دوم. |
| **C34-09** | اصلاح | کم | `domain/RoutineLearning.kt:431-436` (کد مرده)؛ `:588-634` (بلوک gap) | `labelSampleEvents` ساخته و هرگز استفاده نمی‌شود (warning) — حذف یا استفاده. بلوک gap: (الف) جفت‌ها یک‌بار به ترتیب لیست چک می‌شوند و جابه‌جایی `earlier` در جفت بعدی دوباره‌چک نمی‌شود (مثلاً جابه‌جایی LUNCH برای LUNCH→DINNER می‌تواند BREAKFAST→LUNCH را بشکند)؛ (ب) زمان جابه‌جاشده دوباره به باند ±۶۰ دقیقهٔ مدیر clamp نمی‌شود؛ (ج) `targetMinutes`/`shiftFromManagerMinutes` همگام نمی‌ماند؛ (د) تستی برای این بلوک نیست. | تست `routineGapConstraintRespectsOrderAndBounds` (شامل دو جابه‌جایی زنجیره‌ای)؛ حذف متغیر مرده. |
| **C34-10** | اصلاح | کم | `domain/DoctorReport.kt:78-88,98-110,125-130` | draft محلی (`unconfirmedDraft`, status pending) `trusted` است (Models.kt:116) → روزی که فقط draft دارد هم ردیف جدول می‌سازد و `glucoseBefore/glucoseAfter/night3` قند آن را برمی‌دارند (ستون انسولین درست null است). همچنین `glucoseBefore` جدید (`:81-87`) هر قند GLUCOSE تا ۹۰ دقیقه قبل وعده را برمی‌دارد بدون قید برچسب (ناشتا/قبل غذا). فیلتر `status != "pending"` و محدودکردن fallback به برچسب‌های قبل وعده. | تست `doctorTableIgnoresPendingDraftGlucose`؛ تست `glucoseBeforeFallbackOnlyPreMealLabels`. |
| **C34-11** | اصلاح | کم | `domain/DoctorTitration.kt:76-86` | `mealCoefficientOf` حالا برای وعدهٔ `no_insulin` هم null می‌دهد (قبلاً ضریب وعده شمرده می‌شد): قند دو ساعت بعد وعدهٔ بدون انسولین دیگر به streak ضریب اضافه نمی‌شود — تغییر رفتار بی‌سند؛ کامنت خودش می‌گوید «خواندن بدون وعدهٔ متصل (legacy) با ضریب فعلی شمرده می‌شود» ولی کد `meal == null -> null` است (کامنت با کد نمی‌خواند). تصمیم و سند صریح + یکی‌کردن کامنت/کد. | تست `legacyReadingWithoutLinkedMealCountsAtCurrentCoefficient` (طبق تصمیم) یا اصلاح متن؛ سند تصمیم پزشک/خانواده. |
| **C34-12** | اصلاح | کم | `tools/run-unit-tests.sh:20-28`؛ `app/src/test/.../Test29ControllerTest.kt:317` | نام تست `backFromDosePageCreatesNoEntry` دیگر با آزمونیت نمی‌خواند (حالا draft می‌سازد) و مسیر «Back و بازمحاسبه» را نمی‌آزماید؛ نام/assert را به واقعیت test34 به‌روز کن و تست C34-03 را اضافه کن. | نام و assert هم‌خوان؛ تست‌های `Test34FixesTest` + تست‌های جدید در `run-unit-tests.sh` pass. |

**شمارش C34:** بحرانی ۰؛ مهم ۴ (C34-01..04)؛ متوسط ۳ (C34-05..07)؛ کم ۵ (C34-08..12).

---

### جزئیات هر مورد

#### C34-01 — «اصلاحی دو ساعت بعد غذا» از گیت شب ۲۲:۳۰–۰۴:۵۹ رد می‌شود (مهم)
- **قانون تازه (کامنت خودش):** `StandaloneCorrection.kt:24-29`: «22:30–04:59 Tehran: no automatic correction dose (test34). Bedtime/night checks follow the doctor plan, not a formula dose.»
- **کد:** `decidePostMealCorrection` (`PostMealCorrection.kt:33-44`) پارامتر `hypoInProgress` را گرفت ولی هیچ گیت زمانی ندارد؛ در `AppController.saveGlucoseInternal` (`:2175-2196`) اول `decidePostMealCorrection` اجرا می‌شود و فقط اگر `NONE` بود به `decideStandaloneCorrection` می‌رسد. پس تا وقتی وعدهٔ اصلی در ۹۰–۱۵۰ دقیقهٔ اخیر باشد، گیت شب اصلاً اجرا نمی‌شود.
- **پرت (`extra-s34.out [2]`):**
  - `dinner 21:30, reading 23:30 g=200: postmeal=inject/1 label="دو ساعت بعد غذا" standaloneWouldBe=blocked`
  - `dinner 21:30, reading 23:30 g=316: postmeal=inject/2 … standaloneWouldBe=blocked`
  - شام ۲۰:۳۰ و خواندن ۲۲:۳۰ (شب‌گردانی که test34 «هیچ اصلاحی خودکار نه» تعریف کرده) هم مسیر postmeal دارد.
- **چرا مهم:** دوز `INJECT` در پنجره‌ای که خود اپ تازه بسته اعلام کرده؛ همچنین برچسب ذخیره‌شده «دو ساعت بعد غذا» است و برچسب قبلی «قبل خواب» را دور می‌زند. (server گیت شب اصلاً ندارد؛ S25-C13 باز است.)

#### C34-02 — آلارم «انسولین را زدی؟» با ساعت دستیِ گذشته فوراً شلیک می‌شود (مهم)
- **کد:** `savePendingDraft(payload, atMs)` (`AppController.kt:1997-2026`) ردیف `status="pending"` محلی با `occurredAtMs = atMs` می‌سازد؛ `decideMeal` آن را با `nowMs = resolveManualTimeMs(mealManualTimeHhMm, wallNowMs)` صدا می‌زند (`:2905,3165`) و `saveGlucoseInternal` با `nowMs` دستی (`:2158-2159,2395`).
- `Alarms.upcomingAlarms` (`Alarms.kt:742-756`): `dueAtMs = e.pendingRemindAtMs ?: (e.occurredAtMs + 15*60000)`. `platformAlarms` (`AppController.kt:460-566`) هیچ فیلتر گذشته ندارد. `reconcileAlarms` (`AlarmFollowUp.kt:129-135`) برای occurrence تازه: `triggerAtMillis = max(want.dueAtMs, nowMs + 3_000)` → ۳ ثانیه بعد شلیک.
- **سناریو:** ساعت ۱۵:۰۰ ناهار ۱۳:۰۰ ثبت می‌شود → کارت Inject → `refreshAll()` (`:3178`) → `scheduleAlarms` → ۳ ثانیه بعد آلارم فوری و اعلان «انسولین را زدی؟ تأییدش کن» روی همان صفحه‌ای که هنوز تزریق نکرده. همین برای قند با ساعت دستی و کارت اصلاحی.
- **رفع:** مبدأ = لحظهٔ تصمیم (`decidedAt` در payload) نه `occurredAtMs`؛ یا `pendingRemindAtMs` پیش‌فرض = `max(occurredAtMs, decidedAt) + 15m`. تست: با manual 2h ago هنوز `atMs >= now+14m`.

#### C34-03 — draft محلی، Back و بازمحاسبهٔ همان وعده را می‌بندد (مهم)
- **کد:** `back()` از RESULT (`AppController.kt:1941-1947`) `decisionEntryId=null, pendingMealEntryId=null, pendingPayload=null`؛ `navigate(HOME)` هم همین (`:1878-1881`). ردیف draft در `entries` می‌ماند (تست `Test29ControllerTest:327-336`).
- در `decideMeal` (`:2964-2975`) `pendingInsulin` شامل هر ردیف `meal/pending` است به‌جز `decisionEntryId` و `mergedEntryIdAtStart`؛ چون `decisionEntryId=null`، **خودِّ draft** شمرده می‌شود.
- `DoseEngine` (`:205-208`) برای وعدهٔ اصلی فقط هشدار می‌دهد؛ ولی `SnackRule` (`:333-339`) بلافاصله `ASK` برمی‌گرداند: «یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا نه؛ اول همان را روشن کن…». یعنی برای میان‌وعده (مثل Oreo تست) پس از Back با اصلاح مقدار، دیگر دوز بازمحاسبه نمی‌شود و کاربر باید از خانه کارت را «زدم/نزدم» کند (که آن هم نه زدم و نه نزد را ثبت می‌کند). این با کامنت «Draft stays as pending reminder; a new decision must not overwrite it or bypass the pending gate» نیمه‌سازگار است: گیت نباید خودِ همان تصمیم بازمحاسبه‌شده را بگیرد.
- **رفع پیشنهادی:** در `pendingInsulin` ردیف‌های draft که `occurredAtMs` و `meal` همین تصمیم فعلی را دارند (یا `unconfirmedDraft == true` و هنوز روی RESULT همین وعده‌ایم) مستثنا شوند؛ یا با تغییر مقدار، draft همان وعده به‌روز/حذف شود.

#### C34-04 — قانون «پایهٔ کم» (basal low rule): بی‌سند، متن ناهم‌خوان، و ثبت ناهم‌خوان با نمایش (مهم)
- **کد جدید:** `DoctorTitration.kt:197-258` `effectiveBasalToday`: اگر `rule.enabled` و `base > step` و امروز پایه ثبت نشده و کلید `basal-down:` امروز اعمال نشده و **هر** قند trusted امروزِ `kind ∈ {GLUCOSE, MEAL, HYPO}` (یا `readings`) `< targetLow` باشد → `units = base - step`.
- **پرت [6]:** `night low 64 at 03:00 → reduced=true 21`؛ `low 75 at 09:30 after breakfast (post-meal hypo) → reduced=true 21`؛ `low 79 at 00:10 today → reduced=true 21`؛ `low 75 at 10:05 (بعد از now) → false`؛ `yesterday 23:50 → false`؛ `done basal today → false`؛ `applied key today → false`.
- **ناسازگاری متن/سند:** `AppController.kt:1054` (`ruleFa` روی صفحهٔ دستور پزشک) هنوز: «ناشتای زیر ۸۰: همان روز پایه −۱»؛ `README.md:7,13` هم هیچ قانون پایه‌کم ندارد. قانون کد به هر قند پایین امروز (مثلاً قند دو ساعت بعد ناهار ۷۵، یا قند ۱۰ صبح) و حتی وقتی ساعت پایه گذشته و ثبت نشده گسترش یافته. طبق قاعدهٔ خودت («هیچ ضریب/مرز/عدد دستور پزشک را بی‌سند عوض نکن»)، این یک تغییر قانون پزشکی بی‌امضا است.
- **ثبت ناهم‌خوان:** `recordBasalWithTime` (`:2703-2715`) `val effBasal = effectiveBasal()` را در لحظهٔ دکمهٔ ثبت می‌خواند و `basalUnits/units = effBasal.units` می‌نویسد. سناریو: ۱۱:۰۰ کارت/آلارم «۲۲ واحد» نشان می‌دهد، تزریق ۲۲ انجام می‌شود، ثبت دیر می‌شود؛ در این فاصله قند ۷۵ ثبت می‌شود → ثبتِ پایه **۲۱** می‌شود در حالی که ۲۲ تزریق شده. باید عدد نشان‌داده‌شده (یا ورودی واقعی) ثبت شود.
- **لبه‌های دیگر:** `lowToday` در `titrationProposals` (`:275-284`) برای `readings` شرط `it.atMs <= nowMs` ندارد؛ `effectiveBasalToday` کلید `basal-up` امروز را نمی‌بیند (اگر امروز پایه بالا رفته و همان روز قند پایین ثبت شده، −۱ از مقدار جدید می‌شود)؛ `basalReturnFa` (`AppController.kt:803-821`) با کلید جدید `basal-down:low:<date>:<from>-><to>` کار می‌کند (`segs[2]=date`) ✓.

#### C34-05 — ادغام اصلاحی حالا یک `addEntry not_injected` صفر-غذا به سرور می‌فرستد (متوسط)
- **کد:** `closeMergedCorrectionRows` (`AppController.kt:3203-3238`): به‌جای `updateEntry` (طراحی test33 که ردیف pending را می‌بست)، حالا draft محلی `serverId == null && syncState == LOCAL_ONLY` است → `saveEntryAndQueue(updated)` = `addEntry` با `status = not_injected`, `mergedIntoNextMeal = true`, `dosePurpose = null`, items = water, foodUnits 0.
- **handler:** `insertEntryGuarded` گارد rapid ندارد (status نه injected)، `validateMeal` برای meal با foodUnits 0 فرمول میان‌وعده را دوباره می‌سازد و `finalUnits` را مستقیم مقایسه می‌کند: پرت [7]: `g=316 app suggested=2 → REJECT: عدد نهایی با فرمول تنظیمات نمی‌خواند.` / `g=200 → OK`.
- **اثر:** هر «ادغام با غذا» روی اصلاحی‌ای که گردکردن اپ≠سرور دارد، یک آیتم FAILED تازه در صف می‌سازد (قبلاً در test29/33 ردیفی وجود نداشت). با رفع C33-01 ریشه‌ای حل می‌شود.

#### C34-06 — `fastingWindowMigrated` روی سرور ذخیره نمی‌شود ⇒ ناشتای ۰۷:۳۰ هر sync به ۰۹:۰۰ برمی‌گردد (متوسط)
- `SettingsCodec.kt:188-195`: `if (it.time == "07:30" && m.bool("fastingWindowMigrated") != true) it.copy(time = FASTING_WINDOW_START)`؛ `:295-298`: `out["fastingWindowMigrated"] = true` (کلید سطح‌بالا).
- `server/src/actions.ts:123-222` این کلید را در `settingsSchema` ندارد (Zod پیش‌فرض strip).
- **پرت `probe-s34-extra.out`:** `updateSettings ok: true`، `getState has fastingWindowMigrated? false`، `getState fasting: {"enabled":true,"time":"07:30"}`. پس در pull بعدی `settingsFromMap` پرچم را نمی‌بیند و اگر مدیر ۰۷:۳۰ گذاشته باشد به ۰۹:۰۰ برمی‌گردد.

#### C34-07 — گیت به‌روزرسانی درون‌برنامه‌ای سالم است ولی هیچ کانال انتشار ندارد (متوسط)
- **بخش گیت (بررسی کد، اجرا نشده):** `AndroidPorts.kt:396-404` (`appVersionCode`)؛ `:406-530` (`downloadAndInstallUpdate`): فقط `https`، `instanceFollowRedirects=false`، پاسخ 200..299، سقف ۶۰MB، SHA-256 اجباری، `getPackageArchiveInfo`، `packageName == context.packageName`، `archiveCode == expectedVersionCode && archiveCode > appVersionCode()`، مقایسهٔ SHA-256 گواهی امضای archive با برنامهٔ فعلی (API 28+ `signingInfo.apkContentsSigners`)، `canRequestPackageInstalls` → صفحهٔ اجازه، FileProvider authority `context.packageName + ".fileprovider"` که با `AndroidManifest.xml:78` (`${applicationId}.fileprovider`) و `file_paths.xml:4` (`updates/`) یکی است. `AppController.kt:1376-1389` همان شرط `code <= appVersionCode() → return` را قبل از دانلود تکرار می‌کند؛ `:907-918` کارت را فقط وقتی `code > appVersionCode()` است می‌سازد. `REQUEST_INSTALL_PACKAGES` در manifest هست (`:13`).
- **مشکل:** تنها منبع `settingsMap` خروجی `getState` سرور است و `settingsSchema` سرور `appUpdate/apkUrl/sha256/versionCode` را ندارد؛ `updateSettings` هم آن را strip می‌کند. پس `settingsMap?.obj("appUpdate")` عملاً همیشه null است و این قابلیت با سرور فعلی **هرگز فعال نمی‌شود** (مگر نوشتن دستی در نقشهٔ محلی). یک فیلد امضاشده/اکشن انتشار لازم است؛ ضمناً نمایش دکمه برای همهٔ گوشی‌ها (نه فقط مدیر) است (`HomeScreen.kt:110-117`) که بی‌خطر است چون نصب تأیید سیستم را می‌خواهد.

#### C34-08 — حذف pre-fire sync برای آلارم‌های غیرفوری (کم)
- `Receivers.kt:70-98`: پیش‌تر (test33) برای غیرفوری‌ها تا ۳ ثانیه sync+refresh بود و اگر پس از sync آلارم دیگر خواسته نبود dismiss می‌شد؛ حالا فقط `refreshAlarmsBlocking()` محلی است و `fire(context, stillWanted, id)` حتی اگر گوشی دیگر همان چک را ثبت کرده باشد شلیک می‌کند و بعد `PlatformWorkers.enqueueSync` آن را بالا می‌آورد. برای ایمنی (فوری) این همان رفتار درست test33 است؛ برای غیرفوری یک زنگ اضافه روی گوشی دوم ایجاد می‌شود. اگر پذیرفته شده، در `docs/` ثبت شود.

#### C34-09 — یادگیری روتین: کد مرده و بلوک فاصله (کم)
- `RoutineLearning.kt:431-436`: `val labelSampleEvents = …` ساخته و هیچ‌جا استفاده نمی‌شود (فقط warning کامپایل).
- `:588-634`: جفت‌های فاصله `(FASTING,BREAKFAST,30)`, `(BREAKFAST,LUNCH,120)`, `(LUNCH,DINNER,240)`, `(DINNER,BEDTIME,90)`.
  - شرط `diff < gap && diff > -720` (در `circularDiffMinutes`) شامل diff منفی است؛ اگر `later` واقعاً قبل از `earlier` باشد (مثلاً dinner یادگرفته ۱۲:۰۰ و lunch ۱۳:۰۰) dinner به `lunch+240` (=۱۷:۰۰) پرتاب می‌شود؛ این با drift ±۶۰ از مدیر (`:514-518`) هم‌خوان نیست چون بعد از clamp اعمال شده و دوباره clamp نمی‌شود (`:606-607`, `:622`).
  - جابه‌جایی `earlier` در جفت `(LUNCH,DINNER)` بعد از اینکه `(BREAKFAST,LUNCH)` چک شده، دیگر بازبینی نمی‌شود (ترتیب یک‌باره).
  - `targetMinutes` و `shiftFromManagerMinutes` بعد از جابه‌جایی به‌روز می‌شوند اما `targetMinutes` نه؛ `nextAppliedMap` نوشته می‌شود ✓.
  - تستی برای این بلوک در `Test34FixesTest` نیست.
- **تغییرات دیگر (سالم):** `:281-296` `shareNear` (ضمن ±۳۰ دقیقه) → تناوب ۱۲:۰۰/۱۳:۰۰ `VARIABLE` (تست `alternatingRoutineIsVariable` درست است؛ weekdayها ۸ نمونه ۴+۴، share=۰٫۵<۰٫۶)؛ `:329-336` برچسب «قبل ناهار/قبل شام» حالا نمونهٔ LUNCH/DINNER است و `:442-449` وعدهٔ MEAL −۱۵ دقیقه جابه‌جا می‌شود (چون dedupMap برای هر روز فقط زودترین را نگه می‌دارد، ترکیب برچسب+وعده معمولاً یک نمونه می‌شود). `:66-72` پرانتز لیبل `LEARNED_WEEKDAY_FALLBACK` درست شد.

#### C34-10 و C34-11 — باقی‌مانده‌های گزارش پزشک و شاهد تیتراسیون (کم)
- `DoctorReport.kt` پرت [5]: `test34 port: basal(done only)=null | lunch rapid=5 | lunch correction=3` ✓؛ ولی `pending-only draft row: rapid=null glucoseBefore=180 → day row exists with glucose 180 and no insulin` (draft `trusted` است). `glucoseBefore` fallback (`:81-87`) هر GLUCOSE تا ۹۰ دقیقه قبل وعده را برمی‌دارد بدون قید برچسب.
- `DoctorTitration.kt:76-86`: `meal == null -> null` در تناقض با کامنت بالاتر («legacy reading still counts at current coefficient») و `meal.status != "injected" -> null` (قند دو ساعت بعد وعدهٔ `no_insulin` دیگر در streak ضریب شمرده نمی‌شود). تست‌های `DomainGoldenTests` (خطوط ۱۰۱۵-۱۰۵۵) برای همین وعده‌های `injected` اضافه شدند و درست‌اند (`meal()` پیش‌فرض status=injected).

#### C34-12 — تست‌های جدید و گلدن‌ها (کم)
- **`Test34FixesTest.kt` (۲۲۴ خط، ۱۰ تست):** همه معتبر و غیرتوتولوژیک؛ نکات:
  - `doctorTableIgnoresMissedBasalAndNotInjected` درست است ولی ردیف draft (`m2` pending) را رد نمی‌کند (C34-10).
  - `standaloneCorrectionBlockedAtNightUnlabelled` فقط تابع خالص را می‌آزماید؛ گیت postmeal (C34-01) را ندارد.
  - `exactNightLow64Then89Basal22To21AndRapid240`: `assertEquals(2.0, dose.normalFinalUnits)` برای raw 1.53 (گرد نزدیک‌ترین) — این عدد با سرور (ceil→2) هم یکی است، ولی خودِ تست گردکردن نزدیک را قفل نمی‌کند؛ اشکالی ندارد. اما قانون جدید «هر قند پایین امروز ⇒ −۱» را قفل می‌کند (C34-04).
  - `alternatingRoutineIsVariable` روی `weekdayEstimate` assert می‌کند (مستقل از روز هفته) ✓.
- **`DomainGoldenTests.kt`:** تست تیتراسیون (خطوط ۱۰۱۵-۱۰۵۵) وعده‌های `injected` اضافه شد ✓؛ خطوط ۹۰۳ CSV متن pending به‌روز شد ✓؛ **ولی** قفل‌های گردکردن نزدیک دست‌نخورده‌اند (`:1067-1075`: `round 5.25 → 5`، `round correction 220 raw 1.05 → 1`، `GOLDEN real 316 raw 2.49 → 2`) و گلدن هنوز `main()` است نه `@Test`.
- **`Test29ControllerTest.kt:317`** نام `backFromDosePageCreatesNoEntry` با رفتار جدید نمی‌خواند (C34-12).

---

### وضعیت تک‌تک موارد s33-calc (C33-01..21) در test34

| شناسه | وضعیت | شاهد/توضیح در test34 |
|---|---|---|
| C33-01 گردکردن نزدیک در برابر جهت‌دار سرور | **باز (بحرانی)** | `SnackRule.kt:120-136` بی‌تغییر؛ چهار نقطه همان: `DoseEngine.kt:169`، `SnackRule.kt:521`، `PostMealCorrection.kt:179`، `StandaloneCorrection.kt:162`؛ `roundDoctor` در ۴ جای دیگر هم صدا زده می‌شود (`PostMealCorrection`/`Standalone`/`SnackRule`) و سرور دست‌نخورده. نرخ‌های بازاجرا: ۳۵٫۹٪/۳۸٫۱٪/۵۵٫۸٪/۶۱٫۶٪؛ handler واقعی: نمونهٔ ۴۰٫۷٪/۴۴٫۴٪/۵۵٫۶٪؛ `g=316` رد، `g=250` OK. |
| C33-02 فونت‌های Vazirmatn در مخزن نیست | **باز (بحرانی، تأییدنشده: کامپایل نشد)** | `Theme.kt:124-127`؛ `ReportExporter.kt:106,109`؛ `app/src/main/res` فقط `drawable, layout, mipmap-anydpi-v26, values, values-night, xml`؛ هیچ `.ttf/.otf` در کل snapshot نیست؛ تسک دانلود فونت در Gradle نیست. |
| C33-03 پنجره‌های بی‌برچسب روزانه | **نیمه** | شب ۲۲:۳۰–۰۴:۵۹ بسته شد (`StandaloneCorrection.kt:24-29,78-85`) ✓ ولی چهار پنجرهٔ روزانه بی‌تغییر (۳۳۰ دقیقه): `10:30–11:29`, `13:30–15:29`, `17:30–17:59`, `20:30–22:29` (`AppController.kt:2639-2651`). پرت `extra-s34 [2]`: ۱۰:۳۰/۱۱:۲۹/۱۳:۳۰/۱۵:۲۹/۱۷:۳۰/۱۷:۵۹/۲۰:۳۰/۲۲:۲۹ → `inject/2`. |
| C33-04 میان‌وعدهٔ صفر واحد در «قبل خواب» | **رفع** | `SnackRule.kt:370-373` از `isNightCorrectionBlockedMs` (۲۲:۳۰–۰۴:۵۹) برای `entryMs` و `wallNowMs`؛ پرت [2]: ۲۲:۳۰/۲۳:۰۰ `ask`؛ ۰۰:۰۰–۰۴:۵۹ `ask`. |
| C33-05 کارت «قند خیلی بالا» عدد واحد چاپ می‌کرد | **رفع** | `AppController.kt:2466-2470` (متن بدون عدد). grep «حساب اصلاحی طبق فرمول پزشک» در `integration/domain/ui` صفر. |
| C33-06 sweep اعلان advice | **رفع** | `AlarmFollowUp.kt:204-223` + `AlarmScheduler.kt:174-181` (`postTime/nowMs`)؛ `Test34FixesTest:82-95`. |
| C33-07 گزارش پزشک دوزهای نزدم/تأییدنشده | **رفع (با باقی‌کم C34-10)** | `DoctorReport.kt:72-74,75-77,118,121-124,224-225`؛ پرت [5]. |
| C33-08 خواب یادگرفته در برچسب/چک | **رفع** | `AppController.kt:2633-2635`؛ `Alarms.kt:728-731,924-928` (`effAlarms`). |
| C33-09 واگرایی ۱۵۱–۱۸۰ | **رفع** | `NextStep.kt:337` → `90.0..150.0`؛ `Test27:15-33`؛ پرت [3]. (گذر ۱۵۰/۱۵۱ دیگر برچسب دو-ساعت ندارد؛ ولی از ۱۵۱ در «قبل ناهار» بلاک است و شام ۱۹:۳۰ در ۲۲:۱۰–۲۲:۲۵ برچسب خالی/`inject` = همان C33-03.) |
| C33-10 ادغام + `doctorConfirmed`/subtract | **باز (متوسط)** | `DoseEngine.kt:476-492` همان `normalFinalUnits` را برمی‌گرداند و `gateAdvice.suggestedUnits` را نادیده می‌گیرد؛ rates P5: ۸۱۵/۱۳۲۳ = ۶۱٫۶٪. |
| C33-11 `fixedCoefficient` ضریب وعده‌ها را می‌بلعید | **رفع** | `SettingsCodec.kt:40-49`؛ `Test34FixesTest.fixedCoefficientOnlyWhenUseFixed`. |
| C33-12 سرور کلیدها را ذخیره نمی‌کند؛ صف بی‌pin | **نیمه** | صف بی‌pin حذف شد (`AppController.kt:5320-5333,5400-5406`)؛ سرور همان است (پرت s33: `routineLearning/familyMessages/educationProgress? false`؛ `appUpdate` هم نیست)، ولی اپ روی pull نسخهٔ محلی را نگه می‌دارد (`:5079-5110`) ✓. محلی‌بودن در docs ثبت نشده. |
| C33-13 `hypoInProgress` در اصلاحی‌ها | **رفع** | `PostMealCorrection.kt:43,104-110`؛ `StandaloneCorrection.kt:37,86-92`؛ `AppController.kt:2181,2195`؛ پرت [4]. |
| C33-14 صبحانه ۰۹:۱۵ اپ / ۰۷:۳۰ سرور | **باز (متوسط)** | `SnackRule.kt:166-190` (۹:۱۵)؛ سرور دست‌نخورده (۷:۳۰)؛ `rates-s34`: P2 @08:30 ۴۵۸/۹۶۰ = ۴۷٫۷٪. |
| C33-15 DND روی سرور گم می‌شد و کانال advice | **نیمه** | client: `AppController.kt:5092-5100` نگه‌داشتن `bypassSilentDnd` روی pull + `AlarmNotifications.kt:143-147` کانال با تنظیمات؛ server همچنان `bypassSilentDnd` را strip می‌کند (به گوشی دیگر منتقل نمی‌شود). |
| C33-16 «مدیر + دلیل» | **نیمه** | `saveLogEdit` دلیل ≥۲ می‌خواهد و در payload/history ثبت می‌کند (`AppController.kt:3855,3892,3903,3917-3920`) ✓؛ ولی `deleteEntryFromLog` هنوز دلیل ثابت «حذف ثبت اشتباه از دفتر» می‌گذارد (`:3761,3770`). |
| C33-17 ردیف pending حذف‌شده | **رفع (با کاستی‌های C34-02/03)** | `savePendingDraft` (`:1997-2026`) draft محلی + `pendingConfirmFa` + آلارم confirm (`Alarms.kt:742-756`)؛ `deferPendingInsulin` (`:1393-1418`)؛ تست `Test29ControllerTest:317-337`. |
| C33-18 تست‌های گردکردن/گلدن | **نیمه** | `tools/run-unit-tests.sh` کشف خودکار کلاس‌ها ✓؛ گلدن هنوز `main()` است و قفل‌های نزدیک‌ترین دست‌نخورده (`DomainGoldenTests.kt:1067-1075`, `Test13ReviewTest.kt:68-72`, `Test12ReviewTest.kt:49`, `BackendAuditRegressionTest.kt`). |
| C33-19 سند قاعده‌های تیتراسیون | **باز (کم)** | `README.md:7` همان «هنگام تب همراه با تغییر همان‌روز» (AND) در برابر کد `held = feverOrIllness \|\| basalChangedToday` (`DoctorTitration.kt:139`)؛ سند تاریخ‌دار/امضا در `docs/` نیست؛ قانون پایه‌کم تازه هم بی‌سند است (C34-04). |
| C33-20 معافیت هشدار ادغامی/میان‌وعده عصر | **باز (کم)** | `TodaySummary.kt:79-80` بی‌تغییر؛ `Alarms.kt:668-675` (`recentFoodBefore`) بی‌تغییر. |
| C33-21 تست‌های پوشش‌دهنده | **نیمه** | `Test34FixesTest`: doctor table ✓، advice sweep ✓، fixed coeff ✓، hypo standalone ✓، ۱۵۰/۱۵۱ ✓، شب standalone ✓، basal low ✓، routine تناوبی ✓. غایب: `zeroFoodSnackBedtimeWindowAsks`، `openHypoSessionBlocksCorrections` (postmeal)، `lateTwoHourWindowIsSingleRule` (مرز)، `urgentHighCardNoDoseNumber`، `perMealCoefficientsWin...` (به‌شکل نو)، fixture مشترک گردکردن TS↔Kotlin، `postMealCorrectionBlockedAtNight`، تست بلوک gap روتین. |

---

### ماتریس پاریتی مسیربه‌مسیر (Kotlin test34 ↔ handler واقعی سرور)

سرور `server/src` بایت‌به‌بایت test33 است؛ موتور اپ در ریاضی دوز تغییر نکرده جز گیت‌های شب/hypo. نرخ‌ها با گرید سیستماتیک `rates-s34.ts` (g ۴۰..۴۰۰ گام ۵، carbs ۰..۳۰۰ گام ۱۵، coeff ۱٫۵، step ۱، th ۱۵۰) و نمونهٔ handler واقعی `handler-sweep-s34.ts`.

| مسیر | نقطهٔ گردکردن Kotlin | سرور | وضعیت | نرخ ناسازگاری/ردhandler |
|---|---|---|---|---|
| وعدهٔ اصلی | `DoseEngine.kt:169` | `dose-engine.ts:153-159` از طریق `validateMeal` | ناسازگار (C33-01) | اپ‌رکورد ۱۴۰۷/۱۵۳۳؛ **۵۰۵ (۳۵٫۹٪)**؛ handler نمونه ۱۱/۲۷ (۴۰٫۷٪)؛ `g=316, sangak×1 → REJECT` |
| میان‌وعده پیش‌فرض (dc=false) | `DoseEngine.kt:169` | `snack-rule.ts:130-135,334` | ناسازگار | ۵۰۵/۱۳۲۷ (۳۸٫۱٪)؛ handler ۸/۱۸ (۴۴٫۴٪) |
| میان‌وعده subtract + dc + نوورپید ۱۲۰د | `SnackRule.kt:521` | همان | ناسازگار + outcome (g=90 fu=1: app normal/1 vs srv no_separate/0) | ۷۱۶/۱۲۸۳ (**۵۵٫۸٪**)، outcomeMM ۴٫۱٪ |
| میان‌وعده ۰۸:۳۰ | `SnackRule.kt:166-190` (۹:۱۵) | `snack-rule.ts:137-155` (۷:۳۰) | ناسازگار (C33-14) | ۴۵۸/۹۶۰ (۴۷٫۷٪) |
| ادغام ساده | `DoseEngine.kt:476-492` | همان | ناسازگار | ۵۰۵/۱۳۲۳ (۳۸٫۲٪) |
| ادغام + dc/subtract | `DoseEngine.kt:476-492` (نادیده‌گرفتن `gateAdvice.suggestedUnits`) | `snack-rule.ts:331-335` | ناسازگار (C33-10) | ۸۱۵/۱۳۲۳ (**۶۱٫۶٪**) |
| ادغام + بیماری/نامشخص/pending | `DoseEngine.kt:411-470` | — | اپ ASK (بدون نوشتن) | ۰/۰ (۰٪) ✓ |
| اصلاحی دو ساعت بعد | `PostMealCorrection.kt:179` | `dose-engine.ts` از طریق `validateMeal` | ناسازگار؛ گیت شب ندارد (C34-01) | coeff ۱٫۵: ۹۹/۲۱۷ (**۴۵٫۶٪**); coeff ۱٫۰..۲٫۵: ۴۸٫۸/۳۹٫۷/۴۵٫۶/۴۷٫۱/۴۲٫۷/۵۰٫۰/۴۵٫۷٪ |
| اصلاحی مستقل | `StandaloneCorrection.kt:162` | همان | ناسازگار؛ handler نمونه | coeff ۱٫۵: ۹۹/۲۱۷ (۴۵٫۶٪)؛ handler ۵/۹ (**۵۵٫۶٪**): ۲۲۰/۳۰۰/۳۱۶/۳۶۰ `REJECT`، ۲۵۰ `OK` |
| میان‌وعدهٔ صفر واحد (اصلاحی disguised) | `SnackRule.kt:396-401` + `:521` | همان | گیت شب ✓؛ گردکردن ناسازگار | g=316 ۱۴:۰۰ app 2 / server 3 → REJECT؛ g=200 OK |
| ادغام‌شدهٔ بسته‌شده (test34) | `AppController.kt:3229-3231` → `addEntry not_injected` | `validateMeal` | ناسازگار (C34-05) | `g=316 → REJECT`، `g=200 → OK` |
| گیت‌های شب اپ | `StandaloneCorrection.kt:78-85`, `SnackRule.kt:370-373` | سرور گیت شب ندارد (S25-C13) | فقط اپ | — |

---

### خروجی‌های کلیدی پرت‌ها (خلاصه)

- `scratch/s34-calc/rates-s34.out`: همان اعداد جدول بالا (P1/P2/P5/P3/P4).
- `scratch/s34-calc/extra-s34.out`:
  - `[2]` `00:00..04:59 standalone=blocked zeroFoodSnack=ask`؛ `10:30/11:29/13:30/15:29/17:30/17:59/20:30/22:29 standalone=inject/2`؛ `22:30/23:00 blocked/ask`؛ `dinner 21:30 reading 23:30 g=316 postmeal=inject/2` (C34-01).
  - `[3]` `breakfast injected +150 label="دو ساعت بعد غذا" postmeal=inject/1`؛ `+151..181 label="قبل ناهار" postmeal=none standalone=blocked`؛ `dinner 19:30 +160 (22:10) label="" standalone=inject/1`.
  - `[4]` `postmeal hypo=true blocked/0 ; standalone hypo=true blocked/0`.
  - `[5]` `basal(done only)=null | lunch rapid=5 | lunch correction=3`؛ draft-only row با `glucoseBefore=180`.
  - `[6]` جدول `effectiveBasalToday` (بالا).
  - `[7]` handler: `220/300/316/360 REJECT`, `250 OK`؛ `merged-away 316 REJECT`, `200 OK`.
- `scratch/s34-calc/handler-sweep-s34.out`: `MAIN 11/27 (40.7%)`, `SNACK 8/18 (44.4%)`, `STANDALONE 5/9 (55.6%)`.
- `scratch/s34-calc/probe-s34-extra.out`: `getState has fastingWindowMigrated? false`، `fasting.time = 07:30` (C34-06).

### دستورهای بازتولید

```bash
cd /workspace/work/diabetes-app/scratch/s34-calc/harness
/workspace/.bun/bun-linux-x64/bun run rates-s34.ts         > ../rates-s34.out
/workspace/.bun/bun-linux-x64/bun run extra-s34.ts         > ../extra-s34.out
/workspace/.bun/bun-linux-x64/bun run handler-sweep-s34.ts > ../handler-sweep-s34.out
/workspace/.bun/bun-linux-x64/bun run probe-s34-extra.ts   > ../probe-s34-extra.out
```

### تأییدشده‌ها و آنچه تأیید نشد

- **تأییدشده با کد/پرت:** همهٔ نرخ‌ها و ردهای handler (بازاجرا روی سرور واقعی)؛ گیت‌های شب/صبح/۱۵۰؛ گزارش پزشک port؛ effectiveBasalToday port؛ ماندگاری `fastingWindowMigrated` روی handler واقعی؛ نبود فونت با `find`؛ `appUpdate` در schema سرور نیست.
- **تأییدنشده:** کامپایل/اجرای Kotlin و ۴۰۷ `@Test` (JDK/kotlinc نیست)؛ رفتار دستگاه (AlarmManager شلیک فوری C34-02، نصب APK، اعلان‌ها)؛ اینکه سرور خانوادهٔ واقعی در آینده `appUpdate` را کجا می‌دهد؛ متن دقیق دستور کاغذی پزشک برای قانون «پایه −۱» (C34-04 فقط ناهم‌خوانی کد با متن اپ/README را ثابت می‌کند، نه خلاف دستور پزشک بودن را).

### فایل‌های این بازبینی

- گزارش: `work/diabetes-app/review/s34-calc.md`
- diffها: `scratch/s34-calc/diff-{domain,integration,platform,ui,test,readme,manifest,mainactivity}.patch`
- هارنس: `scratch/s34-calc/harness/{engine-s34.ts,rates-s34.ts,extra-s34.ts,handler-sweep-s34.ts,probe-s34-extra.ts}` (کپی هارنس s33؛ `server-src/` بایت‌به‌بایت `gh34/.../server/src`)
- خروجی‌ها: `scratch/s34-calc/{rates-s34.out,extra-s34.out,handler-sweep-s34.out,probe-s34-extra.out,rates-s33-recheck.out}`
- هیچ فایلی در `gh34/pristine/c34` تغییر نکرد.
## بک‌اند، همگام‌سازی، صف/تضاد، اسکیمای تنظیمات و حریم خصوصی — بازبینی سخت‌گیرانهٔ test34

**مبنا (frozen، دست‌نخورده):** `/workspace/work/diabetes-app/gh34/pristine/c34` — کامیت `4d5a4c62a12d` («fix(test34): review fixes, basal low rule, deferred correction, fast sync, in-app update»)، `versionCode = 64`، `versionName = "2.0.0-native-test34"` (`app/build.gradle.kts:34-35`)، `applicationId = ir.ckar.diabetesapp`؛ ۸۲ فایل `main`، ۴۵ فایل تست، ۴۰۷ `@Test` (diff با test33: ۴۴ فایل، ‎+۱۶۸۲/−۳۴۱).
**مقایسه:** `gh33/pristine/pediatric-diabetes-app--b86eb9c0d66e` (test33). **`server/src`، `client/src`، `docs/` و `drizzle/` بایت‌به‌بایت همان test33 هستند** (`diff -rq` خالی — خودم بررسی کردم). پس هر شکاف سمت سرور از s33 سر جای خود است و فقط رفتار Kotlin عوض شده.
**روش:** خوانش diffهای integration (`scratch/s34-backend/diff-*.txt`)، خوانش کد test34، اجرای handlerهای واقعی `server/src/actions.ts` روی SQLite درون‌حافظه با bun (`scratch/s34-backend/harness/probe-s34.ts` → `probe-s34.out`؛ `probe-s34b.ts` → `probe-s34b.out`؛ `server-src` همسان `c34/server/src`)، بررسی زندهٔ GitHub API/raw در ۲۰۲۶-۱۲-۲۹ بعد از کامیت `4d5a4c62a12d`.
**محدودیت:** JDK/kotlinc/Android SDK/گوشی نیست؛ Kotlin نه کامپایل و نه اجرا شد و همهٔ یافته‌های Kotlin «از روی کد + پروب سرور واقعی» است. `@hatch/space-sdk` استاب است. سرور واقعی خانواده در دسترس نبود.

---

### حکم

test34 چند قلم B33 را واقعاً بست — **اولویت `useFixedCoefficient`** (+ تست)، **تک‌پول در هر sync** + قفل متقابل quiet/دستی، **`actualReason` در ویرایش دفتر**، **بازگرداندن ردیف synced در `deleteFailed`**، **حذف آیتم‌های صف بی‌PIN پیام خانواده**، **برگرداندن عنوان «یادآوری قند»** و **رانر تست خودکشف** — و دانلودر به‌روزرسانی از نظر امنیتی (https فقط، sha256، نام بسته، versionCode، برابری امضای گواهی، FileProvider) درست طراحی شده است.
ولی دو تغییر بزرگِ همین کامیت ناقص/بی‌اثرند: **«به‌روزرسانی درون‌برنامه‌ای» هیچ منبع داده‌ای ندارد** — `appUpdate` نه در `settingsSchema` سرور است و نه جایی نوشته می‌شود؛ `getState` آن را حذف می‌کند و pull هم نگهش نمی‌دارد (پروب [1])، پس کارت «نسخه تازه» هرگز ظاهر نمی‌شود. و **«همگام‌سازی سریع» دلتا نیست**؛ همان پول کامل صفحه‌بندی‌شدهٔ `getState` است که هر **۱۵ ثانیه** (به‌جای ۱۲۰) تکرار می‌شود، بدون تغییرسنجی، با `store.upsert` همهٔ ردیف‌ها و `refreshAll`+`scheduleAlarms` در هر دور: با ۱۰۰ ردیف تاریخچهٔ تنظیمات، هر پول ۴۷۰KB است یعنی **~۱۰۸MB در ساعت** (پروب [9]).
**B33-01 (پیام خانواده) هنوز بحرانی است:** مسیر آفلاین صادق شد، ولی مسیر آنلاین روی گوشی مالک هنوز `updateSettings` با کلید `familyMessages` می‌زند، سرور `ok:true` می‌دهد و کلید را می‌اندازد، UI می‌گوید «ارسال شد»، ردیف تاریخچه می‌سازد و `settingsUpdatedAt` را جلو می‌برد (پروب [2])؛ گوشی دیگر پیام را هرگز نمی‌بیند.
**گیت تازهٔ حذفِ ثبت تزریق‌شده با رمز مدیر عملاً کار نمی‌کند:** `deleteEntryFromLog` داخل `launchBusy`ِ `unlockManager` صدا زده می‌شود و `busyGuard` همان‌جا `true` است، پس در خط اول برمی‌گردد و حذف بی‌صدا انجام نمی‌شود (B34-04). و سرور `meal pending` را هم manager-only می‌داند ولی گیت کلاینت فقط `injected` را می‌گیرد (B34-05).
**حریم خصوصی/مخزن:** هیچ‌کدام از R33ها بسته نشده؛ کندل تازه: **Test34FixesTest.kt:158-163** («Live witness shape») اعداد واقعی رویداد خانواده را در مخزن عمومی گذاشته (۶۴ در ۰۳:۱۰، ۸۹ در ۰۳:۲۶، پایه ۲۲→۲۱، ۲۴۰ با ۱٫۷)؛ ۳۱۶ و ۲۰۲۶-۱۲-۲۸ هنوز در ۳۹/۱۱۵ خط؛ `keystore.properties@bca1306`، `STATE-fa@9367e6`، `source-texts@9587aa` هنوز ۲۰۰اند؛ `.tsbuildinfo.server` و `client/src/source-snapshot` هنوز در HEAD ۲۰۰اند.

---

### چه چیزی درست شد

- **B33-06 (`useFixedCoefficient`)** — `SettingsCodec.kt:40-49`: حالا اگر `useFixedCoefficient=false` باشد ضریب هر وعده از `coefficients` خوانده می‌شود و `fixed` فقط fallback است؛ مهاجرت ۱٫۲→۱٫۵ هم شرطی شد (`:87-99`)؛ تست `Test34FixesTest.fixedCoefficientOnlyWhenUseFixed` (`:97-111`) اضافه شد. (سرور هم `useFixedCoefficient=false` را دست‌نخورده نگه می‌دارد — probe-s33 [17].)
- **B33-05 (تک‌پول + قفل)** — `AppController.kt:4740-4795`: `syncMutex` اضافه شد (`quiet && !tryLock → return`؛ دستی `lock()` می‌کند) و `prePull` فقط وقتی update/delete در صف است و همان `pullResult` می‌شود؛ دیگر در یک sync دو `getState` زده نمی‌شود (`:4783-4795`).
- **B33-03 (`actualReason`)** — `AppController.kt:3889-3905`: برای `meal` هم `actualReason` و (در اختلاف با `finalUnits`) `duplicateReason` از همان `reasonFa` پر می‌شود؛ `basal` هم `actualReason` می‌گیرد؛ `hypo` آخرین `readings[].glucose` را با `finalGlucose` هم‌گام می‌کند. پروب [5]: `owner edit meal actualUnits=final+1 + actualReason → {"ok":true,"message":"اصلاح شد."}`؛ `owner edit basal 21→20 + actualReason → ok:true`؛ `owner edit hypo → ok:true`.
- **B33-04 (`deleteFailed`)** — `AppController.kt:4621-4677`: اگر ردیف `serverId != null` باشد اول `pullServerState()` می‌زند، بعد `syncState="SYNCED"` می‌گذارد و متن «تغییر ذخیره‌نشده برداشته شد؛ نسخه سرور برمی‌گردد.» می‌دهد؛ ردیف local واقعاً حذف می‌شود.
- **B33-02 (نیمه)** — `AppController.kt:3705-3730, 3780-3811`: پیش از tombstone، برای ردیف syncedِ `meal injected`/`basal done` بدون نشست مدیر، صفحهٔ رمز باز می‌شود؛ و اگر سرور در flush رد کرد، آیتم صف پاک و ردیف به `SYNCED` برمی‌گردد با پیام صادق «سرور حذف این ثبت تزریق‌شده را قبول نکرد؛ ثبت سر جایش ماند…».
- **B33-01 (نیمه)** — `AppController.kt:5265-5346, 5398-5402`: آیتم صف `updateSettings` فقط‌با‌`familyMessages` (بدون PIN، ۲۸ خطای zod) از ارسال و از «دیدم» برداشته شد؛ متن شکست صادق شد («پیام روی این گوشی ثبت شد، ولی به سرور نرسید…») و تست `Test29ControllerTest.familyMessageUnpairedQueuesPending` هم عوض شد؛ در pull، `familyMessages` محلی نگه داشته می‌شود (`:5080-5088`).
- **B33-07/08/09 (نیمه)** — `AppController.kt:5078-5113`: کلیدهای `routineLearning`، `familyMessages`، `educationProgress` و `alarms.bypassSilentDnd` اگر سرور نداد از نقشهٔ محلی برمی‌گردند؛ لغو محلی رضایت AI با pull برگردانده نمی‌شود (`aiEnabled=false` و حذف `aiAnalysis`)؛ متن قطع رضایت آفلاین صادق شد (`:5674`).
- **B33-11** — `Receivers.kt:86-91`: `fire(context, stillWanted, id)` با نسخهٔ تازهٔ registry پس از refresh.
- **B33-12** — `tools/run-unit-tests.sh:19-27`: کشف خودکار `*Test.class` (بدون کلاس‌های داخلی و ۷ کلاس screenshot/compose)؛ سه کلاس ناموجود حذف شد؛ `DomainGoldenTestsKt` هم چنان جدا صدا زده می‌شود.
- **B33-14 (نیمه)** — `SettingsCodec.kt:191-193, 298`: پرچم `fastingWindowMigrated` تا وقتی خودش نگه داشته شود از بازنویسی ۰۷:۳۰→۰۹:۰۰ جلوگیری می‌کند (ولی از سرور رد می‌شود — B34-03).
- **R33-01** — `AlarmNotifications.kt:75,162`: `publicVersion` دوباره «یادآوری قند» است؛ `grep "یادآوری محمد"` خالی.
- **استقرار بهتر در `settingsToMap`** — `fastingWindowMigrated` و `useFixedCoefficient`؛ تست‌ها ۳۹۷→۴۰۷ (`Test34FixesTest` ۱۰ تست).
- **دانلودر به‌روزرسانی از نظر امنیتی درست** — `AndroidPorts.kt:406-530`: فقط `https`؛ سقف ۶۰MB؛ مقایسهٔ SHA-256؛ `getPackageArchiveInfo`؛ برابری `packageName`؛ `archiveCode.versionCode == expectedVersionCode && > appVersionCode()`؛ برابری **مجموعهٔ** اثرانگشت گواهی‌های امضا با برنامهٔ نصب‌شده؛ درخواست مجوز نصب از صفحهٔ تنظیمات سیستم (`ACTION_MANAGE_UNKNOWN_APP_SOURCES`)؛ `FileProvider` با authority `ir.ckar.diabetesapp.fileprovider` (منطبق با `AndroidManifest.xml:76-84`) و مسیر `cache-path updates/` (منطبق با `file_paths.xml:4` و `cacheDir/updates`).

---

### جدول اقدام برای ایجنت

> ترتیب = اولویت. نوع: **اصلاح / اضافه / حذف**. شدت: بحرانی > بالا > مهم > متوسط > کم.
> شناسه‌های `B34-` کار Kotlin/قرارداد و `R34-` کار مخزن/حریم خصوصی است. اقلامِ بازِ s33 با شناسهٔ خودشان در بخش «وضعیت s33» آمده‌اند.

| شناسه | نوع | شدت | محل (فایل:خط) | کار دقیق | معیار پذیرش/تست |
|---|---|---|---|---|---|
| **B34-01** | اصلاح/حذف | **بالا** | `AppController.kt:907-918,1376-1391`؛ `Ports.kt:176-184`؛ `server/src/actions.ts:123-296,1953-2080` | کانال `appUpdate` هیچ تولیدکننده‌ای ندارد و سرور آن را ذخیره/برمی‌گرداند نیست: `updateSettings` فقط `settingsSchema.parse` را ذخیره می‌کند و `getState` هم `parse` را برمی‌گرداند؛ pull هم جز `routineLearning/familyMessages/educationProgress` هیچ کلیدی را نگه نمی‌دارد (`:5078-5089`). نتیجه: کارت «نسخه تازه» هرگز نشان داده نمی‌شود (و اگر با فایل پشتیبان تزریق شود، اولین change تنظیمات در سرور پاکش می‌کند). یا `appUpdate` به `settingsSchema` سرور (یا اکشن اختصاصی `getAppUpdate` با خواندن برای همهٔ نقش‌ها) اضافه و **deploy** کنید و KS/سرور را با هم‌راستا کنید؛ یا تا آن زمان دکمه/کارت و `downloadAndInstallUpdate` را از UI بردارید و `appUpdate` را به لیست نگه‌داشته‌شده در pull اضافه کنید. | probe: پس از deploy، `getState.settings.appUpdate` موجود و کارت روی گوشی نسخهٔ قدیم ظاهر می‌شود؛ تست `Test34FixesTest` با `appUpdate.versionCode > appVersionCode`؛ تا آن زمان `grep -rn appUpdate app/src/main` ≤ ۰ |
| **B34-02** | اصلاح | **بالا** | `MainActivity.kt:96-99`؛ `AppController.kt:4742-4820,5173-5183,4886-5140`؛ `SyncProtocol.kt:346` | «fast sync» = پول کامل `getState` (limit=1000، صفحه‌بندی) هر ۱۵ ثانیه در پیش‌زمینه؛ بدون دلتا/cursor/شرط تغییر؛ هر دور `store.upsert` همهٔ ردیف‌ها، `refreshAll()` (computeRoutineSchedule + upcoming/dueAlarms + `platform.scheduleAlarms` که reconcile و `dismissStaleNotifications` می‌زند) و `sync.saveSyncStatus(now(), null)` (نوشتن prefs؛ و در خطا هم هر ۱۵ثانیه نوشتن خطا). اندازه‌گیری probe [9]: ۴ ردیف تاریخچه + ۶۰ ثبت = ۳۷٫۵KB/پول → ۸٫۶MB/h؛ ۱۰۰ ردیف تاریخچه = ۴۷۰KB/پول → **۱۰۷٫۷MB/h** (server همیشه ۱۰۰ ردیف آخر `settingsHistory` با before/after کامل می‌دهد، `actions.ts:1562`). حداقل: بازگشت پول به ۶۰–۱۲۰ثانیه یا افزودن یک چک سبک سمت سرور (`settingsUpdatedAt` + `COUNT(*)/MAX(updated_at)` یا ETag) و فقط وقتی تغییر بود پول کامل زدن؛ `saveSyncStatus` فقط در تغییر؛ `pullServerState` اگر `updatedAt` ردیف عوض نشده `upsert` نکند و `refreshAll` نزند؛ قطع پول وقتی صفحه خاموش/در پس‌زمینه است. (سرور دست‌نخورده یعنی دلتا واقعی نیاز به تغییر+deploy سرور دارد.) | تست: `syncNowInternal(pull=true, quiet=true)` با دادهٔ بدون تغییر ≤ ۱ چک سبک یا صفر `store.upsert`؛ شمارش `callRead("getState")` در ۲ دقیقه ≤ ۲؛ اندازهٔ جواب سرور در سند SYNC-PROTOCOL |
| **B34-04** | اصلاح | **بالا** | `AppController.kt:3706,4012,4036-4062` | بعد از واردکردن رمز مدیر برای «حذف ثبت تزریق‌شده»، `unlockManager` داخل همان `launchBusy` (`busyGuard=true`) `deleteEntryFromLog(entryId)` را صدا می‌زند؛ خط اول `deleteEntryFromLog` `if (busyGuard.get()) return` است → حذف بی‌صدا هیچ کاری نمی‌کند (کاربر رمز را می‌زند و برمی‌گردد به دفتر، بدون پیام). در شاخهٔ ساخت رمز تازه (`SecretRead.Absent`) هم `pendingEntryAction` اصلاً صدا زده نمی‌شود. `pendingEntryAction` را بعد از پایان `withBusy` (مثلاً `scope.launch` تازه) اجرا کنید و در هر دو شاخه. | تست کنترلر: `deleteEntryFromLog` روی ردیف injected synced بدون نشست → رمز → حذف واقعاً اجرا و صف می‌شود (یک بار، نه دو بار)؛ شاخهٔ `SecretRead.Absent` هم |
| **B34-03** | اصلاح | **متوسط** | `SettingsCodec.kt:191-193,298`؛ `actions.ts:123-296` | `fastingWindowMigrated` کلید ناشناس برای zod است و strip می‌شود (probe [6]: `getState alarms.fasting.time=07:30 | fastingWindowMigrated present? false`). پس اگر سرور ۰۷:۳۰ داشته باشد، هر بار پس از pull کلاینت آن را ۰۹:۰۰ می‌کند و ذخیرهٔ بعدی مدیر ۰۹:۰۰ را روی ۰۷:۳۰ سرور می‌نویسد. پرچم را در prefs محلی نگه دارید (مثل `routineAppliedDayKey`) نه در settings map؛ یا کلید را به اسکیمای سرور اضافه و deploy کنید. | probe: `saved 07:30 → getState 07:30 → settingsFromMap` دیگر ۰۹:۰۰ برنگرداند؛ تست واحد یک‌بارمهاجرت |
| **B34-05** | اصلاح | **متوسط** | `AppController.kt:3711-3718,3780-3782`؛ `actions.ts:1879-1888` | سرور در `deleteEntry` هر `basal` (بی‌توجه به وضعیت) و هر `meal` با `status ∈ {injected,pending}` یا `snackRule.outcome ∈ {ask,recheck}` را manager-only می‌داند (probe [4]: `peerUse delete pending meal → «حذف یا برگرداندن ثبت تزریق فقط با حساب مدیر ممکن است.»`). گیت کلاینت فقط `meal injected` و `basal done` را می‌گیرد و `needsServerConfirm` هم همان است؛ حذف ردیف pending قدیمی از گوشی همتا همچنان tombstone محلی + پیام «حذفش به سرور می‌رسد» + FAILED می‌سازد. شرط گیت/تأیید را دقیقاً با `isDose` سرور یکی کنید (`pending` و `ask/recheck` و هر `basal` synced). | probe [4]؛ تست با FakeStore: peer + pending meal → یا پیش از tombstone رمز/خطا، یا rollback؛ هیچ آیتم FAILED نماند |
| **B34-08** | اصلاح | **متوسط** | `AndroidPorts.kt:417-438` | `instanceFollowRedirects = false` ولی هر ۳xx «فایل نیامد» می‌دهد؛ URLهای واقعی انتشار (مثلاً asset روی GitHub) ۳۰۲ می‌دهند → یا دنبال‌کردن کنترل‌شدهٔ ریدایرکت https (حداکثر ۳ پرش) یا پذیرش این محدودیت و مستندکردن. در خطای «بیش از حد بزرگ» فایل نیمه‌کاره حذف نمی‌شود؛ `conn.disconnect()` و بستن استریم در `finally` نیست؛ هیچ تستی برای شاخه‌های رد (sha غلط، بستهٔ دیگر، امضای دیگر، نسخهٔ مساوی) نیست. | تست واحد با `AssetManager`/فایل ساختگی: ۳ ریدایرکت، حذف فایل در هر خطا؛ مستند در README |
| **B34-06** | اصلاح | **کم** | `AppController.kt:5388-5400` | پس از `ackFamilyMessage` آنلاین موفق روی گوشی مالک، `settingsStampAfterSave(r.result, null)` `null` است (جواب سرور `settingsUpdatedAt` ندارد) و `settingsUpdatedAt` محلی جلو نمی‌رود، ولی سرور جلو می‌رود (probe-s34b: `ack advanced updatedAt? true | response has settingsUpdatedAt? false`) → ذخیرهٔ بعدی مدیر تا پول بعدی CAS-conflict می‌خورد (با پول ۱۵ثانیه‌ای زود خودش را درمان می‌کند). مثل `sendFamilyMessage:5337` یک `pullServerState()` پس از ok بزنید یا `settingsUpdatedAt` را از getState بخوانید. | probe-s34b؛ تست: ack موفق → ذخیرهٔ بعدی مدیر `ok:true` |
| **B34-07** | اصلاح | **کم** | `AppController.kt:4633,5337,5462` | `pullServerState()` مستقیم و بیرون از `syncMutex` از `deleteFailed`، `sendFamilyMessage` و `requestAnalysis` صدا زده می‌شود و می‌تواند با پول quiet ۱۵ثانیه‌ای/دستی هم‌زمان اجرا شود (نوشتن‌های تودرتو روی Room/settings). این مسیرها را هم از `syncNowInternal`/قفل عبور دهید. | تست هم‌زمانی quiet+send؛ ≤ ۱ pull هم‌زمان |
| **B34-09** | اضافه | **کم** | `app/src/test/.../IntegrationTest.kt`، `Test29ControllerTest.kt`، `Phase8MultiDeviceSyncTest.kt:139-147` | برای مسیرهای تازه هیچ تستی نیست: rollback حذف، تک‌پول بودن `syncNowInternal`, قفل `syncMutex`، مسیر `appUpdate` و اعتبارسنجی APK، ارسال آنلاین پیام خانواده. `FakeFamilyServer.getState()` هنوز `"settings" to emptyMap()` و بی‌قواعد owner/zod است. | تست کنترلر: `getState` شمرده شود؛ rollback؛ ۳ تست دانلودر |
| **B34-10** | اصلاح | **کم** | `AppController.kt:1091,5449-5462` | `aiPending = learnMap?.get("aiPending") == true` (قبلاً `!= null` بود) در حالی که سرور `aiPending` را هرگز ست نمی‌کند (`analyzePatterns` همگام است و مستقیم `aiAnalysis` را ذخیره و `ok:true` برمی‌گرداند، `actions.ts:2598-2660`) و اسکیمای آن هم آبجکت `{requestedAt}` است → شاخهٔ «درخواست تحلیل ثبت شده» مرده است؛ کامنت `:5449` هم مبنای اشتباهی دارد. یا `== true` را برگردانید/به آبجکت نگاه کنید یا این حالت مرده را حذف و کامنت را درست کنید. | grep `aiPending`؛ تست با `getState` واقعی |
| **B34-11** | اصلاح | **کم** | `Receivers.kt:73-93` | کامنت هنوز می‌گوید «Non-urgent reminders may pre-check the server…»، ولی با حذف پیش‌سینک (بایت‌به‌بایت test33 نبود) تنها refresh محلی مانده و آلارم غیر-ایمنی حتی اگر گوشی دیگر همان چک را ثبت کرده باشد روی این گوشی fire می‌شود (fire بعدش sync می‌فرستد). این آگاهانه است ولی با سند/کامنت نمی‌خواند؛ یا هم‌راستا با `AlarmFollowUp` و متن سازگار کنید، یا کامنت/سند را اصلاح کنید. | کامنت=کد؛ تست `AlarmFollowUpTest` برای رفتار جدید |
| **R34-01** | اصلاح | **بالا** | `Test34FixesTest.kt:158-163` (+ R33-02: ۷ فایل ۳۹ خط ۳۱۶؛ ۱۱۵ خط ۲۰۲۶-۱۲-۲۸؛ `Test29ControllerTest.kt:287` «(Vahab)») | تازه‌ترین لو: تست `exactNightLow64Then89Basal22To21AndRapid240` با کامنت «Live witness shape» اعداد واقعی رویداد خانواده را در مخزن عمومی دارد: ۶۴ در ۰۳:۱۰، ۸۹ در ۰۳:۲۶، پایه ۲۲→۲۱، قند ۲۴۰ و ضریب ۱٫۷. آن را با اعداد مصنوعی هم‌ارز عوض کنید و در کنارش R33-02 را کامل کنید. | `grep -rn "Live witness\|64\b" app/src/test/.../Test34FixesTest.kt` بی‌شاهد واقعی؛ `grep -rn 316 app/src/test` خالی؛ «Vahab» صفر |
| **R34-02** | اصلاح (رانبوک) | **بالا** | مخزن عمومی `VahidKaveh/pediatric-diabetes-app-` (HEAD `4d5a4c62a12d`، ۱۷۰ کامیت) و `VahidKaveh/Diabet`؛ `.tsbuildinfo.server`؛ `source-snapshot`؛ شاخهٔ `test24-push`؛ `package.json`؛ `.gitignore` | همان رانبوک s33 (پایین) هنوز انجام نشده: مخزن‌ها عمومی؛ `bca1306b69/keystore.properties` (۲۰۰، ۲۴۳B)، `9367e61b59/STATE-fa.md` (۲۰۰، ۱۰٬۷۰۹B)، `9587aa4cc9/server/src/source-texts.ts` (۲۰۰، ۲۶٬۵۱۲B)؛ `server/.tsbuildinfo.server` در HEAD (۲۰۰، ۱۶۵٬۵۵۷B) و `*.tsbuildinfo*` در `.gitignore` نیست؛ `client/src/source-snapshot` ۱۰۰ فایل/۲٫۳MB در HEAD (۴ فایل «پدرام»)؛ ایمیل همهٔ کامیت‌ها `vahabkaveh@gmail.com`؛ `package.json` یک‌خطی بی‌`packageManager`؛ `test24-push` هنوز آن‌جا. `REQUEST_INSTALL_PACKAGES` تازه (AndroidManifest.xml:13) را هم در README/SECURITY توضیح دهید. | curlهای بخش «وضعیت زنده» → ۴۰۴/۴۰۳؛ `git ls-remote --heads` فقط `main`؛ grepهای رانبوک خالی |
| **R34-03** | اصلاح | **متوسط** | `README.md:11,20`؛ `README-fa.md:11,18`؛ `ROADMAP-SPEC-TASKS-fa.md:65,68`؛ `docs/SYNC-PROTOCOL-fa.md` | نسخهٔ READMEها به test34 رسید ولی ROADMAP هنوز «چرخه test33» و «در این پروژه کد سرور نیست» (خط ۶۵) و README:20/README-fa:18 هنوز «اسکرین‌شات و تست‌ها فقط داده مصنوعی دارند» (با ۳۱۶ و اعداد واقعی نادرست) است؛ SYNC-PROTOCOL رفت‌وبرگشت‌های واقعی test34 را ندارد (پول ۱۵ثانیه‌ای، کلیدهای stripشده، `appUpdate`، پیام خانواده). | grep ادعاهای کهنه خالی؛ هم‌خوانی شمارهٔ نسخه |
| **R34-04** | اصلاح | **کم** | `SECURITY.md:3-8`؛ `README.md:17-21` | ادعای «از درخت فعلی حذف شده‌اند» برای `keystore.properties`/`STATE-fa.md` درست است، ولی جملهٔ «حذف از HEAD تاریخچه را پاک نمی‌کند» باید با وضعیت واقعی (۳ SHA هنوز ۲۰۰) و وجود `.tsbuildinfo`/`source-snapshot` در HEAD کامل شود؛ مدل امنیتی به‌روزرسانی درون‌برنامه‌ای (چرا URL دلخواه خطری ندارد: امضا/بسته/نسخه) وقتی B34-01 حل شد در README بیاید. | README/SECURITY با واقعیت و با دستور بررسی |

---

### جزئیات هر مورد

#### B34-01 — «به‌روزرسانی درون‌برنامه‌ای» هیچ داده‌ای از سرور نمی‌گیرد و آنچه هم برسد با pull پاک می‌شود
`AppController.kt:907-918` کارت هشدار را از `settingsMap?.obj("appUpdate")` می‌سازد و `:1376-1391` همان کلید را می‌خواند (`apkUrl`, `sha256`, `versionCode`). هیچ جای درخت `appUpdate` را **نمی‌نویسد** (`grep -rn appUpdate app/src/main` فقط همین سه نقطهٔ خواندن + `UiModels.kt:52` + `HomeScreen.kt:110-117`). سمت سرور هم `appUpdate` در `settingsSchema` نیست (`actions.ts:123-296`) و `updateSettings` فقط `ns` (پارس‌شده با zod) را ذخیره می‌کند و `getState` فقط `settingsSchema.safeParse(mergeSettings(...))` را برمی‌گرداند (`actions.ts:305, 1566-1570, 2070-2085`). پروب [1]:
```
fresh save -> {"ok":true,"id":null,"message":"تنظیمات ذخیره شد."}
getState.settings keys present? bypassSilentDnd: false | routineLearning: false | familyMessages: false |
  educationProgress: false | appUpdate: false | fastingWindowMigrated: false | doctorTitration: false |
  standards: false | remindNight: false
DB raw stored keys: appUpdate=false familyMessages=false routineLearning=false educationProgress=false fastingWindowMigrated=false
```
و روی pull، `merged = LinkedHashMap(serverSettings)` است و فقط `doctorTitration`، `standards`، `routineLearning`، `familyMessages`، `educationProgress` و `alarms.bypassSilentDnd` از محلی برمی‌گردند (`AppController.kt:5063-5114`) — `appUpdate` جزو آن‌ها نیست؛ یعنی حتی اگر با فایل پشتیبان (`applyBackupSettings`) تزریق شود، با اولین تغییر `settingsUpdatedAt` در سرور یا `fasting` بعدی از بین می‌رود. پس مسیر نصب (که خودش از نظر امنیتی خوب است؛ بخش «چه چیزی درست شد») عملاً در دسترس نیست. تصمیم با خودتان: افزودن کانال سرور (+deploy) یا حذف UI/دانلودر تا آن زمان.

#### B34-02 — «fast sync» = ۸ برابر شدن آهنگ پول کامل، نه همگام‌سازی دلتایی
diff دقیقاً یک خط است: `MainActivity.kt:97` `delay(120_000L)` → `delay(15_000L)`، به‌علاوهٔ `quiet=true` در `refreshFromServerQuietly` (`AppController.kt:5173-5183`) که فقط از چاپ پیام‌های UI در sync موفق جلوگیری می‌کند. آنچه سرور در هر پول می‌دهد (`actions.ts:1500-1620`): همهٔ `entries` صفحهٔ جاری (limit=1000)، کل `settings`، و **۱۰۰ ردیف آخر `settingsHistory`** که هر کدام `before` و `after` کامل تنظیمات را دارند. اندازه‌گیری probe [9] روی handler واقعی:
```
getState total bytes: 37558 | entries(60): 17152 | settingsHistory(rows=4): 17968 | settings: 2163
at 15s poll (240/h): MB/hour = 8.6 | MB/day if open 12h = 103.2
with 100 history rows: total bytes: 470481 | history bytes: 450891 | MB/hour at 15s: 107.7
```
`pullServerState` (`:4950-5035`) برای هر ردیف سرور بی‌قید `store.upsert(...)` می‌زند (بدون مقایسه با ردیف فعلی)، و پایان هر پول `refreshAll()` (`:5168`) که `computeRoutineSchedule`، `upcomingAlarms`/`dueAlarms`، `platform.scheduleAlarms` (که `reconcileAlarms` + `dismissStaleNotifications` = خواندن ScheduledAlarms از prefs و پاکسازی اعلان‌ها) را اجرا می‌کند (`AndroidPorts.kt:363-392`)؛ و در مسیر موفق `sync.saveSyncStatus(now(), null)` (نوشتن prefs) و در خطا هم `saveSyncStatus(..., err)` هر ۱۵ثانیه (`:4821-4850`). این توصیهٔ s33 («`saveSyncStatus` فقط در تغییر»، «`upsert` فقط در تغییر») انجام نشده و حالا ۸ برابر آهنگ قبلی مصرف می‌کند. توجه: سرور دست‌نخورده است، پس **دلتای واقعی نیازمند تغییر سرور + deploy** است؛ تا آن زمان حداقل آهنگ را برنگردانید و پول را مشروط به تغییر کنید.

#### B34-03 — `fastingWindowMigrated` از سرور strip می‌شود؛ مهاجرت ۰۷:۳۰→۰۹:۰۰ هنوز تمام‌نشدنی است
`SettingsCodec.kt:191-193` شرط `it.time == "07:30" && m.bool("fastingWindowMigrated") != true` را گذارده و `settingsToMap` (`:298`) پرچم را `true` می‌نویسد. ولی پرچم کلید ناشناس zod است و ذخیره نمی‌شود؛ probe [6]:
```
updateSettings 07:30 -> {"ok":true,...}
getState alarms.fasting.time= 07:30 | fastingWindowMigrated present? false
=> Kotlin settingsFromMap would rewrite 07:30 to 09:00 because flag is gone
```
یعنی هر بار پس از pull از سرور (یا روی گوشی دیگر) یک `07:30` قانونی دوباره `09:00` خوانده می‌شود و ذخیرهٔ بعدی مدیر آن را روی سرور بازنویسی می‌کند. راه: پرچم در prefs محلی (روش `routineAppliedDayKey`) یا افزودن به schema سرور.

#### B34-04 — حذفِ پس از رمز مدیر بی‌صدا انجام نمی‌شود (`busyGuard`)
گیت تازهٔ `deleteEntryFromLog` (`AppController.kt:3711-3730`) `pendingEntryAction = "delete" to id` می‌گذارد و به `MANAGER_PIN` می‌برد. `unlockManager` (`:3999-4020`) کل بدنه را در `launchBusy { … }` اجرا می‌کند که `withBusy` (`:293-307`) در سراسر آن `busyGuard=true` است؛ و در خط ۴۰۱۲:
```kotlin
pendingEntryAction?.let { (action, entryId) ->
    pendingEntryAction = null
    if (action == "delete") {
        deleteEntryFromLog(entryId)   // داخل busyGuard=true
    } else editEntry(entryId)
}
```
`deleteEntryFromLog` خط ۳۷۰۶: `if (busyGuard.get()) return`. پس حذف همان‌جا برمی‌گردد — نه tombstone، نه صف، نه پیام. (برای `editEntry` چنین گیتی نیست و کار می‌کند.) کاربر باید بار دوم دکمه را بزند؛ آن بار چون نشست مدیر تازه است، گیت رد می‌شود و مسیر کار می‌کند. شاخهٔ ساخت رمز تازه (`SecretRead.Absent`، `:4036-4062`) هم `pendingEntryAction` را اصلاً صدا نمی‌زند. چون این گیت تازه (test34) هر حذفِ ثبتِ تزریق‌شدهٔ synced را به این مسیر می‌فرستد، شدت بالا دارد.

#### B34-05 — گیت سمت کلاینت با `isDose` سرور یکی نیست (pending / ask / recheck / basal)
سرور (`actions.ts:1879-1888`):
```ts
const isDose = row.kind === "basal"
  || (row.kind === "meal" && (row.status === "injected" || row.status === "pending"
      || ["ask","recheck"].includes(String((rowPayload.snackRule as any)?.outcome ?? ""))));
if (isDose && ownerAccess(ctx)) return { ok:false, ... "حذف یا برگرداندن ثبت تزریق فقط با حساب مدیر ممکن است." };
```
probe [4]:
```
peerUse delete pending meal -> {"ok":false,...,"حذف یا برگرداندن ثبت تزریق فقط با حساب مدیر ممکن است."}
peerUse delete injected meal -> همان
peerUse delete basal done -> همان
peerUse delete glucose -> {"ok":true,"id":4,"message":"حذف شد."}
owner delete basal done -> {"ok":true,"id":3,"message":"حذف شد."}
```
کلاینت (`:3711-3718` و `:3780-3782`) فقط `meal && status=="injected"` و `basal && status=="done"` را می‌گیرد؛ ردیف syncedِ `meal pending` (مثلاً از نسخه‌های قدیمی که pending صف می‌شد) از گوشی همتا همچنان tombstone محلی + پیام «حذفش به سرور می‌رسد» + FAILED می‌سازد. `basal missed` هرگز به سرور نمی‌رود، پس مشکل فقط pending/ask است.

#### B34-06 — «دیدم» آنلاین روی گوشی مالک، مهر محلی را جلو نمی‌برد
`ackFamilyMessage` (`:5351-5405`): اگر `pairedAck && managerSessionValid() && pin != null`، `callPinWrite updateSettings` با `expectedSettingsUpdatedAt = settingsUpdatedAt`. روی گوشی مالک `ok:true` می‌آید (روی گوشی همتا `ownerAccess` رد می‌کند — probe [3]: `peerUse (PIN) ack updateSettings -> {"ok":false,...,"تنظیمات فقط با حساب مدیر عوض می‌شود."}`). پاسخ سرور `settingsUpdatedAt` ندارد و `settingsStampAfterSave(r.result, null)` `null` است (`SettingsCas.kt:139-146`)، پس مهر محلی تغییر نمی‌کند در حالی که سرور جلو رفته است — probe-s34b:
```
owner ack updateSettings -> {"ok":true,...} | ack advanced updatedAt? true | response has settingsUpdatedAt? false
next manager save with pre-ack local stamp -> {"ok":false,...,"تنظیمات روی گوشی دیگری عوض شده و این ذخیره انجام نشد ..."}
```
و همان‌جا سرور یک ردیف تاریخچهٔ «تأیید اینکه پیام خانواده را دیده‌اید» و مهر تازه می‌سازد که چیزی دربارهٔ پیام‌ها نگه نمی‌دارد (خودِ `familyMessages` strip می‌شود). با پول ۱۵ثانیه‌ای معمولاً تا چند ثانیه بعد `settingsUpdatedAt` از pull تازه می‌شود، ولی تا آن زمان هر ذخیرهٔ مدیر خطای CAS می‌گیرد.

#### B34-07 — `pullServerState` بیرون از قفل
`syncMutex` فقط `syncNowInternal` را قفل می‌کند (`:4740-4755`)؛ ولی `deleteFailed` (`:4633`)، `sendFamilyMessage` (`:5337`) و `requestAnalysis` (`:5462`) مستقیم `pullServerState()` می‌زنند. با پول خودکار ۱۵ثانیه‌ای، احتمال هم‌زمانی دو pull واقعی است (نوشتن موازی روی Room/settingsMap و دو صفحه‌بندی).

#### B34-08 — دانلودر: نقطه‌های باقی‌مانده
`AndroidPorts.kt:417-438`: `instanceFollowRedirects = false` و شرط `responseCode !in 200..299 → «فایل به‌روزرسانی از سرور نیامد.»` (۳۰۱/۳۰۲ رایج مثل asset گیت‌هاب کار نمی‌کند). در `total > 60MB` با `return@withContext` بیرون می‌زند و فایل نیمه‌کاره (`update.apk`) را حذف نمی‌کند (در چند خطای بعدی `file.delete()` هست، در این یکی نیست). `conn.disconnect()` نیست. اعتبارسنجی‌ها (https، sha256، نام بسته، `archiveCode == expected && > current`، اشتراک کامل مجموعهٔ گواهی، `canRequestPackageInstalls`) درست و محکم‌اند، ولی هیچ تست واحدی برای شاخه‌های رد ندارند.

#### B34-09 — پوشش تست
فایل تازهٔ `Test34FixesTest.kt` فقط دامنه/تنظیمات/اعلان را می‌آزماید (۱۰ تست). برای سه تغییر حساس integration — rollback حذف `(AppController.kt:3780-3811)`، تک‌پول بودن `syncNowLocked`، و قفل `syncMutex` — تستی اضافه نشده و `Test29ControllerTest`/`IntegrationTest` فقط انتظارهای draft را عوض کرده‌اند. `FakeFamilyServer.getState()` هنوز `"settings" to emptyMap<String,Any?>()` (`Phase8MultiDeviceSyncTest.kt:139-147`) و بی‌قواعد owner/zod است؛ پس سبزبودن تست‌ها کیفیت واقعی را نمی‌سنجد.

#### B34-10 — `aiPending` مرده و کامنت اشتباه دربارهٔ `analyzePatterns`
`AppController.kt:1091` از test33 (`!= null`) به `== true` تغییر کرد. سرور: `settingsSchema.learning.aiPending = z.object({requestedAt: …}).nullable()` و `analyzePatterns` (`actions.ts:2598-2660`) همگام است و مستقیم `aiAnalysis` را ذخیره می‌کند و `aiPending` را هرگز ست نمی‌کند (probe [7] با `updateSettings` دستی هم فقط `accepted` را دیدیم). پس شاخهٔ «درخواست تحلیل ثبت شده؛ نتیجه پس از آماده شدن…» هرگز نمی‌آید و کامنت `:5449` («analyzePatterns only QUEUES the request; the written result arrives later») با سرور فعلی نمی‌خواند. اثرش عملاً بی‌ضرر است چون نتیجه بلافاصله با `pullServerState()` در `aiAnalysis` می‌آید (متن خلاصهٔ سرور هم در `refreshAll:1110` جای `resultFa` محلی را می‌گیرد).

#### B34-11 — آلارم‌های غیر-ایمنی دیگر پیش‌سینک نمی‌شوند
`Receivers.kt:73-93`: در test33 برای آلارم غیر-ایمنی یک `syncBlocking()` با `withTimeoutOrNull(3s)` بود و اگر `stillWanted == null` بود notify دوباره پس گرفته می‌شد. test34 آن را برداشته و فقط `refreshAlarmsBlocking()` محلی مانده (`.kt:86-91` این را رفع می‌کند که `fire` نسخهٔ کهنه را post می‌کرد — B33-11) ولی کامنت بالا هنوز رفتار قبلی را توصیف می‌کند. یعنی یادآور ناشتا/قبل ناهار/دو ساعت بعد روی گوشی دوم ممکن است fire شود حتی اگر گوشی اول همان چک را ثبت کرده باشد؛ `fire()` بعدش enqueueSync می‌فرستد. تصمیم محصولی است؛ کامنت/سند و تست را هم‌راستا کنید.

#### R34-01 — دادهٔ واقعی تازه در تست عمومی
`Test34FixesTest.kt:158-163`:
```kotlin
@Test fun exactNightLow64Then89Basal22To21AndRapid240() {
    // Live witness shape (synthetic dates): 64 at 03:10 Tehran,
    // 89 at 03:26, basal due 11:00, configured basal 22.
```
همین اعداد (۶۴، ۸۹، ۲۲→۲۱، ۲۴۰ با ضریب ۱٫۷) دقیقاً رویداد واقعی خانواده‌اند که در `nightLowReducesTodayBasal` (`:122-156`) هم با ۲۲ تکرار شده. مستقل از آن، R33-02 دست‌نخورده است: `grep -rn 316 app/src/test` = ۳۹ خط در ۷ فایل (`DomainGoldenTests.kt:1074-1075`, `BackendAuditRegressionTest.kt:63-232`, `Test13ReviewTest.kt:10-224`, `Test12ReviewTest.kt:49`, `BackendAuditIntegrationTest.kt:272,315`, `IntegrationTest.kt:480-504`, `Test29ControllerTest.kt:136,361`)، `grep -rn 2026-12-28 app/src/test` = ۱۱۵ خط در ۷ فایل، `Test29ControllerTest.kt:287` کامنت «(Vahab)» (این یکی از test33 هم بود).

#### R34-02/R34-03/R34-04 — مخزن و مستندات
- `README.md:11` و `README-fa.md:11` این بار هر دو `2.0.0-native-test34` شدند (نسبت به test33 بهتر)؛ ولی `README.md:20` و `README-fa.md:18` هنوز «اسکرین‌شات و تست‌ها فقط داده مصنوعی دارند» (نادرست)، `ROADMAP-SPEC-TASKS-fa.md:68` هنوز «چرخه test33» و `:65` «در این پروژه کد سرور نیست» (نادرست: `server/src` در مخزن است).
- `docs/SYNC-PROTOCOL-fa.md` (۱۰٬۷۹۱B، بدون تغییر) هیچ اشاره‌ای به رفتار test34 ندارد (پول ۱۵ثانیه‌ای، `getState` با ۱۰۰ ردیف `settingsHistory`، کلیدهای stripشده، `appUpdate`، پیام خانواده).
- `SECURITY.md:5` ادعای «از درخت فعلی حذف شده‌اند» برای `keystore.properties` و `STATE-fa.md` درست است؛ ولی کنار `server/.tsbuildinfo.server` و `client/src/source-snapshot` که **در HEAD هستند** و سه SHA قدیمی که هنوز ۲۰۰اند، تصویر کامل نیست. مجوز تازهٔ `REQUEST_INSTALL_PACKAGES` (`AndroidManifest.xml:13`) هم باید در README/SECURITY توضیح داده شود.

---

### وضعیت همهٔ اقلام s33-backend

#### بازبینی‌های همان دور (B33-01..14، R33-01..08)

| شناسه | وضعیت در test34 | شاهد (test34) |
|---|---|---|
| **B33-01** پیام خانواده روی سرور نیست ولی UI «ارسال شد» می‌گوید | **نیمه (بحرانی باقی)** | آفلاین: صف بی‌PIN حذف شد (`AppController.kt:5322-5328`، تست `Test29ControllerTest:210-222`) و متن صادق (`:5326-5327`). **آنلاین روی گوشی مالک هنوز `callPinWrite updateSettings` با `familyMessages` است (`:5290-5319`)؛ probe [2]: `ok:true`، `getState.settings.familyMessages? false`، `history reason "ارسال پیام خانواده"`، `settingsUpdatedAt advanced? true`، `peer getState familyMessages? false`، ذخیرهٔ مدیر با نسخهٔ قبلی → conflict.** ack: صف بی‌PIN حذف؛ روی همتا سرور رد می‌کند (probe [3])، روی مالک `ok:true` ولی strip+مهر+history و مهر محلی جلو نمی‌رود (probe-s34b). pull اکنون `familyMessages` محلی را نگه می‌دارد (`:5080-5088`). |
| **B33-02** حذف ثبت تزریقی از گوشی غیرمالک | **نیمه/اصلاح‌شده با دو اشکال تازه** | گیت مدیر (`:3705-3730`) + rollback پس از flush رد شده (`:3780-3811`). ولی B34-04 (busyGuard) آن را در اولین تلاش بی‌صدا بی‌اثر می‌کند؛ B34-05 (`pending`/`ask`/`recheck`/`basal` در `isDose` سرور) همچنان پوشش ندارد (probe [4]). |
| **B33-03** `actualReason` در `saveLogEdit` | **رفع‌شده** | `AppController.kt:3889-3905`؛ probe [5] `actualUnits=final+1 + actualReason → ok:true`؛ `basal + actualReason → ok:true`؛ `hypo → ok:true`. |
| **B33-04** `deleteFailed` روی ردیف synced | **رفع‌شده** | `AppController.kt:4621-4677` (pull سپس `SYNCED`؛ پیام تازه). |
| **B33-05** دو پول کامل در هر sync | **رفع‌شده (ولی جایگزینش B34-02)** | `:4740-4795` تک‌پول + `syncMutex`؛ ولی `MainActivity.kt:97` ۱۵ثانیه شد. |
| **B33-06** تقدم `fixedCoefficient` | **رفع‌شده** | `SettingsCodec.kt:40-49`؛ تست `Test34FixesTest.kt:97-114`. |
| **B33-07** `bypassSilentDnd` strip می‌شود | **نیمه** | نگهداری محلی روی pull (`:5090-5099`)؛ سرور هنوز ندارد (probe [1]: `bypassSilentDnd: false`) → به گوشی دیگر نمی‌رسد و اگر نقشهٔ خالی/تازه با pull بیاید محلی می‌ماند ولی سینک نیست. |
| **B33-08** `routineLearning` | **نیمه** | نگهداری محلی (`:5080-5088`)؛ سرور بدون آن (probe [1])؛ پیش‌فرض `enabled=true` (`SettingsCodec.kt:222`)؛ `lastAppliedMinutes` فقط prefs. |
| **B33-09** پیام قطع رضایت آفلاین | **رفع‌شده (جز جزئی)** | متن صادق (`:5674`)؛ محافظت محلی از برگشت `aiEnabled/aiAnalysis` (`:5101-5113`؛ `aiConsentAt` را پاک نمی‌کند). مسیر آنلاین همچنان پاک می‌کند. |
| **B33-10** دو گوشهٔ حذف از دفتر | **باز** | `AppController.kt:3742` هنوز `store.deleteLocalEntry("local-${e.localId}")` (و `AndroidPorts.deleteLocalEntry` با `byClientMutationId` می‌گردد → false)؛ و ردیف `serverId==null` با `clientMutationId` که سرور قبلاً پذیرفته پس از حذف محلی در pull برمی‌گردد (`:3735-3746`). |
| **B33-11** `Receivers.fire` با snapshot قدیم | **رفع‌شده** | `Receivers.kt:86-91` `fire(context, stillWanted, id)`. (حذف پیش‌سینک غیر-ایمنی → B34-11.) |
| **B33-12** رانر تست | **رفع‌شده** | `tools/run-unit-tests.sh:19-27` کشف خودکار از `debugUnitTest` با ۷ استثنا؛ کلاس‌های ناموجود رفتند. |
| **B33-13** مستندات/نسخه | **نیمه** | READMEها test34 شدند؛ ROADMAP (test33، «کد سرور نیست»)، README:20 («فقط داده مصنوعی»)، SYNC-PROTOCOL دست‌نخورده. |
| **B33-14** مهاجرت ۰۷:۳۰→۰۹:۰۰ | **نیمه** | `fastingWindowMigrated` اضافه شد ولی از سرور strip می‌شود (probe [6]) → B34-03؛ خواندن مردهٔ `familyMessages`/`educationProgress` از `getState` هنوز آن‌جا است (`:5120-5155`) ولی حالا بی‌ضرر. |
| **R33-01** «یادآوری محمد» روی قفل‌صفحه | **رفع‌شده** | `AlarmNotifications.kt:75,162` «یادآوری قند»؛ grep خالی. |
| **R33-02** ۳۱۶ و ۲۰۲۶-۱۲-۲۸ در تست‌ها | **باز و بدتر** | ۳۹ خط/۷ فایل و ۱۱۵ خط/۷ فایل دست‌نخورده + دادهٔ واقعی تازه در `Test34FixesTest.kt:122-163` → R34-01. |
| **R33-03** `.tsbuildinfo.server` | **باز** | HEAD ۲۰۰، ۱۶۵٬۵۵۷B؛ `.gitignore` فاقد `*.tsbuildinfo*`. |
| **R33-04** `client/src/source-snapshot` | **باز** | ۱۰۰ فایل، ۲٫۳MB، ۴ فایل «پدرام»، HEAD ۲۰۰. |
| **R33-05** «پدرام» و ۸۴۴۵ | **باز** | `server/src/actions.ts:2017,2062`؛ `docs/UI-UX-ROADMAP-fa.md:156,160,171`؛ `client/src/platform.ts:480-489`؛ `platform.test.ts:271-335` (سرور/client/docs بایت‌به‌بایت همان test33). |
| **R33-06** پاک‌سازی/خصوصی‌سازی مخزن | **باز** | ۲۰۲۶-۱۲-۲۹: هر دو مخزن public؛ ۱۷۰ کامیت؛ SHAهای قدیمی و HEADها هنوز ۲۰۰ → R34-02 و رانبوک. |
| **R33-07** `package.json`/شاخهٔ `test24-push` | **باز** | `package.json` یک‌خطی بی‌`packageManager`؛ شاخهٔ `test24-push 312bf0617b14` هنوز هست. |
| **R33-08** ادعاهای SECURITY/README | **باز/نیمه** | ادعای HEAD درست؛ «فقط داده مصنوعی» و «کد سرور نیست» نادرست → R34-03/R34-04. |

#### اقلام قدیمی‌تر s33 که در test34 تغییر کردند یا همچنان مهم‌اند

| شناسه | وضعیت | شاهد |
|---|---|---|
| B1 گرد کردن `roundDoctor` | باز (بیتغییر؛ `SnackRule.kt` فقط متن عوض کرد) | سرور همچنان ceil/floor |
| B2 پیام denied/corrupt | باز | `getState` هنوز `accessMessage` و `settingsCorrupt` را بدون `message` می‌دهد؛ سرور بیتغییر |
| B5 `remindNight` | باز | probe [1]: `remindNight: false` (نه در schema؛ در pull هم نگه‌داشته نمی‌شود → بدتر جزئی) |
| B7 کلیدهای تازه در schema | باز | probe [1] همهٔ ۸ کلید false (به‌جز نگه‌داری محلی) |
| B8 `basalUnits=0` | باز | `SettingsValidation.kt:194` بیتغییر |
| B9 فیلدهای نادیدهٔ getState (`favorites/usualMeals/unknownFoods/settingsHistory/educationRead`) | باز | pull بیتغییر؛ probe [10]: `educationRead:["hypo"]` هنوز نادیده |
| B10 R1 تأیید pending همتا | باز در سرور | سرور بیتغییر |
| B11 J5 پیام pending مبهم | باز | سرور بیتغییر (`actions.ts`، `snack-rule.ts`) |
| B12 `dosePurpose` | باز | grep سرور/وب = ۰ |
| B13 تست قرارداد bun | باز | `server/src/*.test.ts` بیتغییر |
| B17 مستندات | نیمه | بالا (B33-13) |
| B18/B19/B20/B21 | باز | بالا (R33-03/04/05/08) |

---

### وضعیت زندهٔ حریم خصوصی (curl امروز ۲۰۲۶-۱۲-۲۹، بعد از کامیت `4d5a4c62a12d`)

| URL / چیز | نتیجه |
|---|---|
| `api.github.com/repos/VahidKaveh/pediatric-diabetes-app-` | `private=false`, `visibility=public`, `default_branch=main`, `pushed_at=2026-12-29T08:51:51Z`, `size=5648` |
| `api.github.com/repos/VahidKaveh/Diabet` | `private=false`, `visibility=public`, `pushed_at=2026-12-26T23:43:03Z` |
| `branches` | `main 4d5a4c62a12d`، `test24-push 312bf0617b14` (هنوز) |
| کامیت‌های اخیر / ایمیل | `4d5a4c62a12d` (2026-12-29T08:51:50Z، `Vahab Kaveh <vahabkaveh@gmail.com>`، +۱۶۸۲/−۳۴۱)، `b86eb9c0d66e`؛ ۱۷۰ کامیت (`page=170` آخر) |
| `raw…/4d5a4c62a12d/keystore.properties` | **۴۰۴** |
| `raw…/4d5a4c62a12d/STATE-fa.md` | **۴۰۴** |
| `raw…/bca1306b69/keystore.properties` | **۲۰۰، ۲۴۳B** (پیام کامیت هم هنوز «316 correction = 2 units») |
| `raw…/9367e61b59/STATE-fa.md` | **۲۰۰، ۱۰٬۷۰۹B** |
| `raw…/9587aa4cc9/server/src/source-texts.ts` | **۲۰۰، ۲۶٬۵۱۲B** |
| `raw…/4d5a4c62a12d/server/.tsbuildinfo.server` | **۲۰۰، ۱۶۵٬۵۵۷B** (در HEAD) |
| `raw…/4d5a4c62a12d/client/src/source-snapshot/App.tsx.txt` | **۲۰۰، ۴۶۷٬۵۷۶B** (در HEAD؛ ۱۰۰ فایل، ۲٫۳MB) |
| `raw…/4d5a4c62a12d/package.json` | **۲۰۰، ۸۴۶B** (یک‌خطی، بی `packageManager`) |
| `raw…/4d5a4c62a12d/docs/SYNC-PROTOCOL-fa.md` | **۲۰۰، ۱۰٬۷۹۱B** (بدون تغییر) |
| اسکن HEAD برای نام‌ها (مرز کلمه) | وهاب/ندا/محمد: ۰ (تغییر مثبت: «یادآوری محمد» رفت)؛ «Vahab» در `Test29ControllerTest.kt:287`؛ «پدرام» در `server/src/actions.ts:2017,2062` + `docs/UI-UX-ROADMAP-fa.md:156-171` + ۴ فایل source-snapshot |
| «۳۱۶» / «۲۰۲۶-۱۲-۲۸» | ۳۹ خط / ۱۱۵ خط در ۷ فایل تست + اعداد واقعی تازه در `Test34FixesTest.kt:122-163` |
| دستور واقعی پزشک | `Models.kt:142-149` (`COEFFICIENT=1.5`، `BASAL_UNITS=21.0`، `BASAL_TIME="11:00"`)، README/README-fa |
| `.gitignore` | فاقد `*.tsbuildinfo*`؛ `keystore.properties`/`STATE-fa.md`/`*.keystore` دارند |

---

### رانبوک پاک‌سازی مخزن (به‌روزشده برای test34 — همه هنوز لازم است)

**گام ۱ — فوری: چرخش کلید/رمز امضا.** رمز keystore در `bca1306b69/keystore.properties` علناً خوانده می‌شود (۲۴۳B). اگر APK با همان کلید نصب شده: `keytool -storepasswd` و `keytool -keypasswd` روی همان keystore؛ امن‌تر: کلید تازه بیرون مخزن (`~/diabetes-private/ckar-release.keystore`) با alias بی‌نام، `keystore.properties` خصوصی بیرون مخزن و فقط `CKAR_KEYSTORE_PROPERTIES` در env. توکن دستگاه‌ها را (اگر دسترسی دارید) باطل و دوباره جفت کنید. (`app/build.gradle.kts` فقط `localProp(...)`/`CKAR_KEYSTORE_PROPERTIES` می‌خواند.)

**گام ۲ — فوری: خصوصی‌کردن مخزن‌ها تا پایان پاک‌سازی.**
```bash
gh repo edit VahidKaveh/pediatric-diabetes-app- --visibility private --accept-visibility-change-consequences
gh repo edit VahidKaveh/Diabet --visibility private --accept-visibility-change-consequences
# حذف کامل Diabet فقط با تأیید صریح خودت (برگشت‌ناپذیر):
# gh repo delete VahidKaveh/Diabet --yes
```

**گام ۳ — پاک‌سازی HEAD پیش از بازنویسی تاریخچه.**
۱) `Test34FixesTest.kt:122-163` و ۳۱۶/۲۰۲۶-۱۲-۲۸ در ۷ فایل را با اعداد و تاریخ مصنوعی هم‌ارز عوض کن (R34-01)، «(Vahab)» را از `Test29ControllerTest.kt:287` بردار.
۲) «پدرام» → «تحلیل هوش مصنوعی» در `server/src/actions.ts:2017,2062` و `docs/UI-UX-ROADMAP-fa.md:156-171`؛ پورت `8445` را در `client/src/platform.ts:480-489` و `platform.test.ts:271-335` بی‌نام/تنظیم‌پذیر کن (R33-05).
۳) `git rm --cached server/.tsbuildinfo.server` + `*.tsbuildinfo*` در `.gitignore`؛ `client/src/source-snapshot/` را حذف کن (R33-03/04).
۴) `package.json` را مرتب با `packageManager: "bun@1.3.10"` برگردان؛ شاخهٔ `test24-push` را حذف کن (R33-07).
۵) README/ROADMAP/SYNC-PROTOCOL/SECURITY را با واقعیت test34 هم‌راستا کن (R34-03/04).
۶) B34-01..B34-08 و باقی B33 را در HEAD درست کن.

**گام ۴ — بازنویسی تاریخچه (یکی از دو مسیر).**
مسیر الف (توصیه‌شده): clone تازه → `git checkout --orphan clean-main` → `git add -A && git commit -m "Native test34: clean initial history"` → `git branch -M main` → `git push --force origin main:main` → `git push origin --delete test24-push`.
مسیر ب (`git filter-repo`): حذف مسیرهای `keystore.properties`, `STATE-fa.md`, `server/src/source-texts.ts`, `server/.tsbuildinfo.server`, `client/src/source-snapshot`؛ `--replace-text` برای رمزها/اسلاگ/prefix/`mohammad-diabetes`/`316==>312`/`پدرام`/`یادآوری محمد`؛ `--message-callback` برای پیام `bca1306b69` («316 correction = 2 units»)؛ `--email-callback` به noreply (`<ID>+vahab2@users.noreply.github.com`) و روشن‌کردن «Block command line pushes that expose my email»؛ سپس `git push --force --mirror origin`.
(جای رمزها را از `keystore.properties` قدیمی بردار و در گزارش/چت ننویس.)

**گام ۵ — تیکت پشتیبانی GitHub** برای حذف آبجکت‌های کش‌شده با SHAهای `bca1306b69`، `9367e61b59`، `9587aa4cc9` و کامیت‌های `.tsbuildinfo.server`/source-snapshot.

**گام ۶ — بررسی بعد از پاک‌سازی.**
```bash
for u in \
 "https://raw.githubusercontent.com/VahidKaveh/pediatric-diabetes-app-/bca1306b69/keystore.properties" \
 "https://raw.githubusercontent.com/VahidKaveh/pediatric-diabetes-app-/9367e61b59/STATE-fa.md" \
 "https://raw.githubusercontent.com/VahidKaveh/pediatric-diabetes-app-/9587aa4cc9/server/src/source-texts.ts" \
 "https://raw.githubusercontent.com/VahidKaveh/pediatric-diabetes-app-/4d5a4c62a12d/server/.tsbuildinfo.server"; do
  curl -s -o /dev/null -w "%{http_code} $u\n" "$u"; done     # همه ۴۰۴/۴۰۳
grep -rnE "p-dybt|kar\.cv|8445|پدرام|یادآوری محمد|mohammad-diabetes|/home/hatch|Live witness|([^0-9]316[^0-9])" \
  --exclude-dir=.git --exclude-dir=source-snapshot --exclude=.tsbuildinfo.server .
gitleaks detect --source . --redact
```

---

### آنچه تست شد چگونه (و چه چیزی قابل تأیید نبود)

**۱) اسنپ‌شات و diff**
```bash
cd /workspace/work/diabetes-app
C33=gh33/pristine/pediatric-diabetes-app--b86eb9c0d66e; C34=gh34/pristine/c34
diff -rq $C33/server/src $C34/server/src && echo "server/src identical"   # identical
diff -rq $C33/client/src $C34/client/src && echo "client/src identical"   # identical
diff -rq $C33/docs $C34/docs && echo "docs identical"                     # identical
find $C34/app/src/main -name '*.kt' | wc -l   # 82
find $C34/app/src/test -name '*.kt' | wc -l   # 45
grep -rc "@Test" --include='*.kt' $C34/app/src/test | awk -F: '{s+=$2} END {print s}'   # 407
diff -rq $C33 $C34 | grep -v '/.git/' | wc -l   # 44
```

**۲) پروب‌های واقعی سرور (bun + SQLite درون‌حافظه)**
```bash
cd /workspace/work/diabetes-app/scratch/s34-backend/harness
diff -rq server-src /workspace/work/diabetes-app/gh34/pristine/c34/server/src   # خالی
/workspace/.bun/bun-linux-x64/bun run probe-s34.ts > ../probe-s34.out
/workspace/.bun/bun-linux-x64/bun run probe-s34b.ts > ../probe-s34b.out
```
- `probe-s34.ts`: [1] کلیدهای test34 در glad (appUpdate/familyMessages/routineLearning/educationProgress/fastingWindowMigrated/bypassSilentDnd/doctorTitration/standards/remindNight) + DB خام؛ [2] `sendFamilyMessage` آنلاین + اثر CAS + دید همتا؛ [3] ack همتا با PIN؛ [4] `deleteEntry` همتا/مالک روی pending/injected/basal/glucose؛ [5] `saveLogEdit` meal/basal/hypo؛ [6] `fastingWindowMigrated` با ۰۷:۳۰؛ [7] `setLearningSetting`/`decideAnalysisSuggestion`؛ [8] کلیدهای اضافه در payload (`pendingRemindAtMs`, `mergedCorrectionEntryId`)؛ [9] اندازهٔ getState با ۴ و ۱۰۰ ردیف تاریخچه؛ [10] `markEducation`/`educationRead`.
- `probe-s34b.ts`: ack مالک، جلو رفتن `settingsUpdatedAt` سرور و conflict ذخیرهٔ بعدی با مهر قبلی.
- خروجی‌ها: `scratch/s34-backend/probe-s34.out`، `probe-s34b.out`.

**۳) بررسی زندهٔ GitHub** — curlهای بخش «وضعیت زنده».

**قابل تأیید نبود:**
- کامپایل/اجرای Kotlin: ۸۲ فایل main و ۴۰۷ `@Test` اجرا نشدند؛ سازگاری امضاها (`notifyAdvice` سه پارامتر تازه، `appVersionCode`/`downloadAndInstallUpdate` با پیش‌فرض در `Ports.kt`، import کامل `kotlinx.coroutines.sync.Mutex`، `updateAvailableFa` در `UiModels.kt:52`، `onInstallUpdate` در `HomeScreen.kt:71,110-117` و `DiabetesApp.kt:152,394`) با خوانش بررسی شد، ولی جایگزین کامپایلر نیست.
- رفتار واقعی دانلود/نصب اندروید (`getPackageArchiveInfo` روی امضای v2، `signingInfo` آرشیو، `canRequestPackageInstalls`، FileProvider) فقط از روی کد.
- سرور واقعی خانواده (deployشده) و SDK `@hatch/space-sdk` در دسترس نبود؛ اثر هر اصلاح سرور پس از deploy با `getState` زنده باید تأیید شود.
- اینکه گوشی مادر روی سرور `owner` است یا `peer` معلوم نیست؛ B34-05 و رفتار حذف فقط در حالت peer (و طبق `ownerAccess` حتی `manager`) صدق می‌کند؛ ارسال آنلاین پیام خانواده روی گوشی owner «ارسال شد» می‌گوید (B33-01) و روی peer صادق است.
- تعداد واقعی `settingsHistory` و ردیف‌ها روی سرور خانواده معلوم نیست؛ اندازه‌ها با دادهٔ ساخت پروب [9] اندازه‌گیری شد.

---

### مسیرها و پیوست‌ها
- این گزارش: `work/diabetes-app/review/s34-backend.md`
- هارنس و پروب‌ها: `work/diabetes-app/scratch/s34-backend/harness/` (`probe-s34.ts`, `probe-s34b.ts`, `server-src` همسان `c34/server/src`, `drizzle`, `v6h.ts`, `settings13.ts`, `probe-v7a.ts`)
- خروجی‌ها: `work/diabetes-app/scratch/s34-backend/probe-s34.out`, `probe-s34b.out`
- diffها: `work/diabetes-app/scratch/s34-backend/diff-{AppController,AndroidPorts,Ports,SettingsCodec,EntryCodec,AndroidManifest.xml,file_paths.xml,MainActivity,AppViewModel,build.gradle.kts,README.md,README-fa.md,run-unit-tests.sh,IntegrationTest,Test29ControllerTest,Phase8MultiDeviceSyncTest}.txt`
- گزارش قبلی مرتبط: `work/diabetes-app/review/s33-backend.md`
- درخت مبنا: `work/diabetes-app/gh34/pristine/c34` (دست‌نخورده)
## هوشمندی — بازبینی سخت‌گیرانهٔ test34

**اسنپ‌شات (frozen، فقط‌خواندنی):** `VahidKaveh/pediatric-diabetes-app-` HEAD `4d5a4c62a12d` — `versionName = 2.0.0-native-test34`، `versionCode = 64`، ۴۴ فایل تست، ۴۰۷ `@Test` (تأیید شد). مسیر محلی: `work/diabetes-app/gh34/pristine/c34/`؛ مبنای دیف: `work/diabetes-app/gh33/pristine/pediatric-diabetes-app--b86eb9c0d66e/` (test33، `b86eb9c0d66e`).

**راستی‌آزمایی برابری سرور:** `diff -rq` روی `server/`، `client/` و `docs/` بین test33 و test34 **خالی** است — یعنی سرور (و اسکیمای `settingsSchema` در `server/src/actions.ts:123-231`) عیناً همان test33/test13 است. تنها یک کامیت کلاینت/UI/تست آمده است. پس هرچه در s33-smart دربارهٔ «سرور strip می‌کند» نوشته شد، **بدون تغییر برقرار است** (پروب [0] این گزارش دوباره تأییدش کرد).

در این محیط JDK/kotlinc/Android SDK نیست: Kotlin فقط **ایستا** خوانده شد (هرگز کامپایل/اجرا نشده)؛ `RoutineLearning` به پایتون پورت و روی تاریخچهٔ مصنوعی شبیه‌سازی شد (`sim_routine34.py`)؛ رفتار سرور با `bun` روی SQLite درون‌حافظه و handlerهای واقعی `actions.ts` پروب شد (`probe-s34.ts`). مسیرهای کوتاه: `domain/…`، `integration/…`، `ui/…`، `platform/…`، `sync/…` نسبت به `app/src/main/java/ir/ckar/diabetesapp/` و `test/…` نسبت به `app/src/test/java/ir/ckar/diabetesapp/`.

---

### حکم

test34 در **چهار جبههٔ هوشمندی، رفع واقعی و قابل‌اثبات آورده است**: جدول پزشک دیگر دوزِ تزریق‌نشده/جاافتاده را نمی‌شمارد (S33-01 رفع)، تحلیل AI پیشنهادها را نشان می‌دهد و accept/reject کار می‌کند (پروب [1])، کلیدهای یادگیری UI گرفتند و `learningSuggestion` نمایش داده می‌شود، و یادگیری روتین/پیام خانواده/پیشرفت آموزش/`bypassSilentDnd` پس از pull دیگر ریست نمی‌شوند (S33-02 نیمهٔ کلاینت رفع). متن لغو رضایت، پیام خانوادهٔ بی‌PIN و حذف/ویرایش هم صادق‌تر شدند. قفل‌های ایمنی (شب/پایه/افت ناتمام/ممنوعیت اصلاحی ۲۲:۳۰–۰۵:۰۰ و «ده دقیقه دیگر می‌زنم») هم درست سیم‌کشی شده‌اند.

ولی **یک تغییر تازهٔ «هوشمند» بی‌گارد و خطرناک است** و دو نیمه‌کارِ جدی در دلِ همان تغییرات را باز کرد:

۱) **قاعدهٔ «قند زیر ۸۰ → پایهٔ امروز −۱» اکنون خودکار و بدون تأیید مدیر اعمال می‌شود** (S34-01، بحرانی): هر قند زیر ۸۰ در هر ساعتی از امروز (حتی قند پایین بعد از انسولین سریع ناهار یا قند چسبیده به یک وعده/افت) پایهٔ امروز را −۱ می‌کند و همان عدد کاهش‌یافته در کارت خانه، اعلان آلارم و **ثبت تزریق** می‌نشیند. این هم با متن دستور خود برنامه (`AppController.kt:1054`: «ناشتای زیر ۸۰: همان روز پایه −۱») نمی‌خواند، هم با ادعای «قانون پلکانی فقط با تأیید مدیر» و doc خود فایل (`DoctorTitration.kt:3-6`: «proposal-only … a manager confirms before any setting changes»)، هم اگر پایه ساعت ۱۱ تزریق شده باشد ولی هنوز ثبت نشده باشد، بعد از قند پایین ساعت ۱۴ عدد «۲۰» به‌جای «۲۱» به‌عنوان تزریق واقعی ثبت و به پزشک گزارش می‌شود.

۲) **پیش‌نویس‌های «تأییدنشده» (unconfirmedDraft) که test34 در هر تصمیم Inject می‌سازد، به منطق‌هایی چسبیده‌اند که پیش‌تر ردیف pending نداشتند**: نمونهٔ یادگیری روتین (`RoutineLearning.kt eventOfEntry`)، «وعده امروز ثبت شد» برای خاموش‌کردن آلارم قبل وعده (`Alarms.kt:657-699`)، `nextMealUnlogged` (`SnackRule.kt:174-190`)، ردیف گزارش پزشک و خلاصهٔ امروز (S34-02، بالا). یعنی یک پیش‌نویس رهاشده می‌تواند آلارم قند قبل ناهار را «انجام‌شده» فرض کند، وسط وعده‌های بعدی به یادگیری زمان وعده نمونه بدهد و گیت میان‌وعده را عوض کند.

۳) **سوییچ «اعمال یادگیری روی دوز میان‌وعده» که در test34 برای اولین بار قابل روشن‌شدن شد (`setLearningSetting` + سه سوییچ)** مسیر مردهٔ `applyToDose` را زنده می‌کند؛ سرور دوز میان‌وعده را با `learning.ts` خودش بازحساب و هر اختلاف >۰٫۰۰۱ را **رد** می‌کند (`actions.ts:971-980`). هیچ تست/پروبی نشان نداده پورت Kotlin (`Learning.kt`) با `learning.ts` روی یک دادهٔ واقعی به همان `finalUnits` می‌رسد؛ حتی یک تفاوت کوچک (مثلاً `snackBiasUnits` وقتی ضریب ۰ است: ۱٫۰ در Kotlin، ۱٫۲ در TS) ثبت را در صف FAILED می‌نشاند (S34-03، بالا).

۴) **پایگاه‌های باقی‌ماندهٔ s33**: پیام خانواده هنوز بین گوشی‌ها نمی‌رسد و متن «ارسال شد»/«فقط به گوشی انتخاب‌شده می‌رسد» خلاف واقع است؛ `educationProgress` هنوز بین گوشی‌ها همگام نمی‌شود؛ `applyBackupSettings` هنوز `routineLearning` را نگه نمی‌دارد؛ پرچم `fastingWindowMigrated` را سرور strip می‌کند و migrate ۰۷:۳۰→۰۹:۰۰ پس از هر pull (هر ۱۵ ثانیه با sync سریع) دوباره می‌افتد؛ قید بین‌رویدی «صبحانه» یک رویداد فانتوم است که یادگیری ناشتا را در ساعت مدیر منجمد می‌کند (S34-04)؛ قید قبل خواب→چک شب جاافتاده است؛ پینگ‌پنگ هدف در دادهٔ متناوب (N2) عیناً مثل test33 با ۲۳ تغییر در ۳۰ روز باقی است (S34-05)؛ متن رضایت AI نام ارائه‌دهنده را ندارد و فهرست داده‌ها با دادهٔ واقعی نمی‌خواند (S34-06)؛ تصمیم پیشنهاد AI از مسیر سنگین `updateSettings` می‌رود نه `updateLearningState` (S34-07).

از ۲۲ آیتم `s33-smart` (S33-01…22): **۶ رفع** (01، 05، 06، 10، 14، 18)، **۱۲ نیمه** (02، 03، 04، 07، 08، 09، 11، 12، 15، 16، 17، 22)، **۴ باز** (13، 19، 20، 21). **۱۸ آیتم تازهٔ S34-01…S34-18** پیشنهاد می‌شود: ۱ بحرانی، ۲ بالا، ۷ متوسط، ۸ کم.

---

### چه چیزی درست شد (شاهد در gh34)

| مورد | شاهد | چه چیزی را واقعاً حل کرد |
|---|---|---|
| S33-01 جدول پزشک | `DoctorReport.kt:72-76, 111-123, 78-109, 224-225`؛ `Test34FixesTest.kt:19-71` | `givenUnits` فقط `status=="injected"` و `actualUnits ?: finalUnits`؛ `basal` فقط `done`؛ `glucoseBefore` آخرین قند ۰..۹۰ دقیقهٔ قبل را هم می‌بیند؛ `glucoseAfter` پنجرهٔ ۹۰..۱۸۰ و برش در وعدهٔ بعد و ترجیح برچسب «دو ساعت بعد»؛ `foodReportRows` هم فقط injected. تست واقعاً همین سلول‌ها را می‌سنجد. |
| S33-06 `checkAlarms` و برچسب خواب | `Alarms.kt:728-729, 924-925` (اکنون `effAlarms`)؛ `AppController.kt:2630-2635` (`lastLearnedTimes["bedtime"] ?: settings.alarms.bedtime.time`) | ادغام «چک دوساعتگی در خواب» و مرز خواب حالا با bedtime یادگرفته سنجیده می‌شود؛ برچسب «قبل خواب» هم با bedtime واقعی هم‌خوان شد. |
| S33-10 کلید یادگیری + نمایش پیشنهاد | `ManagerScreens.kt:602-630, 795-810`؛ `AppController.kt:5544-5595`؛ `AppController.kt:3115-3127` | سه سوییچ مدیر (enabled/doctorConfirmed/applyToDose) با وابستگی درست؛ `result.learningSuggestion` به‌صورت «پیشنهاد یادگیری (اعمال نشده): …» در کارت تصمیم؛ سرور همین سه کلید را می‌پذیرد (پروب [2]). |
| S33-04 بخش عمدهٔ کلاینت | `AppController.kt:1091-1130`؛ `ManagerScreens.kt:760-790`؛ `UiModels.kt:277-281`؛ `AppController.kt:5600-5645` | `suggestions` پارس و با دکمهٔ «با پزشک مطرح می‌کنم / رد» نمایش می‌شود؛ `resultFa` اکنون خلاصهٔ سرور را بر متن محلی ترجیح می‌دهد؛ `requestAnalysis` بدون aiEnabled خطای صریح می‌دهد؛ تصمیم مدیر واقعاً روی سرور می‌نشیند (پروب [1]). |
| S33-02 بخش pull | `AppController.kt:5076-5090, 5091-5099` | پس از pull، `routineLearning`، `familyMessages`، `educationProgress` و `alarms.bypassSilentDnd` از map محلی برگردانده می‌شوند؛ خاموش‌کردن یادگیری یا قفل دستی مدیر دیگر با pull پاک نمی‌شود. |
| S33-03 بخش صف | `AppController.kt:5323-5333, 5400-5415`؛ `Test29ControllerTest.kt:208-222` | «دیدم» غیرمدیر دیگر `updateSettings` بی‌PIN صف نمی‌کند؛ ارسال ناموفق/بی‌جفت‌سازی متن صادق گرفت («به سرور نرسید… مدیر دوباره ارسالش کند»). |
| S33-05 لغو رضایت آفلاین | `AppController.kt:5677-5703` | متن آفلاین اکنون صریح می‌گوید «روی سرور هنوز پاک نشده… با رمز دوباره قطع رضایت را بزن»؛ آنلاین هم پیام موفق دارد. |
| S33-11 آلودگی `educationRead` | `AppController.kt:1360-1371` | `dismissDailyTip` دیگر `markEducation("daily-tip")` صف نمی‌کند؛ فقط محلی ذخیره و `refreshAll` می‌شود. |
| S33-07 طبقه‌بندی پراکندگی | `RoutineLearning.kt:284-296`؛ `Test34FixesTest.kt:200-223` | `shareNear` اضافه شد؛ دادهٔ متناوب ۱۲:۰۰/۱۳:۰۰ در پورت `VARIABLE` می‌شود و damping فعال است (سهم ۰٫۵۲<۰٫۶ — شبیه‌سازی T1). |
| S33-08 بخش قید | `RoutineLearning.kt:588-632`؛ `ManagerSubScreens.kt:281-287` | چهار فاصلهٔ کمینه (ناشتا→صبحانه→ناهار→شام→قبل خواب) و `constraintNoteFa` در صفحهٔ آلارم‌ها (با ایرادهای S34-04). |
| S33-09 یادگیری «قبل وعده» | `RoutineLearning.kt:330-337, 445-448, 506-510` | برچسب‌های «قبل ناهار/قبل شام» دوباره نمونهٔ واقعی‌اند؛ نمونهٔ وعده فقط −۱۵ می‌شود و دیگر −۱۵ دوباره از میانه کم نمی‌شود (T3: قند ۱۲:۳۰ + ناهار ۱۳:۲۰ → هدف ۱۲:۳۰؛ T3b: ناهار ۱۳:۱۵ → هدف ۱۳:۰۰). |
| S33-14 متن MealGuidance | `MealGuidance.kt:148` | «… در ساعت …». |
| S33-18 شمارش تعارض | `AppController.kt:746-751` | پیام «و N مورد دیگر هم هست». |
| S33-12 محلی | `AppController.kt:5091-5099` | `bypassSilentDnd` پس از pull به `true` برنمی‌گردد (فقط همان گوشی؛ سرور ندارد). |
| `mealCoefficientOf` | `DoctorTitration.kt:76-86`؛ `DomainGoldenTests.kt:1015-1045` | وعدهٔ `not_injected`/`pending` دیگر شاهد افزایش ضریب نمی‌شود؛ گلدن‌تست درست شد (قبلاً بدون وعدهٔ تزریق‌شده streak نمی‌ساخت). |
| اصلاحی شبانه | `StandaloneCorrection.kt:25-28, 78-86`؛ `SnackRule.kt:370-375` | ممنوعیت اصلاحی خودکار از ۰۰:۰۰–۰۵:۰۰ به **۲۲:۳۰–۰۵:۰۰** گسترش یافت؛ تست `Test34FixesTest:73-96`. |
| گیت افت ناتمام | `PostMealCorrection.kt:104-110`؛ `StandaloneCorrection.kt:86-92`؛ `AppController.kt:2181, 2195` | وقتی `hypoStartedAtMs != null` اصلاحی دو ساعت بعد و مستقل مسدود است (هر دو نقطهٔ فراخوانی). |
| پیش‌نویس pending بازگشته | `AppController.kt:1997-2036, 3335-3345, 3160-3170`؛ `Alarms.kt:743-754`؛ `EntryCodec.kt:74` | «زدی؟»/یادآور ۱۵ دقیقه زنده شد؛ «ده دقیقه دیگر می‌زنم» با `pendingRemindAtMs`؛ انتخاب «ساعت واقعی تزریق» در صفحهٔ تأیید اضافه و در `confirmPendingInternal:3411` واقعاً استفاده می‌شود؛ تیک هشدار در پیش‌نویس حفظ می‌شود. |
| `useFixedCoefficient` | `SettingsCodec.kt:40-46, 87-101`؛ `Test34FixesTest.kt:114-127` | فقط وقتی `useFixedCoefficient` روشن است `fixedCoefficient` ضریب‌ها را تخت می‌کند. |
| sync سریع | `AppController.kt:4740-4795` (تک‌پرواز، یک pull)، `MainActivity.kt:94-98` (هر ۱۵ ثانیه quiet) | pull اضافه حذف شد؛ اما اثرات روی حالت یادگیری/تنظیمات در S34-10 و S34-11 بررسی شود. |
| اعلان توصیه | `AlarmFollowUp.kt:204-218`؛ `AlarmNotifications.kt:136-150`؛ `Test34FixesTest.kt:98-112` | اعلان یک‌بارهٔ توصیه با sweep آلارم‌ها لغو نمی‌شود؛ کانال بر اساس sound/vibrate/bypass ساخته می‌شود. |
| کشف پویای تست | `tools/run-unit-tests.sh:20-31` | کلاس‌ها از خروجی کامپایل پیدا می‌شوند (با استثناهای باقی‌مانده، S34-16). |
| گزارش صفحه‌ای پزشک | `LogReportScreens.kt:171-224`؛ `UiModels.kt:222-225`؛ `AppController.kt:1608-1635` | سه کارت جدا (جدول پزشک/گزارش غذا/خلاصه)، بازه با ✓، و گزارش غذا وقتی قندی نیست هم دیده می‌شود. |

---

### جدول اقدام برای ایجنت

| شناسه | نوع (اضافه/اصلاح/حذف) | شدت | محل (فایل:خط) | کار دقیق | معیار پذیرش/تست |
|---|---|---|---|---|---|
| S34-01 | اصلاح | **بحرانی** | `domain/DoctorTitration.kt:203-258, 274-292`؛ `integration/AppController.kt:517-522, 2612-2629, 2706-2717` | (۱) قاعدهٔ پایه‌ی پایین را **پیشنهاد** کن نه تغییر خودکار: `recordBasalWithTime`/`basalDetailText`/اعلان آلارم باید مقدار دستور (`settings.dose.basalUnits`) را نشان دهند و مقدار کاهش‌یافته فقط با `applyTitration` (تأیید مدیر با PIN) در `settings.dose.basalUnits` بنشیند؛ یا اگر تصمیم صاحب اپ «اعمال خودکار همان روز» است، حداقل (الف) دامنهٔ تریگر را به همان چیزی که متن دستور خودتان می‌گوید محدود کن (برچسب ناشتا/۳ بامداد/چک شب یا فقط قندهای پیش از ساعت پایه) و قندهای وعده/افت بعد از انسولین سریع را حذف کن (`EntryKind.MEAL/HYPO` و `readings`)، (ب) در اعلان آلارم و کارت خانه دلیل کاهش را بنویس، (ج) `basalDetailText` از `faNum(rule.basalStepUnits)` استفاده کند نه «یک واحد». | تست: قند ۶۴ ساعت ۱۵:۰۰ بعد از اصلاحی ناهار → `effectiveBasalToday.reduced == false`؛ قند ۶۴ ساعت ۰۳:۰۰ → پیشنهاد `BASAL_DOWN` با `appliedKeys` خالی و `recordBasal` بدون تأیید مدیر `basalUnits == settings.dose.basalUnits`؛ پس از `applyTitration` کاهش در تنظیمات و `basalUnits` تزریق‌شده برابر ۲۰؛ تست متن اعلان پایه شامل «کمتر» و دلیل؛ تست `Tests33?` موجود حفظ شود. |
| S34-02 | اصلاح | **بالا** | `domain/RoutineLearning.kt:309-322`؛ `domain/Alarms.kt:657-664, 680-699`؛ `domain/SnackRule.kt:174-190`؛ `domain/TodaySummary.kt:40-47`؛ `domain/DoctorReport.kt:68-76` | پیش‌نویس‌های `payload["unconfirmedDraft"] == true` (یا `syncState=="LOCAL_ONLY" && status=="pending"`) از هر جا که «وعده ثبت‌شده» را می‌سنجد کنار بگذار: `eventOfEntry` MEAL فقط `injected/no_insulin/not_injected`؛ `loggedMealToday` و `recentFoodBefore` و `nextMealUnlogged` وضعیت `pending` را غذا فرض نکنند؛ `doctorTableRows` ردیف روز/وعده برای پیش‌نویس نسازد (یا فقط قند را نگه دارد)؛ `TodaySummary` پیش‌نویس را در لیست غذاها با برچسب «تأییدنشده» نیاورد. | تست: پیش‌نویس Inject بدون تأیید ساخته شود → `computeRoutineSchedule` هیچ نمونه‌ای از آن نسازد؛ `loggedMealToday(LUNCH)==false`؛ `nextMealUnlogged` مثل نبودن وعده؛ `doctorTableRows` ردیفی برایش نسازد؛ `Test29ControllerTest`/`IntegrationTest`های draft سبز بمانند. |
| S34-03 | اضافه/اصلاح | **بالا** | `domain/SnackRule.kt:208-242`؛ `domain/Learning.kt:1130-1160`؛ `integration/AppController.kt:5544-5595`؛ `server/src/actions.ts:968-980`؛ `server/src/learning.ts:1062-1070` | قبل از بازگذاشتن `applyToDose`: (۱) رفع اختلاف fallback `snackBiasUnits` (Kotlin ضریب ۰ → ۱٫۰، TS → ۱٫۲)؛ (۲) یک تست هارنس که یک میان‌وعدهٔ پخته با `learning.applyToDose=true, doctorConfirmed=true` و چند دورهٔ snack واقعی را با `updateSettings` + `addEntry` روی handler واقعی سرور بفرستد و `finalUnits` کلاینت (پورت Python/TS از `Learning.kt`) با `expectedFinal` سرور دقیقاً بخواند؛ (۳) اگر تطابق کامل تضمین‌شدنی نیست، `applyToDose` را در UI غیرفعال/با برچسب «آزمایشی» بگذار یا سرور را به tolerance/پذیرش payload مجاز کن؛ (۴) متن سوییچ «پزشک یادگیری را تأیید کرده است» را با یادداشت «این تیک را مدیر می‌زند» شفاف کن. | تست هارنس: snack با ۳ دورهٔ snack و `applyToDose=true` → `addEntry` `ok:true`؛ با `applyToDose=false` → `ok:true`؛ تست `snackBiasUnits` برای ضریب ۰ در Kotlin و TS یکسان؛ grep `applyToDose` در تست‌ها حداقل یک تست انتها‌به‌انتها داشته باشد. |
| S34-04 | اصلاح | متوسط | `domain/RoutineLearning.kt:588-632` | (۱) قید `FASTING→BREAKFAST (30)` با رویداد فانتوم `BREAKFAST` (که همیشه = ساعت مدیر ناشتا +۳۰ است و هیچ آلارمی ندارد) یادگیری ناشتا را در ساعت مدیر قفل می‌کند؛ یا `BREAKFAST` را از pass قید حذف کن یا فاصله را نسبت به `fasting.appliedMinutes` خودش معنا کن (مثلاً حداقل ۳۰ از شروع پنجره)؛ (۲) دو قید جاافتاده را اضافه کن: `BEDTIME→NIGHT ≥ 120` و `NIGHT→FASTING ≥ 240` (با مسیر ۰۳:۰۰→۰۹:۳۰ که الان ۶٫۵ ساعت است، bedtime ۰۰:۳۰ هنوز ۲٫۵ ساعت می‌دهد)؛ (۳) هنگام جابه‌جایی `targetMinutes/targetTime` را هم به‌روز یا null کن تا صفحهٔ آلارم هدف ۱۰:۰۰ و اعمال ۰۹:۰۰ را هم‌زمان نشان ندهد. | شبیه‌سازی: عادت ناشتا ۱۰:۰۰ (مدیر ۰۹:۰۰) → `fasting.appliedMinutes` تا ۱۰:۰۰ بالا برود (حداکثر ±۶۰)؛ bedtime ۰۰:۳۰ + night ۰۳:۰۰ → bedtime به حداکثر ۰۱:۰۰ clamp یا `constraintNoteFa`؛ تست واحد سه حالت. |
| S34-05 | اصلاح | متوسط | `domain/RoutineLearning.kt:275-296, 500-550` | برای دادهٔ دوخوشه‌ای واقعی (۱۱:۳۰/۱۴:۰۰) علاوه بر `VARIABLE`، **هیسترزیس هدف** اضافه کن: هدف جدید فقط اگر در دو محاسبهٔ پیاپی در ±۱۰ دقیقه تکرار شد یا `targetHoldDays` (در `lastAppliedMinutes/DayKey`)؛ `shareNear` در تست فعلی ۰٫۵۲ به مرز ۰٫۶ چسبیده — یک تست با دادهٔ N2 (۱۱:۳۰/۱۴:۰۰) اضافه کن. | تست: N2 ۳۰ روزه → `|applied(day n)−applied(day n−1)|` در ۱۰ روز متوالی بدون تغییر جهت؛ تعداد تغییرات هدف ≤ ۲ در ۳۰ روز؛ `Test34FixesTest.alternatingRoutineIsVariable` و `Phase4`variable…` سبز. |
| S34-06 | اصلاح | متوسط | `ui/screens/ManagerScreens.kt:692-702`؛ `server/src/actions.ts:2655-2675, 2061-2062` | (۱) نام ارائه‌دهنده را بگذار («پدرام Muse» — همان‌جا که سرور در تاریخچه می‌نویسد)؛ (۲) فهرست داده را با `aggregates` واقعی هم‌راستا کن: `condition`، ۹ پارامتر یادگرفته (`iobTrust`، `mealBias`، `carbResponse`، `fatProteinBias`، `activityBias`، `illnessBias`، `correctionSensitivity`، `meanAbsPredictionError`، `confidence`)، ۴ وعده × ۶ عدد تجمیعی (`episodes`، میانگین شروع/پایان/باقی‌مانده، شمار بالا/پایین)، `fasting/bedtime/night`، `hypoEvents30d` — و عبارت‌های «پراکندگی قند» و «واحدهای غذا و انسولین ثبت‌شده» را که فرستاده نمی‌شوند حذف کن. | تست رشتهٔ متن رضایت شامل «پدرام Muse» و «۹ پارامتر یادگرفته»/فهرست؛ grep «پراکندگی» خالی؛ تست هارنس: `JSON.stringify(aggregates)` شامل نام/غذا/تاریخ نباشد. |
| S34-07 | اصلاح | متوسط | `integration/AppController.kt:5600-5645`؛ `server/src/actions.ts:2723-2767` | `decideAnalysisSuggestion` را از `persistManagerSettingsMap/updateSettings` به `sync.callPinWrite("updateLearningState", {pin, aiSuggestion:{id,status}})` وصل کن (پروب [1]: وضعیت ذخیره می‌شود و `settingsUpdatedAt` جلو نمی‌رود؛ مسیر فعلی ساعت CAS را جلو می‌برد و ذخیرهٔ در دست دیگر گوشی را تعارض می‌کند)؛ پس از موفقیت `pullServerState()`؛ در آفلاین/خطا متن صادق. | تست هارنس: بعد `updateLearningState` → `getState.learning.aiAnalysis.suggestions` status=`accepted` و `settingsUpdatedAt` ثابت؛ تست Integration: پس از `decideAnalysisSuggestion` صف `updateSettings` خالی؛ تست متنی «دوز عوض نشد». |
| S34-08 | اصلاح | کم | `integration/AppController.kt:1091`؛ `server/src/actions.ts:2598-2719` | `learnMap?.get("aiPending") == true` هرگز true نمی‌شود چون سرور آبجکت `{requestedAt}` می‌فرستد؛ به `!= null` برگردان — یا اگر سرور هیچ‌گاه `aiPending` را نمی‌نویسد (تأییدشده در s33 و همین‌جا) فیلد/شاخهٔ status «درخواست تحلیل ثبت شده…» را حذف کن. | تست واحد JSON→UI با `aiPending={requestedAt:…}` → پیام «درخواست تحلیل ثبت شده»؛ grep `== true` روی aiPending خالی. |
| S34-09 | اصلاح | کم | `domain/DoctorReport.kt:108-128, 180-193, 231-236`؛ `integration/AppController.kt:1612-1622` | (۱) اگر ردیف پایه `reducedForLowGlucose == true` بود، در `noteFa` بنویس «پایه طبق قانون قند زیر ۸۰ یک واحد کمتر (۲۰ به‌جای ۲۱، قند ۶۴)» تا جدول پزشک بی‌توضیح با دستور نخواند؛ (۲) پنجرهٔ `glucoseAfter` را با برچسب/اصلاحی (۹۰..۱۵۰) هم‌راستا کن یا برچسب ۱۵۰–۱۸۰ را هم قبول کن؛ (۳) `night3` فقط `kind==GLUCOSE && !isContextOnly && status!="pending"`؛ (۴) `doctorReportLines`/`foodReportLines` در حالت خالی `emptyList()` برگردانند یا `doctor.isEmpty()` را با `doctorTableRows`/`foodReportRows` بسنج تا شاخهٔ `emptyFa` reportUiState مرده نماند. | تست: ورودی ثبت پایهٔ کاهش‌یافته → `noteFa` شامل دلیل؛ قند ۱۶۰ دقیقه بعد → در `glucoseAfter` با ترجیح برچسب؛ گزارش خالی → `emptyFa` نمایش داده شود. |
| S34-10 | اصلاح | متوسط | `integration/AppController.kt:5076-5090, 5864-5875`؛ `integration/SettingsCodec.kt:191-196, 298`؛ `server/src/actions.ts:123-231` | (۱) `applyBackupSettings` هم مثل pull `routineLearning` (و `standards`) را اگر در کاندید نبود از `settingsMap` فعلی نگه دارد؛ (۲) پرچم `fastingWindowMigrated` را سرور strip می‌کند (پروب [0]: `<ABSENT>`) → migrate ۰۷:۳۰→۰۹:۰۰ پس از هر pull دوباره اجرا می‌شود؛ پرچم را در `merge` محلی حفظ کن (مثل `bypassSilentDnd`) یا migrate را به پرچم در prefs منتقل کن. | تست Integration: `applyBackupSettings` با کاندید بی `routineLearning` → مقدار محلی بماند؛ تست: ذخیرهٔ ۰۷:۳۰ + pull → `settings.alarms.fasting.time == "07:30"` بماند (نه ۰۹:۰۰). |
| S34-11 | اصلاح | متوسط | `integration/AppController.kt:5319-5330`؛ `ui/screens/FamilyMessagesScreen.kt:89`؛ `server/src/actions.ts:123-231` | تا سرور `familyMessages` را ندارد: (۱) متن ارسال موفق را عوض کن («روی سرور ذخیره شد؛ نمایش در گوشی دیگر پس از به‌روزرسانی سرور») یا `sent` را به «سرور کلید را برنمی‌گرداند» مشروط کن (بعد از pull چک: `settingsMap?.get("familyMessages")` محلی است، پس `serverSettings.list("familyMessages")` بررسی شود)؛ (۲) زیرعنوان صفحه را صادق کن («فعلاً فقط روی همین گوشی؛ ارسال به گوشی دیگر پس از به‌روزرسانی سرور»). | grep «فقط به گوشی انتخاب‌شده» خالی؛ تست Integration: ارسال paired → متن شامل «گوشی دیگر» یا «سرور» و نه «ارسال شد» خالی؛ هارنس پس از S33-19 سبز. |
| S34-12 | اصلاح | کم | `integration/AppController.kt:5141-5154, 5832-5848` | همگام‌سازی `educationProgress` هنوز صفر است (پروب [0]: سرور `<ABSENT>`؛ خواندن `serverEduRaw` همیشه null)؛ backup هم `educationProfiles` را export نمی‌کند. یا در backup export/import بیاور (`educationProfiles: educationProgressMapToWire(...)`) و در pull فقط خواندن بی‌اثر را زیر شرط بگذار، یا README/UI را صادق کن که پیشرفت آموزش فقط روی همین گوشی است. | تست backup/restore: `educationProfiles` برمی‌گردد؛ تست Integration: pull با `educationProgress` سرور خالی → پروفایل محلی دست‌نخورده. |
| S34-13 | اصلاح | کم | `ui/screens/HomeScreen.kt:125`؛ `integration/AppController.kt:1449-1456` | عنوان کارت «هنوز تزریق نشده» و متن «وقتی زدی، با ساعت واقعی‌اش ثبتش کن» اطمینان می‌دهد تزریق نشده، در حالی که پیش‌نویس در لحظهٔ نمایش تصمیم ساخته می‌شود و کاربر ممکن است زده باشد؛ عنوان/متن را پرسشی/خنثی کن («تزریق را تأیید کن: زدی یا نزدم؟» / «اگر زدی، با ساعت واقعی ثبتش کن»). | تست متن: عنوان شامل «زدی»؛ grep «هنوز تزریق نشده» در عنوان HomeScreen خالی. |
| S34-14 | اصلاح | کم | `integration/AppController.kt:907-917, 1376-1389`؛ `ui/screens/HomeScreen.kt:110-115`؛ `server/src/actions.ts:123-231` | `appUpdate` در هیچ جا نوشته نمی‌شود و اسکیمای سرور چنین کلیدی ندارد (پروب [0]: `<ABSENT>`) → کل قابلیت «به‌روزرسانی درون‌برنامه‌ای» مرده است. یا کلید `appUpdate` (versionCode/versionName/apkUrl/sha256) را به اسکیمای سرور و `getState` اضافه کن (فقط خواندنی، بدون PIN) یا دکمه/کد `updateAvailableFa`/`installAppUpdate` را حذف/پشت فلگ بساز و در README ذکر نکن. | تست هارنس: `getState.settings.appUpdate` وقتی `updateSettings` آن را می‌فرستد برگردد؛ یا grep `appUpdate` در `ui/` و AppController خالی. |
| S34-15 | اصلاح | کم | `integration/AppController.kt:10, 231, 393, 919`؛ `domain/DailyTip.kt:123, 140`؛ `test/domain/DailyTipTest.kt` | (۱) پس از `dismissDailyTip` یک `scope.launch { delay(TIP_NEXT_DELAY_MS); refreshAll() }` (فقط تا رزیدن اپ) یا `AlarmManager`/تایمر قلب ۱۵ثانیه‌ای foreground تا نکته بعد از ۱۰ دقیقه بدون تعامل بیاید؛ (۲) `dailyTipFa` مرده و import آن را حذف و `DailyTipTest` را به `tipVisible/contextualTipIndexExcluding` برگردان. | تست FakeClock: بعد `dismissDailyTip` در `now+10min` نکته دیده شود؛ grep `dailyTipFa(` خالی. |
| S34-16 | اضافه | متوسط | `tools/run-unit-tests.sh:20-31`؛ `test/…` | (۱) `Phase2UxTest`، `Phase3Test` و `Phase8MultiDeviceSyncTest` (JUnit ساده‌اند و در test34 هم به‌روز شدند) از لیست استثنا حذف شوند تا دوباره اجرا شوند؛ (۲) تست‌های غایب برای تغییرات این نسخه: pull-preserve `routineLearning`، سوییچ‌های یادگیری (کنترلر)، `decideAnalysisSuggestion`، قید فاصله‌ها + clamping ناشتا، دادهٔ متناوب ۱۱:۳۰/۱۴:۰۰، `pendingRemindAtMs` (defer) و اعلانش، `applyBackupSettings` با `routineLearning`. | خروجی اسکریپت شامل هر سه کلاس؛ `grep -c @Test` جدید ≥ ۵ تست تازهٔ نام‌برده؛ همه سبز. |
| S34-17 | اصلاح | کم | `domain/Alarms.kt:544-552`؛ `integration/AppController.kt:782-790` | (۱) پنجرهٔ ناشتا: اگر `now` داخل `[start, start+30)` بود `atMs = start+30` **همین امروز** (الان ۰۹:۱۰ → فردا ۰۹:۳۰)؛ (۲) `staleBedtimePromptSatisfied` در `AppController.kt:782-790` هنوز `settings.dose.bedtimeTime` می‌گذراند؛ از `lastLearnedTimes["bedtime"] ?: settings.alarms.bedtime.time` استفاده کن. | تست: `upcoming(09:10).fasting.atMs == امروز 09:30`؛ تست `staleBedtimePromptSatisfied` با bedtime یادگرفته. |
| S34-18 | اصلاح | کم | `domain/Standards.kt:86`؛ `domain/MotherCopy.kt:8, 40, 83, 86`؛ `domain/SettingsValidation.kt:176, 354`؛ `domain/DoctorTitration.kt:76-86`؛ `domain/RoutineLearning.kt:431-437`؛ `integration/AppController.kt:3445-3505` | (۱) حذف دلیل (S33-13 باز): در تأیید حذف `MANAGER_WITH_REASON` کادر دلیل و ارسال `reason` کاربر؛ (۲) باقی‌ماندهٔ محاوره (S33-15 نیمه): Standards/MotherCopy/SettingsValidation دو مورد؛ (۳) `labelSampleEvents` مرده حذف؛ (۴) کامنت `mealCoefficientOf` که می‌گوید «legacy بی‌وعده با ضریب جاری می‌شمارد» با کد (`meal == null -> null`) نمی‌خواند — کامنت را تصحیح یا رفتار را طبق نیت پیاده کن و تست بگذار. | grep عبارت‌های محاوره خالی؛ تست حذف روز قبل بدون دلیل ممکن نباشد؛ grep `labelSampleEvents` خالی. |

---

### جزئیات هر مورد

#### S34-01 — قاعدهٔ «پایهٔ امروز −۱» خودکار و بر پایهٔ هر قند پایین اعمال می‌شود (بحرانی)

**کد:** `domain/DoctorTitration.kt:211-258`:
```kotlin
val lows = entries.flatMap { e -> ... 
    val own = if (e.glucose != null && ... && e.kind in setOf(EntryKind.GLUCOSE, EntryKind.MEAL, EntryKind.HYPO)) ...
    own + e.readings.filter { ... dayOf(it.atMs) == today && it.atMs <= nowMs } ...
}.filter { it.second < rule.targetLow }...
return EffectiveBasal(units = base - rule.basalStepUnits, reduced = true, ...)
```
و `AppController.kt:2612-2629` (`effectiveBasal`/`basalDetailText`), `:517-522` (متن اعلان آلارم پایه), `:2706-2717` (`recordBasalWithTime` مقدار `basalUnits`/`units` ثبت‌شده را از `effectiveBasal()` می‌گیرد و `reducedForLowGlucose`/`lowGlucose` می‌گذارد). `titrationProposals:274-292` هم پیشنهاد `BASAL_DOWN` با کلید تازهٔ `basal-down:low:<day>:<base>-><reduced>` می‌سازد.

**چرا مسئله است (چهار جنبه):**
1. **ناسازگاری با سند خودش:** `AppController.kt:1054` (متن «دستور فعلی پزشک») می‌گوید «ناشتای زیر ۸۰: همان روز پایه −۱»؛ README.md:7 می‌گوید «قانون پلکانی پزشک فقط با تأیید خانواده/مدیر اعمال می‌شود»؛ doc خود `DoctorTitration.kt:3-6` می‌گوید «proposal-only … a manager confirms before any setting changes». حالا هر قند <۸۰ امروز — حتی قند ۶۰ ساعت ۱۵:۰۰ که از اصلاحی ناهار آمده، یا قند چسبیده به یک MEAL/HYPO — **بدون هیچ تأیید مدیر** پایهٔ امروز را −۱ می‌کند و همان عدد در کارت خانه، اعلان و ثبت تزریق می‌نشیند. کامنت `:198-203` توجیهش این است که «چک ۳ بامداد برچسب ناشتا ندارد»؛ راه‌حل درست افزودن برچسب‌های «۳ بامداد/چک شب» به تریگر ناشتا است، نه بازکردن تریگر به «هر قند امروز».
2. **خطر بالینی:** قند پایین بعد از انسولین سریع/فعالیت/اصلاحی، شاهدی برای کم‌کردن لانتوس نیست؛ لانتوس پایه علت آن نیست. در مقابل، متن دستور خودتان «ناشتای زیر ۸۰» است.
3. **ثبت واقعی اشتباه:** اگر خانواده ساعت ۱۱ تزریق کرده باشد ولی ثبت نکرده باشد و ساعت ۱۴ قندی ۶۰ ثبت شود، اپ (چون `basalDoneToday` هنوز false است) «پایه امروز ۲۰ واحد» نشان می‌دهد و با زدن «ثبت انسولین پایه» عدد ۲۰ به‌عنوان تزریق واقعی گزارش می‌شود، در حالی که ۲۱ زده شده. `basalDetailText` تنها جایی است که دلیل را می‌گوید؛ متن اعلان آلارم (`:517-522`) و کارت خانه (`NextStep` DueNow) فقط «۲۰ واحد … طبق دستور پزشک» می‌دهند.
4. **جزئیات کوچک:** `basalDetailText:2623-2624` «یک واحد کمتر» را هاردکد کرده (نه `rule.basalStepUnits` و `rule.enabled`/`targetLow` از `settings.doctorTitration` می‌آید که همان `rule` است)؛ `effectiveBasalToday` فقط `e.glucose` را برای `GLUCOSE/MEAL/HYPO` می‌گیرد ولی `e.readings` را برای هر ردیفی (حتی contextOnly) — باید `!e.isContextOnly && e.kind==GLUCOSE` هم برای readings باشد؛ `titrationProposals:275-284` (`lowToday`) تعریفش کمی با `effectiveBasalToday` فرق دارد (شرط `atMs <= nowMs` برای readings ندارد و `e.kind` را محدود نمی‌کند) → یکی را به دیگری واگذار کن.
5. **نکتهٔ مثبت:** `appliedToday` و `basalDoneToday` جلو دوبار اعمال را می‌گیرند؛ `basalReturnFa:803-818` با کلید جدید `basal-down:low:…` هم درست کار می‌کند (بخش `segs.getOrNull(2)` همان روز است و `21->20` از `lastOrNull` می‌آید)؛ سرور هم ثبت پایهٔ ۲۰ در برابر تنظیم ۲۱ را می‌پذیرد (پروب [3]: `{"ok":true,"id":1}`).

**اصلاح پیشنهادی (حداقلِ کم‌ریسک):** `effectiveBasalToday` را فقط برای **نمایش پیشنهاد** و `titrationProposals` نگه دار؛ `basalDetailText`، متن اعلان و `recordBasalWithTime` مقدار `settings.dose.basalUnits` را نشان دهند تا مدیر با `applyTitration` (همان دکمهٔ موجود) آن را قطعی کند. اگر اپ می‌خواهد کاهش همان‌روز خودکار بماند، آن را به قندهای پیش‌آستانه‌ای (ناشتا/۳ بامداد/چک شب/پیش از ساعت پایه) محدود کن و در متن‌ها و گزارش پزشک شفاف بنویس.

**معیار پذیرش:** تست‌های زیر به `Test34FixesTest` اضافه شود: (الف) قند ۶۴ ساعت ۱۵:۰۰ با `kind=HYPO` یا `MEAL` → `reduced==false`؛ (ب) قند ۶۴ با برچسب «۳ بامداد» → پیشنهاد `BASAL_DOWN` و **بدون** `applyTitration`، `basalUnits` ثبت‌شده == `settings.dose.basalUnits`؛ (ج) پس از `applyTitration("basal-down:low:…")` → `settings.dose.basalUnits == 20` و ثبت پایه ۲۰؛ (د) متن اعلان پایه کاهش‌یافته شامل دلیل؛ (ه) تست `basalReturnFa` فردا «به ۲۱ برگردد».

#### S34-02 — پیش‌نویس‌های تأییدنشده در سنجش «وعده ثبت شد» چکه می‌کنند (بالا)

test29/33 قاعده داشت: «هیچ ردیفی تا زدن زدم/نزدم ساخته نشود». test34 این را برمی‌گرداند (به نفع یادآور «زدی؟»)، ولی ردیف `pending` با `payload["unconfirmedDraft"] = true` فوراً در `entries` می‌نشیند (`AppController.kt:1997-2026`) و فقط در چند نقطه با `exclude` کنار گذاشته می‌شود (`pendingInsulin` با `decisionEntryId`، `pullServerState` با `unconfirmedDraft`). این جاها آن را «وعدهٔ ثبت‌شده» فرض می‌کنند:

- **`RoutineLearning.kt:309-322`** (`eventOfEntry` MEAL): `if (e.status == "not_injected") return null` — `pending` رد نمی‌شود → هر تصمیم Inject نمونهٔ زمان وعده در یادگیری روتین می‌گذارد؛ پیش‌نویس رهاشده تا ۳۵ روز (پنجرهٔ یادگیری) در میانهٔ LUNCH/DINNER/BREAKFAST وزن می‌گیرد. شبیه‌سازی: پیش‌نویس اضافه/حذف، میانه و هدف را جابه‌جا می‌کند.
- **`Alarms.kt:657-664`** (`loggedMealToday`) و `:680-699` (`satisfied` قبل ناهار/شام/میان‌وعده): `e.status != "not_injected"` → `pending` هم می‌گیرد → آلارم قند قبل ناهار امروز به‌خاطر یک پیش‌نویس تأییدنشده «انجام‌شده» فرض و فردا می‌رود.
- **`SnackRule.kt:174-190`** (`nextMealUnlogged`): هر MEAL همان وعده امروز را «ثبت‌شده» می‌بیند → گیت میان‌وعده به نفع «می‌شود جدا زد» تغییر می‌کند.
- **`TodaySummary.kt:40-47, 91-94`**: پیش‌نویس در لیست غذا می‌آید و هشدار «یک انسولین هنوز تأیید نشده» را برای یک پیش‌نویس رهاشده دائمی می‌کند (تا کاربر کارت خانه را با نزدم ببندد).
- **`DoctorReport.kt:68-76`**: ردیف روز برای روزی که فقط پیش‌نویس دارد ساخته می‌شود (با `glucoseBefore` از پیش‌نویس) و `glucoseAfter` هم می‌تواند قند پیش‌نویس را نامزد کند (چون `nextMealAt` پیش‌نویس‌ها را حساب نمی‌کند: فیلتر `status in {injected,no_insulin,not_injected}`).

**اصلاح:** یک تابع مشترک `isConfirmedMeal(e) = e.status in {"injected","no_insulin","not_injected"}` (یا `payload["unconfirmedDraft"] != true`) و استفاده در همهٔ موارد بالا؛ `doctorTableRows` پیش‌نویس را فقط در قند قبل/بعد و نه در ردیف وعده بیاورد (یا `meal()` فیلتر شود).

**معیار پذیرش:** تست‌های واحد مطابق جدول S34-02؛ `Test29ControllerTest.backKeepsPendingDraft…` و `IntegrationTest`های draft سبز بمانند؛ تست‌های `Phase4` سبز.

#### S34-03 — سوییچ `applyToDose` حالا زنده است؛ تطابق Kotlin با `learning.ts` اثبات‌نشده (بالا)

`setLearningSetting` (`AppController.kt:5544-5595`) و سه `LearningSwitchRow` (`ManagerScreens.kt:795-810`) برای اولین بار مسیر `settings.learning.applyToDose=true && doctorConfirmed=true` را قابل دسترس کرد. در `SnackRule.kt:208-242` این حالت واقعاً `biasUnits` (کلیپ −۰٫۵..۱٫۰)، `iobTrust` (۰٫۶۵..۱٫۱۵) و `similarHigh` را روی دوز میان‌وعده اعمال می‌کند. سرور در `validateMeal` (`actions.ts:869-910, 971-980`) برای میان‌وعده با `learning.enabled` خودش `computeLearning` و `snackBiasUnits` را اجرا می‌کند و `expectedFinal` را با `finalUnits` کلاینت تا ۰٫۰۰۱ مقایسه و در اختلاف **رد** می‌کند («عدد نهایی با فرمول تنظیمات نمی‌خواند.»). هر ناهم‌خوانی کوچک پورت Kotlin (`domain/Learning.kt`) با TS (`server/src/learning.ts`) — از جمله تفاوت دیده‌شده: `snackBiasUnits` در Kotlin وقتی `snackCoefficient == 0.0` مخرج ۱٫۰ می‌گیرد و در TS `(snackCoefficient || 1.2)` مخرج ۱٫۲ — یا هر اختلاف در dedupe/مرتب‌سازی رویدادها، ثبت میان‌وعده را FAILED می‌کند. هیچ تستی این مسیر را نمی‌سنجد (grep: تست‌های `applyToDose` فقط در گلدن‌های `SnackRule` با ورودی ثابت‌اند، نه با `computeLearning` + سرور). این مورد **از نظر اجرا «راستی‌آزمایی‌نشده»** است ولی ریسکش با زنده‌شدن سوییچ واقعی است.

**اقدام:** تست هارنس انتها‌به‌انتها (ساخت ۳–۴ دورهٔ snack با قند شروع/پایان در دفتر، `updateSettings(learning.applyToDose=true, doctorConfirmed=true, enabled=true)`، سپس همان payload میان‌وعده‌ای که کلاینت می‌سازد → `addEntry`) و رفع اختلاف fallback؛ اگر طبق سند «یادگیری فقط پیشنهاد است» انتخاب شود، `applyToDose` در UI با برچسب «آزمایشی/فقط پس از هم‌ترازی نسخه بعد» بسته بماند.

#### S34-04 — قید فاصله‌ها: ناشتا را در ساعت مدیر قفل می‌کند و دو قید شبانه را ندارد (متوسط)

شبیه‌سازی T6 (`sim_routine34.out`): عادت ثبت ناشتا ۱۰:۰۰ با مدیر ۰۹:۰۰ → هدف ۱۰:۰۰ ولی قید `FASTING→BREAKFAST 30` (رویداد `BREAKFAST` همیشه MANAGER در ساعت مدیر ناشتا+۳۰ = ۰۹:۳۰ است و هیچ آلارمی ندارد) زمان اعمال‌شده را به ۰۹:۰۰ برمی‌گرداند و در `lastAppliedMinutes` می‌نویسد؛ نتیجه: `fasting.applied=09:00`, `window_end=09:30`, `constraintNoteFa="برای حفظ فاصله از رویداد بعدی…"`. یعنی یادگیری ناشتا **هرگز نمی‌تواند دیرتر از ساعت مدیر برود** (قبلاً تا +۶۰ می‌رفت). شبیه‌سازی T5: bedtime ۰۰:۳۰ با چک شب قفل ۰۳:۰۰ هنوز ۲٫۵ ساعت است — قید `BEDTIME→NIGHT` و `NIGHT→FASTING` اضافه نشده. همچنین `plans[earlier] = a.copy(appliedMinutes=…, constraintNoteFa=…)` فیلدهای `targetMinutes/targetTime` را به‌روز نمی‌کند (صفحهٔ آلارم هدف ۱۰:۰۰ و اعمال ۰۹:۰۰ را کنار هم نشان می‌دهد). تستی برای این بلوک در `Test34FixesTest` نیست.

#### S34-05 — پینگ‌پنگ دادهٔ متناوب (متوسط)

شبیه‌سازی T2 (ناهار ۱۱:۳۰/۱۴:۰۰ متناوب ۳۰ روز، مدیر ۱۲:۴۵): با `-15` روی وعده، خوشه‌ها ۱۱:۱۵/۱۳:۴۵ می‌شوند؛ `shareNear` صفر → `VARIABLE` و damping ۰٫۵ اعمال می‌شود، ولی چون میانهٔ وزنی هر روز به خوشهٔ سنگین‌تر (جدیدتر) می‌چسبد، هدف بین ۱۲:۰۰ و ۱۳:۱۵ می‌پرد و `applied` هر روز عوض می‌شود: **۲۳ تغییر در ۳۰ روز** — دقیقاً مثل test33 (`sim_routine33` ۲۳ تغییر). تست تازهٔ `alternatingRoutineIsVariable` فقط ۱۲:۰۰/۱۳:۰۰ (فاصلهٔ ۶۰ دقیقه‌ای، `shareNear=0.519` نزدیک مرز ۰٫۶) را می‌سنجد؛ هیسترزیس/`targetHoldDays` پیشنهاد s33 پیاده نشده.

#### S34-06 — متن رضایت AI (متوسط)

`ManagerScreens.kt:692-702` اکنون «ارائه‌دهنده هوش مصنوعی بیرونی» و «میانگین و پراکندگی قند، تعداد افت‌ها، وعده‌ها و واحدهای غذا و انسولین ثبت‌شده و زمان‌ها» را می‌گوید. ولی:
- نام ارائه‌دهنده نیامده («پدرام Muse» در سرور `actions.ts:2061-2062` ثبت می‌شود).
- دادهٔ واقعی `aggregates` (`actions.ts:2655-2675`): `condition`، ۹ عدد `learned` (iobTrust، mealBias، carbResponse، fatProteinBias، activityBias، illnessBias، correctionSensitivity، meanAbsPredictionError، confidence)، ۴ وعده × ۶ عدد (`episodes`, `meanStartGlucose`, `meanEndGlucose`, `meanResidual`, `highEndings`, `lowEndings`)، `fasting/bedtime/night` (زمان‌های یادگرفته) و `hypoEvents30d`. «پراکندگی قند» و «واحدهای غذا و انسولین ثبت‌شده» **فرستاده نمی‌شوند**؛ در عوض «پارامترهای یادگرفته» توصیف نشده. برای رضایت آگاهانه، فهرست باید واقعی و کامل باشد (هم کم‌گویی بد است هم بیش‌گویی).

#### S34-07 — تصمیم پیشنهاد AI از مسیر `updateSettings` (متوسط)

`decideAnalysisSuggestion` (`AppController.kt:5600-5645`) با `persistManagerSettingsMap` کل تنظیمات را با `updateSettings` می‌فرستد. پروب [1]: `ok:true`، `status` میشود `accepted`، ولی `settingsUpdatedAt` جلو می‌رود (`…24.582Z → …24.608Z`) → هر ذخیرهٔ در جریان روی گوشی دیگر تعارض CAS می‌خورد؛ در حالی که `updateLearningState` (`actions.ts:2723-2767`) دقیقاً برای همین است، PIN می‌خواهد، وضعیت را ذخیره می‌کند و **ساعت را جلو نمی‌برد** (پروب [1]: `ai-2 → rejected`، stamp ثابت). ضمناً `updateSettings` تاریخچهٔ «تصمیم مدیر…» می‌سازد و `validateSettingsFields` کل تنظیمات را دوباره می‌سنجد؛ مسیر سبک‌تر و درست‌تر `updateLearningState` است.

#### S34-08 — `aiPending == true` هرگز true نمی‌شود (کم)

`AppController.kt:1091`: `val aiPending = learnMap?.get("aiPending") == true`. اسکیما `aiPending: z.object({requestedAt}).nullable()` است (`actions.ts:193`) و در `analyzePatterns` هیچ‌جا نوشته نمی‌شود (پروب s33 [4a]: null؛ سرور عیناً همان). پس شاخهٔ «درخواست تحلیل ثبت شده؛ نتیجه پس از آماده شدن همین‌جا می‌آید.» خشک است؛ اگر روزی سرور بنویسد، `== true` باز false می‌دهد. به `!= null` برگردان یا حذف کن.

#### S34-09 — گزارش پزشک: یادداشت پایهٔ کاهش‌یافته، پنجرهٔ ناهم‌خوان، شاخهٔ مردهٔ خالی (کم)

- `DoctorReport.kt:68-76`: ردیف پایه‌ای که با `reducedForLowGlucose=true` ثبت شده (واحد ۲۰ در برابر دستور ۲۱) هیچ `note` ندارد (`recordBasalWithTime:2708-2716`) و `notes` (`:127-129`) فقط `note` را می‌خواند → پزشک ۲۰ را بدون دلیل می‌بیند.
- `glucoseAfter` پنجرهٔ ۹۰..۱۸۰ دارد (`:99`)، ولی برچسب «دو ساعت بعد غذا» با تغییر test34 (`NextStep.kt:337`) و اصلاحی (`PostMealCorrection`) پنجرهٔ ۹۰..۱۵۰ دارند؛ قند ۱۵۵ دقیقه‌ای بی‌برچسب هم کاندید fallback است. یا پنجره را ۹۰..۱۵۰ کن یا برچسب‌های ۱۵۰..۱۸۰ را هم «دو ساعت» تلقی کن.
- `night3` (`:125-130`) بدون `!isContextOnly && kind==GLUCOSE && status!="pending"`.
- `doctorReportLines`/`foodReportLines` (`:180-193, 231-236`) در حالت خالی `listOf("… ثبتی نیست.")` برمی‌گردانند که خالی نیست؛ در نتیجه `reportUiState` (`AppController.kt:1614-1622`) شرط `doctor.isEmpty() && food.isEmpty()` هرگز true نمی‌شود و پیام `emptyFa` مرده است (page سه کارت با متن «ثبتی نیست» نشان می‌دهد؛ پس از اصلاح، انتظار می‌رود برای بازهٔ خالی همان پیام قبلی بیاید).

#### S34-10 — پایداری `routineLearning` در backup + پرچم migrate ناشتا (متوسط)

- `applyBackupSettings` (`AppController.kt:5864-5875`) فقط `doctorTitration` را نگه می‌دارد؛ اگر کاندید backup `routineLearning` نداشته باشد، `settingsFromMap` پیش‌فرض (`enabled=true`, pinned `{basal,night}`) می‌سازد. pull حالا درست است (`:5076-5090`) ولی backup نه — و با sync سریع ۱۵ثانیه‌ای، pull دیگر خطری ندارد.
- `SettingsCodec.kt:298` `out["fastingWindowMigrated"] = true` را **سطح ریشه** می‌فرستد؛ سرور آن را strip می‌کند (پروب [0]: `<ABSENT>`) و pull فقط کلیدهای فهرست‌شده را نگه می‌دارد → بعد از هر pull پرچم نیست و `settingsFromMap:191-196` هر `07:30` را به `09:00` تبدیل می‌کند. یعنی مدیر اگر ناشتا را ۰۷:۳۰ بگذارد، اولین pull (کمتر از ۱۵ ثانیه در اپ باز) آن را به ۰۹:۰۰ برمی‌گرداند و این هر pull تکرار می‌شود.

#### S34-11 — پیام خانواده هنوز نمی‌رسد؛ متن «ارسال شد» و زیرعنوان (متوسط)

کلاینت صف بی‌PIN را حذف کرد (خوب)، ولی چون `server/src` عوض نشده: `familyMessages` در `settingsSchema` نیست (پروب [0]: `<ABSENT>` در `getState`؛ DB خام آن را دارد). پس `sendFamilyMessage` وقتی `updateSettings` جواب `ok:true` می‌دهد `sent=true` و `"پیام برای ${target.labelFa} ارسال شد."` (`AppController.kt:5321`) — ولی گوشی مقصد در `pullServerState` (`settingsMap?.list("familyMessages")` که از `serverSettings` می‌آید) هرگز پیامی نمی‌بیند. زیرعنوان `FamilyMessagesScreen.kt:89` هم بی‌تغییر: «پیام کوتاه فقط به گوشی انتخاب‌شده می‌رسد.» و `pullServerState:5124-5140` خواندن `serverMessages` از serverSettings Always خالی است.

#### S34-12 — پیشرفت آموزش (کم)

`educationProgress` در سرور نیست (پروب [0] `<ABSENT>`)، خواندن `result.obj("educationProgress") ?: serverSettings?.obj(...)` (`:5141-5154`) همیشه null است. `educationProfiles` در prefs ذخیره است ولی `exportBackup` (`:5832-5848`) آن را نمی‌فرستد (`buildBackupJson` فقط `educationRead`). پس هم‌گام‌سازی صفر و backup هم ندارد. (مثبت: `dismissDailyTip` دیگر `educationRead` مشترک را آلوده نمی‌کند.)

#### S34-13 — عنوان کارت پیش‌نویس (کم)

`HomeScreen.kt:125` عنوان «هنوز تزریق نشده» و `AppController.kt:1454` برای پیش‌نویس اصلاحی «… واحد هنوز تزریق نشده است» — پیش‌نویس در همان لحظهٔ نمایش صفحهٔ نتیجه ساخته می‌شود؛ اگر کاربر تزریق کرده و هنوز تأیید نکرده باشد، این متن خلاف واقع است. عنوان پرسشی «زدی یا نزدم؟» مثل قبل صادق‌تر است؛ دکمهٔ «ثبت تزریق با زمان» خوب است.

#### S34-14 — به‌روزرسانی درون‌برنامه‌ای مرده است (کم)

`settingsMap?.obj("appUpdate")` (`AppController.kt:908, 1377`) هیچ‌جا نوشته نمی‌شود: نه کلاینت، نه سرور (پروب [0]: `<ABSENT>`). پس `updateAvailableFa` همیشه null و `installAppUpdate`/`downloadAndInstallUpdate` (`AndroidPorts.kt:406-535`) هرگز صدا نمی‌زود. کد دانلود/امضا/نصب امن به نظر می‌رسد (https، sha256، همان package/امضا، versionCode بزرگتر، بدون redirect) ولی بی‌استفاده است؛ به اسکیمای سرور اضافه شود (خواندنی؛ بدون PIN) یا از Home/README برداشته شود.

#### S34-15 — نکتهٔ امروز: بی‌تایمر و کد مرده (کم)

`dismissDailyTip` (`:1358-1371`) اکنون `now()` را به‌کار می‌برد و `refreshAll` می‌کند، ولی هیچ `delay(TIP_NEXT_DELAY_MS)` یا refresh زمان‌بندی‌شده‌ای نیست؛ نکته بعد از ۱۰ دقیقه فقط وقتی تعامل تازه‌ای باشد برمی‌گردد (تنها اگر اپ جفت و آنلاین باشد، pull هر ۱۵ ثانیه‌ای `syncNowLocked` در پایان `refreshAll` می‌کند، پس نکته ~۱۵ ثانیه بعد از رسیدن ۱۰ دقیقه برمی‌گردد؛ بدون اینترنت/جفت‌نبودن نه). `dailyTipFa` (`DailyTip.kt:123`) و import آن (`AppController.kt:10`) هنوز مرده‌اند و `DailyTipTest` همان را می‌سنجد.

#### S34-16 — پوشش تست (متوسط)

`tools/run-unit-tests.sh:20-31` حالا کلاس‌ها را پویا کشف می‌کند ولی همچنان `Phase2UxTest.class`، `Phase3Test.class`، `Phase8MultiDeviceSyncTest.class` (که JUnit ساده‌اند و در همین کامیت هم ویرایش شدند) و `ScreenshotTest/AccordionUiTest/BottomBarInsetsTest/FoodPickerUiTest` را استثنا می‌کند. تست‌های تازهٔ Test34FixesTest ده موردند و مسیرهایی مثل pull-preserve، سوییچ‌های یادگیری و `decideAnalysisSuggestion` در کنترلر، `applyBackupSettings`، defer/alarm و قید فاصله‌ها هیچ تستی ندارند.

#### S34-17 — باقی‌مانده‌های retiming (کم)

- `Alarms.kt:544-552`: در ۰۹:۱۰، `nextAt("09:00")` فردا ۰۹:۰۰ است و `end` فردا ۰۹:۳۰ → آلارم ناشتا امروز رسماً از دست می‌رود (S33-22 باز).
- `AppController.kt:782-790`: `staleBedtimePromptSatisfied` با `settings.dose.bedtimeTime` (نه bedtime مؤثر) کار می‌کند.
- `glucoseLabel:2630` درست شد ✓ (S33-06 رفع).

#### S34-18 — باقی‌ماندهٔ کوچک (کم)

- S33-13 باز: `deleteEntryFromLog` برای `MANAGER_WITH_REASON` همچنان دلیل ثابت `"حذف ثبت اشتباه از دفتر"` (`:3780-3784`) و کادر دلیل ندارد (فقط edit دارد).
- S33-15 نیمه: `Standards.kt:86`، `MotherCopy.kt:8, 40, 83, 86`، `SettingsValidation.kt:176, 354` هنوز محاوره‌اند.
- `RoutineLearning.kt:431-437` `labelSampleEvents` محاسبه و رها می‌شود (مرده).
- `DoctorTitration.kt:76-86` کامنت می‌گوید «legacy بدون وعده با ضریب جاری شمرده می‌شود» ولی کد `meal == null -> null` (قبلاً هم null بود؛ فقط کامنت گمراه‌کننده است — اگر نیت واقعی «شمردن legacy با ضریب جاری» است باید `fixedCoefficient` برگردد و تست `DomainGolden` جداست).
- `IlnessFood` (S33-21) بی‌تغییر.

---

### وضعیت آیتم‌های s33-smart (S33-01…22)

| شناسه | وضعیت در test34 | شاهد gh34 | باقی‌مانده |
|---|---|---|---|
| S33-01 جدول پزشک وضعیت را نشمارد | **رفع** | `DoctorReport.kt:72-76, 111-123, 224-225`؛ `Test34FixesTest:19-59` | S34-09 (یادداشت پایه کاهش‌یافته، پنجره ۱۵۰/۱۸۰، `night3`، شاخهٔ خالی) |
| S33-02 حفظ `routineLearning` در pull/backup | **نیمه** | pull: `AppController.kt:5076-5090`؛ backup: `:5864-5875` (فقط doctorTitration) | S34-10 (backup + پرچم migrate)؛ سرور همچنان strip (پروب [0]) |
| S33-03 پیام خانواده/صف بی‌PIN/متن | **نیمه** | `:5323-5333`، `:5400-5415` (صف حذف)، تست `Test29ControllerTest:208-222` | S34-11 (تحویل صفر، «ارسال شد» و زیرعنوان) |
| S33-04 تحلیل AI + رضایت | **نیمه** | `:1091-1130` (suggestions)، `ManagerScreens.kt:760-790`؛ پروب [1] | S34-06 (نام/فهرست داده)، S34-07 (updateLearningState)، S34-08 (`aiPending`)؛ سرور: cooldown/aiPending ندارد |
| S33-05 لغو رضایت آفلاین | **رفع** | `:5677-5703` | — |
| S33-06 `checkAlarms`/برچسب خواب | **رفع** | `Alarms.kt:728-729, 924-925`؛ `AppController.kt:2630-2635` | S34-17 (staleBedtimePromptSatisfied) |
| S33-07 MAD متناوب/پینگ‌پنگ | **نیمه** | `RoutineLearning.kt:285-296`؛ T1/T2 | S34-05 (هیسترزیس؛ ۲۳ تغییر در ۳۰ روز) |
| S33-08 قید بین‌رویدی | **نیمه** | `RoutineLearning.kt:588-632`؛ `ManagerSubScreens.kt:281-287` | S34-04 (قید ناشتا/صبحانه فانتوم، bedtime→night، night→fasting) |
| S33-09 یادگیری «قبل وعده» | **نیمه** | `RoutineLearning.kt:330-337, 445-448, 506-510`؛ T3/T3b | `loggedMealToday/recentFoodBefore` همچنان (`Alarms.kt:657-699`) → S34-02 |
| S33-10 کلید یادگیری + نمایش پیشنهاد | **رفع** | `ManagerScreens.kt:795-810`؛ `AppController.kt:5544-5595, 3115-3127`؛ پروب [2] | S34-03 (زنده‌شدن `applyToDose`) |
| S33-11 آموزش/`educationRead` | **نیمه** | `:1360-1371` (حذف صف)؛ `:5141-5154` (خواندن بی‌اثر educationProgress)؛ `:5076-5090` (نگه‌داشتن کلید محلی) | S34-12 (همگام‌سازی/بکاپ صفر) |
| S33-12 `bypassSilentDnd` | **نیمه (محلی رفع)** | `AppController.kt:5091-5099` | سرور ندارد (پروب [0] `<ABSENT>`) → بین گوشی‌ها نه |
| S33-13 دلیل حذف روز قبل | **باز** | `:3766-3800` | S34-18 |
| S33-14 متن MealGuidance | **رفع** | `MealGuidance.kt:148` | — |
| S33-15 محاوره/README | **نیمه** | `SnackRule.kt` (رفع)، `SettingsValidation.kt` (۴ مورد)، `RoutineLearning.kt:69` (پرانتز)؛ README/fـ «test34» ✓ | `Standards.kt:86`، `MotherCopy.kt`، `SettingsValidation.kt:176, 354` → S34-18 |
| S33-16 نکته امروز تایمر/ساعت | **نیمه** | `:1358-1371, 919-921` (`nowMs`) | S34-15 (تایمر، `dailyTipFa` مرده) |
| S33-17 پوشش تست | **نیمه** | `run-unit-tests.sh:20-31`؛ `Test34FixesTest` (۱۰) | S34-16 (سه کلاس JUnit هنوز استثنا؛ تست‌های مسیرهای تازه غایب) |
| S33-18 تعارض همگام‌سازی | **رفع** | `:746-751` | — |
| S33-19 اسکیمای سرور | **باز** | `server/src` = test33؛ پروب [0] | فاز ۲ (S33-02ب/03ب/04ب/11/12/19) |
| S33-20 فاز ۲ سرور | **باز** | `actions.ts:474-985, 2598-2719` | فاز ۲ (گرد، صبحانه ۰۹:۱۵، mergedCorrection، cooldown) |
| S33-21 IllnessFood | **باز** | `domain/IllnessFood.kt:175-200` بی‌تغییر | S34-18 |
| S33-22 مهاجرت ناشتا/کد مرده | **نیمه** | پرچم `SettingsCodec.kt:298`؛ `Alarms.kt:549` بی‌تغییر | S34-10 (پرچم strip می‌شود)، S34-17 (۰۹:۱۰→فردا) |

---

### جدول واقعیت قابلیت‌های هوشمند (test34)

ستون «اثر واقعی» یعنی دوز/آلارم/UI را عوض می‌کند یا فقط برچسب است.

| قابلیت | محاسبهٔ واقعی؟ (فایل:خط) | ذخیره/سرور | نمایش در اپ | اثر واقعی | شکاف |
|---|---|---|---|---|---|
| موتور دوز وعده | بله — `DoseEngine.kt:113-540` | محلی؛ سرور نسخهٔ خودش (گرد قدیم) | `MealScreens` نتیجهٔ وعده | دوز را تعیین می‌کند | S33-20 (سرور) |
| قاعدهٔ میان‌وعده + یادگیری | بله — `SnackRule.kt:208-580` | محلی | کارت تصمیم + «پیشنهاد یادگیری (اعمال نشده)» | دوز میان‌وعده؛ با `applyToDose` واقعاً تغییر می‌کند | S34-03 (تطابق با سرور اثبات‌نشده) |
| اصلاحی دوساعته | بله — `PostMealCorrection.kt` (+`hypoInProgress` `:104-110`) | محلی | کارت اصلاحی؛ `pendingRemindAtMs`/defer | دوز پیشنهادی با تأیید | S34-02 (پیش‌نویس‌ها gate را می‌گیرند) |
| اصلاحی مستقل | بله — `StandaloneCorrection.kt:25-170` (شب ۲۲:۳۰–۰۵:۰۰) | محلی | کارت اصلاحی | فقط پیشنهاد | — |
| ادغام اصلاحی با غذا | بله — `DoseEngine.kt:411-466`؛ `AppController.kt:2940-3160` | محلی | کارت وعده | یک تزریق؛ حالا بستن ردیف ادغام فقط در تأیید | — |
| تیتراسیون پزشک (بالا/ضریب) | بله — `DoctorTitration.kt:55-328` (وعدهٔ تزریق‌نشده حذف شد ✓) | `doctorTitration` سرور strip → pull نگه می‌دارد (محلی) | Home `titrationFa`، دکمهٔ مدیر | پیشنهاد با PIN مدیر | S34-01 (پایهٔ پایین خودکار شد) |
| قاعدهٔ «قند زیر ۸۰ → پایه −۱» | بله — `DoctorTitration.kt:211-258`؛ `AppController.kt:2612-2629, 2706-2717` | محلی + payload پایه (`reducedForLowGlucose`) | کارت خانه، اعلان آلارم، ثبت پایه | **تغییر خودکار دوز امروز بدون تأیید مدیر** | S34-01 (بحرانی)، S34-09 |
| یادگیری روتین | بله — `RoutineLearning.kt:343-640` (`shareNear`، نمونه‌های برچسبی، قید فاصله) | pull نگه می‌دارد؛ backup نه؛ سرور strip (پروب [0]) | `AlarmTimesScreen` + `constraintNoteFa` | آلارم‌های روزمره را تا ±۶۰ جابه‌جا می‌کند (شب/پایه هرگز) | S34-02 (نمونه‌های پیش‌نویس)، S34-04 (ناشتا منجمد، قید شب)، S34-05 (پینگ‌پنگ)، S34-10 |
| نکتهٔ امروز | بله — `DailyTip.kt:47-143`؛ `AppController.kt:852-921` | محلی/پروفایل | `HomeScreen:220` | فقط متن | S34-15 |
| آلارم DND | بله — `NotificationChannels.kt` | `bypassSilentDnd` سرور ندارد؛ pull نگه می‌دارد (محلی) | سوییچ مدیر | صدای آلارم در سایلنت/DND | بین گوشی‌ها نه |
| پیام خانواده | بله — `FamilyMessage.kt`؛ `AppController.kt:4801-5010, 5265-5345, 5349-5415` | **سرور strip → تحویل صفر** (پروب [0]) | `FamilyMessagesScreen`، کارت Home | فقط روی همان گوشی | S34-11 |
| آموزش و پیشرفت | بله — `Education.kt`، `EducationProgress.kt` | محلی/prefs؛ backup ندارد؛ سرور strip | `GuidesScreen` | تیک/پیشرفت همان نفر | S34-12 |
| سیاست اصلاح/حذف | بله — `EntryEditPolicy.kt`؛ `AppController.kt:3690-3830` | محلی + صف | دکمه‌های Log | قفل PIN؛ حذف روز قبل دلیل ثابت | S33-13 → S34-18 |
| گزارش پزشک | بله — `DoctorReport.kt:55-250` | محلی؛ PDF | سه کارت صفحه + PDF | گزارش درست‌تر (S33-01 رفع) | S34-09 |
| `MealGuidance` | بله — `MealGuidance.kt` | محلی | کارت مرحلهٔ غذا | فقط متن | — |
| تحلیل AI | سرور — `actions.ts:2598-2719` | server `learning.aiAnalysis`؛ pull می‌آورد | `AnalysisScreen`: خلاصه + پیشنهادها + accept/reject + سه سوییچ | فقط متن/ثبت تصمیم؛ دوز را عوض نمی‌کند | S34-06، 07، 08 |
| تعارض همگام‌سازی | بله — `AppController.kt:4285-4345, 4737-4800` | — | `syncConflictFa` با شمارش | هشدار | — |
| پیش‌نویس/یادآور «زدی؟» و «۱۰ دقیقه دیگر» | بله — `AppController.kt:1393-1420, 1997-2036`؛ `Alarms.kt:743-754` | LOCAL_ONLY، صف نمی‌شود؛ pull نادیده می‌گیرد | کارت Home + آلارم | یادآور و گیت pending | S34-02 (چکه به منطق‌های دیگر)، S34-13 |
| به‌روزرسانی درون‌برنامه‌ای | بله — `AndroidPorts.kt:406-535`؛ `AppController.kt:907-917, 1376-1389` | `appUpdate` در سرور نیست (پروب [0]) | کارت Home | هرگز فعال نمی‌شود | S34-14 |

---

### ادعاهای README / متن اپ در برابر کد (test34)

| منبع:خط | ادعا (نقل) | واقعیت کد test34 |
|---|---|---|
| `README.md:11`, `README-fa.md:11` | «نسخه آزمایشی 2.0.0-native-test34» | `build.gradle.kts:34-35` test34/64 ✓ **درست شد** |
| `README.md:7` | «قانون پلکانی پزشک فقط با تأیید خانواده/مدیر اعمال می‌شود» | با S34-01 ناسازگار: کاهش پایهٔ امروز خودکار و بدون تأیید در نمایش/اعلان/ثبت اعمال می‌شود |
| `README.md:13` | «اگر قند دو ساعت بعد … برنامه اصلاحی را … نشان و ثبت می‌کند» | درست با تأیید کاربر؛ پنجرهٔ برچسب ۹۰–۱۵۰ شد (`NextStep.kt:337`, `Test27`) ولی اصلاحی؟ بررسی شود که پنجرهٔ اصلاحی/برچسب یکی است |
| `README.md:7` | «یادگیری برنامه فقط پیشنهاد می‌دهد و بدون تأیید مدیر و پزشک دوز را عوض نمی‌کند» | با سوییچ‌های تازه و `doctorConfirmed` که مدیر خودش تیک می‌زند، می‌تواند دوز میان‌وعده را عوض کند (S34-03)؛ تیک «پزشک تأیید کرده» بی‌شاهد است |
| `AppController.kt:1054` (ruleFa) | «ناشتای زیر ۸۰: همان روز پایه −۱» | کد هر قند <۸۰ امروز را می‌گیرد (S34-01) |
| `ManagerScreens.kt:692-702` | «یک ارائه‌دهنده هوش مصنوعی بیرونی… میانگین و پراکندگی قند، … واحدهای غذا و انسولین ثبت‌شده و زمان‌ها» | نام ارائه‌دهنده نیامده؛ پراکندگی/واحدها/زمان‌ها به آن شکل فرستاده نمی‌شود (S34-06) |
| `ManagerScreens.kt:795-797` | «یادگیری فقط پیشنهاد می‌دهد. اعمال روی دوز میان‌وعده فقط با تأیید پزشک ممکن است» | رویه درست است ولی «تأیید پزشک» فقط یک تیک مدیر است |
| `FamilyMessagesScreen.kt:89` | «پیام کوتاه فقط به گوشی انتخاب‌شده می‌رسد.» | نادرست (پروب [0]؛ S34-11) |
| `AppController.kt:5321` | «پیام برای X ارسال شد.» | سرور `ok:true` می‌دهد ولی `getState` کلید را ندارد → گوشی دیگر نمی‌گیرد (S34-11) |
| `AppController.kt:5329-5331` | «پیام روی این گوشی ثبت شد، ولی به سرور نرسید…» | ✓ صادق (رفع S33-03 بخش صف) |
| `AppController.kt:5677` | «موافقت لغو شد … روی سرور هم ثبت شد» / «روی سرور هنوز پاک نشده…» | ✓ صادق (S33-05 رفع) |
| `HomeScreen.kt:125` | «هنوز تزریق نشده» | پیش‌نویس از لحظهٔ تصمیم ساخته می‌شود؛ ممکن است تزریق شده باشد (S34-13) |
| `HomeScreen.kt:110-114` + `AppController.kt:907-917` | «نسخه تازه برنامه آماده است…» | هرگز نمایش داده نمی‌شود چون `appUpdate` نمی‌آید (S34-14) |
| `ManagerScreens.kt:281-287` | «برای حفظ فاصله از رویداد بعدی، این زمان کمی جابه‌جا شد.» | ✓ متن هست، ولی در مورد ناشتا دلیلش رویداد فانتوم صبحانه است و یادگیری ناشتا را قفل می‌کند (S34-04) |

---

### فاز ۲ (سرور) — به‌روزرسانی نسبت به s33

همهٔ S33-19/S33-20 دست‌نخورده‌اند (سرور بایت‌به‌بایت test33). افزودهٔ test34 برای فاز ۲:
- **`appUpdate`** (S34-14): `{versionCode:int, versionName:string, apkUrl:url(https), sha256:hex}` در `settingsSchema`/`getState`، فقط‌خواندنی از سمت مدیر (updateSettings نباید از کلاینت بگیرد؛ از env/جدول جدا بخواند).
- **`fastingWindowMigrated`** (S34-10): یا به schema اضافه شود یا کلاینت پرچم را محلی نگه دارد (کم‌هزینه‌تر).
- **`bypassSilentDnd`** در `alarms` (S33-12).
- **`routineLearning`/`familyMessages`/`educationProgress`/`doctorTitration`/`standards`** در schema با merge درست (`readBy` اتحاد) (S33-19).
- **تست هارنس `applyToDose`** به‌عنوان گیت پذیرش (S34-03) — اگر لازم شد، سرور بتواند payload میان‌وعده با `learning.applyToDose=true` را با tolerance/محاسبهٔ مشترک بپذیرد.
- پذیرش `updateLearningState` از قبل درست است (پروب [1]) و مسیر کلاینت باید به آن منتقل شود (S34-07).

---

### پوشش تست و آنچه قابل راستی‌آزمایی نبود

- **شمارش:** ۴۴ فایل تست، ۴۰۷ `@Test` (test33: ۴۴/۳۹۷)؛ `Test34FixesTest.kt` با ۱۰ تست تازه. فایل‌های تغییریافتهٔ تست: `DomainGoldenTests` (افزودن وعدهٔ تزریق‌شده به `coefficientWatch` و متن CSV)، `Test27RemainingFixesTest` (پنجرهٔ ۱۵۰ دقیقه)، `IntegrationTest`، `Test29ControllerTest` (پیش‌نویس به‌جای «هیچ ردیفی»، حذف صف پیام خانواده)، `Phase8MultiDeviceSyncTest` (امضای `notifyAdvice`).
- **آنچه تست واقعاً می‌گیرد:** جدول پزشک با `not_injected/pending/missed`؛ پنجرهٔ قند بعد از وعده؛ قواعد شب/افت اصلاحی؛ `effectiveBasalToday` برای قند ۶۴ ساعت ۰۳:۰۰ و «پایه ثبت‌شده امروز»؛ `alternatingRoutineIsVariable`؛ `useFixedCoefficient`؛ پیام خودی در فهرست خوانده‌نشده؛ `isStaleAlarmNotification`.
- **آنچه پوشش ندارد:** pull-preserve `routineLearning`/`bypassSilentDnd`؛ `applyBackupSettings`؛ سوییچ‌های یادگیری و `decideAnalysisSuggestion`؛ قید فاصله‌ها و clamping ناشتا؛ دادهٔ متناوب ۱۱:۳۰/۱۴:۰۰؛ `deferPendingInsulin`/`pendingRemindAtMs`؛ چکهٔ پیش‌نویس در `loggedMealToday/nextMealUnlogged/RoutineLearning`؛ `applyToDose` با سرور واقعی؛ `begin update` (`getState.appUpdate`)؛ text رضایت.
- **راستی‌آزمایی‌نشده (صریح):** (۱) Kotlin/Compose هرگز کامپایل/اجرا نشد؛ همهٔ یافته‌های Kotlin از روی کد و پورت Python است (`sim_routine34.py` با انتظارهای شناخته‌شدهٔ Phase4 و Test34 تطبیق داده شد). (۲) `Test34FixesTest` واقعاً اجرا نشد؛ «سبز شدن» آن از روی منطق کد و پورت اثبات نشده است، جز سنجش‌های عددی که در همین گزارش آمد (T1 shareNear=0.519). (۳) مسیر موفق `analyzePatterns` با `ctx.inference` واقعی طی نشد؛ پروب با stub. (۴) `updateSettings` پروب‌شده با stub `defineAction` است؛ در runtime واقعی zod در ورودی هم اضافه‌ها را strip می‌کند، ولی نتیجهٔ نهایی (دریافت‌نشدن در `getState`) یکی است. (۵) تطابق Kotlin `Learning.kt` با `learning.ts` در حالت `applyToDose=true` **سنجیده نشد** (فقط یک اختلاف fallback مشخص یافت شد).
- **اسنپ‌شات‌ها دست نخوردند.**

---

### خروجی‌های قابل‌بازتولید (`work/diabetes-app/scratch/s34-smart/`)

| فایل | چه چیزی را ثابت کرد |
|---|---|
| `sim_routine34.py` + `sim_routine34.out` | پورت وفادار `RoutineLearning` test34؛ T1 تست `alternatingRoutineIsVariable` واقعاً `VARIABLE` می‌دهد (shareNear 0.519، میانه ۱۲:۴۵)؛ T2 متناوب ۱۱:۳۰/۱۴:۰۰ → `VARIABLE` ولی ۲۳ تغییر `applied` در ۳۰ روز (پینگ‌پنگ باقی)؛ T3/T3b برچسب قبل ناهار + ناهار −۱۵ درست (هدف ۱۲:۳۰ / ۱۳:۰۰)؛ T4 عادت‌های افراطی؛ T5 bedtime ۰۰:۳۰ با night ۰۳:۰۰ → ۲٫۵ ساعت باز می‌ماند؛ T6 عادت ناشتا ۱۰:۰۰ → قید صبحانه فانتوم آن را به ۰۹:۰۰ برمی‌گرداند (window_end ۰۹:۳۰)؛ T7 شام ۲۲:۴۵ → ۲۱:۰۰؛ self-check فیدلیتی Phase4 (steady 12:45، variable 12:53، gradual 19:15→20:00، weekend 10:00) سبز. |
| `harness/probe-s34.ts` + `harness/probe-s34.out` | [0] `getState` هنوز `routineLearning`، `familyMessages`، `educationProgress`، `appUpdate`، `doctorTitration`، `fastingWindowMigrated` و `alarms.bypassSilentDnd` را strip می‌کند (در DB خام هستند)؛ [1] `decideAnalysisSuggestion` از مسیر `updateSettings` وضعیت `accepted` را ذخیره می‌کند ولی `settingsUpdatedAt` جلو می‌رود؛ `updateLearningState` همان تصمیم را بی‌جلو‌رفتن ساعت ذخیره می‌کند؛ [2] سه سوییچ `enabled/doctorConfirmed/applyToDose` با `updateSettings` پذیرفته می‌شوند و سرور `applyToDose` بدون `doctorConfirmed` را رد می‌کند؛ [3] «ثبت پایهٔ ۲۰ واحد در برابر دستور ۲۱» (`reducedForLowGlucose`/`lowGlucose` در payload) `ok:true` می‌گیرد. |
| `diff-main.txt`, `diff-AppController.txt` | دیف کامل `app/src/main/java` (۲٬۹۴۳ خط) و `AppController.kt` (۱٬۳۰۱ خط) برای خط‌یابی. |

*پایان گزارش `review/s34-smart.md`.*
## رابط کاربری، تجربه و پلتفرم — بازبینی سخت‌گیرانهٔ test34

**اسنپ‌شات (frozen، فقط‌خواندنی):** `/workspace/work/diabetes-app/gh34/pristine/c34` — کامیت `4d5a4c62a12d`، `versionName = "2.0.0-native-test34"`، `versionCode = 64`، بستهٔ `ir.ckar.diabetesapp`. ۸۲ فایل main `*.kt`، ۴۵ فایل تست، ۴۰۷ `@Test`.
**مقایسه:** `gh33/pristine/pediatric-diabetes-app--b86eb9c0d66e` → gh34 (۴۱ فایل تغییریافته/تازه در `app/`؛ `server/`، `client/`، `docs/` بدون تغییر). diffها در `scratch/s34-uiux/`: `diff-app.diff` (۳۴۶۵ خط)، `diff-tools.diff` (۷۳ خط).
**روش:** خوانش ایستای کامل diff و فایل‌های جاری: `MainActivity.kt`، `AppController.kt` (بخش‌های تازه/تغییریافته)، `AndroidPorts.kt`، `Ports.kt`، `Alarms.kt`، `AlarmFollowUp.kt`، `AlarmNotifications.kt`، `AlarmScheduler.kt`، `Receivers.kt`، `DoctorReport.kt`، `DoctorTitration.kt`، `RoutineLearning.kt`، `SnackRule.kt`، `StandaloneCorrection.kt`، `PostMealCorrection.kt`، `Models.kt`، `EntryCodec.kt`، `SettingsCodec.kt`، `FamilyMessage.kt`، `DiabetesApp.kt`، `UiModels.kt`، `Common.kt`، `HomeScreen.kt`، `MealScreens.kt`، `LogReportScreens.kt`، `ManagerScreens.kt`، `ManagerSubScreens.kt`، `GuidesScreen.kt`، `FamilyMessagesScreen.kt`، `BasalScreen.kt`، `EntryTimeSelector.kt`، `AndroidManifest.xml`، `file_paths.xml`، `strings.xml`، تست‌های تغییریافته/تازه (`Test34FixesTest.kt`، `IntegrationTest.kt`، `Test29ControllerTest.kt`، `DomainGoldenTests.kt`، `Test27RemainingFixesTest.kt`، `Phase8MultiDeviceSyncTest.kt`) و `tools/run-unit-tests.sh`.
**پیشوند مسیرها:** همهٔ مسیرهای `ui/…`، `integration/…`، `platform/…`، `domain/…`، `sync/…` نسبت به `app/src/main/java/ir/ckar/diabetesapp/` هستند؛ مسیرهای `app/src/...`، `tools/...`، `server/...` کامل نوشته شده‌اند.
**محدودیت:** JDK / Android SDK / kotlinc / امولاتور این‌جا نیست. هیچ Kotlinای کامپایل یا اجرا نشد و ۴۰۷ `@Test` هم اجرا نشدند؛ همهٔ نتایج «ایستا از روی کد» هستند و موارد وابسته به پلتفرم/دستگاه «نیازمند تأیید» علامت‌گذاری شده‌اند.

---

### حکم

**test34 مثل test33 هنوز بیلد نمی‌شود:** سه فونت ارجاع‌شده در `ui/theme/Theme.kt:123-127` و `platform/ReportExporter.kt:106,109` (`R.font.vazirmatn_regular/medium/bold`) در مخزن نیستند — `app/src/main/res/` فقط `drawable/layout/mipmap-anydpi-v26/values/values-night/xml` دارد و هیچ `res/font` یا `*.ttf/*.otf` در gh34 نیست (U33-01، بحرانی، **باز**). چون `tools/run-unit-tests.sh` اول `:app:compileDebugUnitTestKotlin` را اجرا می‌کند، هیچ‌یک از ۴۰۷ تست هم روی این اسنپ‌شات اجراشدنی نیست؛ پس همهٔ ادعاهای «رفع شد» فقط از روی کد است.

با این حال، **کیفیت کد UI/منطق این دور محسوس بهتر شده است**: از ۳۴ ردیف U33، **۱۴ مورد کامل رفع، ۷ مورد نیمه، ۱۳ مورد باز** (۵ حذف هم باز). مهم‌ترین رفع‌ها: کلید یکتای اسکرول `Page` (U33-02)، برگشتن پیش‌نویس/آلارم «انسولین را زدی؟» (U33-04)، حذف صف بی‌PIN پیام خانواده با پیام صادق (U33-03)، `givenUnits` برای جدول پزشک (U33-05)، «یادآوری قند» به‌جای نام کودک (U33-08)، حذف تایم‌اوت بی‌اثر `runBlocking` (U33-09)، سه بخش فشردهٔ گزارش (U33-11)، حذف تایم‌اوت بی‌اثر و راه‌اندازی `syncMutex`/quiet sync، پنجرهٔ ۹۰–۱۵۰ دقیقهٔ برچسب «دو ساعت بعد غذا»، اصلاح دوراهی‌های متنی `SettingsValidation`/`SnackRule` و برچسب منبع روتین، و اسکریپت تست با کشف خودکار کلاس‌ها (بدون کاهش پوشش: ۴۰ کلاس + `DomainGoldenTestsKt`).

اما سه مشکل تازهٔ این دور که باید قبل از نصب خانوادگی حل شوند:
- **دکمهٔ «ده دقیقه دیگر می‌زنم» در مسیر اصلاحی از صفحهٔ قند (`Destination.RESULT`) مرده است** و انتخابگر «ساعت واقعی» آنجا دوز را بازمحاسبه نمی‌کند — یعنی در رایج‌ترین مسیر اصلاحی، دو کنترل تازه هیچ کاری نمی‌کنند (U34-01).
- **پیش‌نویس‌های orphan:** برگشت از صفحهٔ نتیجه و تصمیم دوباره، یا defer و بعد یک وعدهٔ تازه، ردیف pending دوم می‌سازد؛ ردیف قدیمی هرگز بسته نمی‌شود و گیت `pendingInsulin` موتور دوز/میان‌وعده و کارت خانه را برای همیشه درگیر می‌کند (U34-02).
- **همگام‌سازی «سریع»: فاصلهٔ polling از ۱۲۰ به ۱۵ ثانیه کم شد** و هر ۱۵ ثانیه pull کامل + `refreshAll` (شامل `scheduleAlarms` با `commit()` و رندر ویجت) اجرا می‌شود، حتی وقتی چیزی عوض نشده؛ همراه با نبودِ `NET_CAPABILITY_VALIDATED` — باتری/داده/کندی برای گوشی مادر (U34-09).

جریان «به‌روزرسانی داخل برنامه» تازه است و پایهٔ امنیتی‌اش خوب است (HTTPS اجباری، SHA-256، تطابق packageCode/امضا با امضای برنامهٔ فعلی، تصدیق نصب با خود کاربر، ۶۰MB سقف حجم) ولی از نظر UX و چند مسیر شکست نیمه‌کاره است: ریدایرکت‌های HTTPS رد می‌شوند، `busyMutex` را در تمام مدت دانلود نگه می‌دارد (ثبت‌های درمانی پشت آن معطل می‌مانند)، دکمه قفل نمی‌شود، و پیام‌ها/برچسب‌ها ناهم‌خوان‌اند (U34-06..08، U34-13).

**ترتیب پیشنهادی:** ۱) U33-01 (فونت) تا اپ بیلد/اجرا شود؛ ۲) U34-01 (دکمه مرده`Destination.RESULT`)، U34-02 (پیش‌نویس orphan)؛ ۳) U34-06/07/08 (جریان به‌روزرسانی) و U34-09 (polling)؛ ۴) U34-03/04/10 (گزارش و متن پایه)؛ ۵) بقیهٔ U34 و بازمانده‌های U33 (بخش «وضعیت U33»).

---

### چه چیزی در test34 واقعاً درست شد (کوتاه)

- **نقشهٔ اسکرول `Page`:** `LocalPageScrollKey` (`ui/components/Common.kt:83-91`) و `ProvidePageScrollKey("page-" + destination.name [+ "-" + mealStep])` دور `DestinationContent` در `AnimatedContent` (`ui/DiabetesApp.kt:367-377`)؛ دیگر دو صفحهٔ هم‌زمان یک کلید `rememberSaveable` ندارند (U33-02 ✅).
- **پیش‌نویس pending برگشت:** `savePendingDraft`/`deletePendingDraft` (`integration/AppController.kt:1997-2036`) ردیف `meal/pending/LOCAL_ONLY + unconfirmedDraft=true` را می‌سازد و هرگز addEntry در صف نمی‌گذارد؛ `confirmPendingInternal` همان ردیف را با `addEntry` قطعی می‌کند (`:3328-3450`). در نتیجه آلارم `confirmInsulin` (`domain/Alarms.kt:741-754`)، کارت خانه (`pendingConfirmFa`) و گیت `pendingInsulin` دوباره زنده شدند (U33-04 ✅، با عارضهٔ U34-02).
- **آلارم «ده دقیقه دیگر می‌زنم»:** `deferPendingInsulin` (`:1393-1419`) زمان یادآوری را `pendingRemindAtMs` می‌گذارد و `upcomingAlarms` همان را برای آلارم های `confirmInsulin` به کار می‌برد (`Models.kt:95`، `EntryCodec.kt:74`، `Alarms.kt:749-753`).
- **پیام خانواده بدون صف بی‌PIN:** `sendFamilyMessage` دیگر `updateSettings` بدون pin صف نمی‌کند و متن صادق می‌دهد (`:5320-5342`)؛ «دیدم» هم صف نمی‌کند (`:5395-5408`)؛ `Test29ControllerTest:205-222` به‌روز شد (U33-03 ✅، ولی رسید بدون مدیر ارسال نمی‌شود — در U33-14/27 می‌آید).
- **جدول پزشک فقط تزریق‌شده:** `givenUnits` (`domain/DoctorReport.kt:69-72`)، اصلاحی‌ها/گزارش غذا (`:118، :224`)، و پایه فقط `status=="done"` (`:122-125`)؛ تست در `Test34FixesTest:20-46` (U33-05 ✅).
- **حریم خصوصی اعلان:** هر دو `publicVersion` «یادآوری قند» شد (`platform/AlarmNotifications.kt:75,162`)؛ grep «محمد» در `app/src/main` صفر (U33-08 ✅).
- **آلارم بدون وابستگی به شبکه:** `AlarmReceiver` مسیر غیرایمن فقط `refreshAlarmsBlocking()` محلی می‌زند و نسخهٔ تازهٔ رجیستری را `fire` می‌کند (`platform/Receivers.kt:68-96`)؛ `NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS` بی‌استفاده شد (U33-09 ✅، ثابت مرده در D34-06).
- **کانال توصیه:** `postAdvice` از `channelForKind(kind, sound, vibrate, bypassSilentDnd)` استفاده می‌کند (`AlarmNotifications.kt:141-147`) و تنظیمات صوت/لرزش/DND از `AppController` پاس می‌شود (U33-16 ✅؛ تست جدید ندارد).
- **اعلان توصیهٔ یک‌باره در sweep:** `isStaleAlarmNotification` برای id=1002/tag `advice-*` فقط بر اساس سن ۹۰ دقیقه کهنه می‌شود (`platform/AlarmFollowUp.kt:206-217`، `AlarmScheduler.kt:174-177`) — دیگر اولین refresh توصیهٔ درست را پاک نمی‌کند (تست: `Test34FixesTest:82-96`).
- **گزارش صفحه:** سه کارت «جدول پزشک/گزارش غذا/خلاصه» (`ui/screens/LogReportScreens.kt:193-216`) و دکمه‌های بازه با ✓ و `selected` (`:171-192`، `AppController.reportRange:3934-3938`) (U33-11/بخشی از U33-30 ✅، با نواقص U34-03).
- **دوز بعد از تغییر ساعت روی RESULT:** `setMealManualTime` اگر `MEAL/RESULT` باشد `decideMeal` را با `lastMealDecisionInput` دوباره اجرا می‌کند (`:2662-2676، 2902`)؛ پنجرهٔ برچسب «دو ساعت بعد غذا» به ۹۰–۱۵۰ دقیقه هم‌راستا شد (`domain/NextStep.kt:337`، `Test27RemainingFixesTest:15-31`) (U33-20 ◐).
- **آنالیز هوشمند:** دکمه فقط با `aiEnabled` فعال (`ManagerScreens.kt:678-682`)، `requestAnalysis` وضعیت را نگه می‌دارد و بدون کلید خطای روشن می‌دهد (`:5426-5433`)، `aiPending == true` (`:1091`)؛ متن رضایت دقیق‌تر شد (`ManagerScreens.kt:693-701`)؛ سه سوییچ یادگیری و دکمه‌های پیشنهاد تحلیل اضافه شد (U33-22 ✅؛ U34-11 برای UI تازه).
- **متن‌ها:** پرانتز `LEARNED_WEEKDAY_FALLBACK` بسته شد (`RoutineLearning.kt:69`)؛ «عدد را…»، «تیک تأیید پزشک را…»، «حساب می‌شود…» و چند «رو/می‌شه» در `SettingsValidation.kt`/`SnackRule.kt` فارسی معیار شد؛ «آخرین قند … در ساعت …» (`MealGuidance.kt:148`)؛ پایان‌بندی صادقانهٔ لغو رضایت (`AppController.kt:5677`) (U33-10 ✅، U33-13 ✅).
- **آستانه/گیت‌های تازهٔ دامنه که UI را عوض می‌کنند:** اصلاحی در ۲۲:۳۰–۰۴:۵۹ و در جریان افت قند بسته شد (`StandaloneCorrection.kt:24-29, 78-95`؛ `PostMealCorrection.kt:104-110`)؛ کپی پیام ۳۵۰+ دیگر دوز فرمول را چاپ نمی‌کند (`AppController.kt:2462-2470`)؛ مصرف یادگیری به‌صورت «پیشنهاد (اعمال نشده)» در RESULT دیده می‌شود (`:3109-3119`).
- **تست‌ها:** `Test34FixesTest.kt` با ۱۰ تست معنادار (نه تاتولوژی) اضافه شد؛ `IntegrationTest`/`Test29ControllerTest`/`DomainGoldenTests`/`Test27RemainingFixesTest` هم‌راستا شدند؛ `tools/run-unit-tests.sh:20-29` کلاس‌های unit را با `find '*Test.class'` کشف می‌کند (به‌جای فهرست دستی) و ۷ کلاس اسکرین‌شات را حذف می‌کند؛ شمارش: ۴۰ کلاس unit + `DomainGoldenTestsKt` (قبلاً ۳۹+۱؛ حالا + `Test34FixesTest`). پوشش کم نشده و ۴۰۷ `@Test` است.

---

### جدول اقدام آزمایشگاه بازبینی (test34)

| شناسه | نوع | شدت | محل (فایل:خط) | کار دقیق | معیار پذیرش/تست |
|---|---|---|---|---|---|
| **U34-01** | اصلاح | بالا | `ui/DiabetesApp.kt:432-446`؛ `ui/screens/MealScreens.kt:505-506, 534-543`؛ `integration/AppController.kt:2414, 2423, 2662-2676` | مسیر اصلاحی از صفحهٔ قند (`saveGlucoseInternal`) به `Destination.RESULT` می‌رود و در آن شاخه `DoseResultScreen` بدون `onDefer` (پیش‌فرض `{}`) رندر می‌شود؛ بنابراین دکمهٔ تازهٔ «ده دقیقه دیگر می‌زنم» در رایج‌ترین مسیر اصلاحی **مرده** است. همچنین `setMealManualTime` فقط `destination==MEAL && mealStep==RESULT` را بازمحاسبه می‌کند؛ در `Destination.RESULT` انتخابگر «ساعت واقعی تزریق» نمایش داده می‌شود ولی دوز/گیت شب/IOB را بازمحاسبه نمی‌کند. | `Destination.RESULT -> DoseResultScreen(... onDefer = callbacks.deferPendingInsulin ...)`؛ یا `deferPendingInsulin` را به `destination==RESULT` هم تعمیم دهید و `setMealManualTime` برای همان مسیر `saveGlucoseInternal`/تصمیم اصلاحی را دوباره بزنید (یا انتخابگر را از آن شاخه بردارید). تست: `saveGlucose("316")` → `Destination.RESULT` → `deferPendingInsulin()` → draft `pendingRemindAtMs=now+10m`، HOME `pendingConfirmFa != null`، آلارم `confirmInsulin` در آن زمان. تست Compose: دکمه در `Destination.RESULT` کلیک‌پذیر و اثرگذار باشد. |
| **U34-02** | اصلاح | بالا | `integration/AppController.kt:1942-1950, 1997-2026, 2964-2982, 3220-3235` | `back()` از `MEAL/RESULT` `decisionEntryId/pendingMealEntryId` را صفر می‌کند ولی پیش‌نویس را نگه می‌دارد؛ تصمیم بعدی `savePendingDraft` چون فقط با `decisionEntryId` تطبیق می‌دهد، **پیش‌نویس تازه** می‌سازد و ردیف قدیمی `pending/LOCAL_ONLY` برای همیشه orphan می‌ماند. همان اتفاق بعد از defer (`:1407-1409` هم شناسه‌ها را صفر می‌کند) و شروع وعدهٔ تازه رخ می‌دهد. ردیف orphan در `pendingInsulin` (`:2964-2976` هر pending دیگر را true می‌کند) و در `pendingEntry()`/کارت خانه/لاگ/گزارش می‌آید؛ موتور دوز/میان‌وعده هشدار «یک انسولین ثبت شده ولی هنوز معلوم نیست…» می‌دهد یا ASK می‌شود (`domain/DoseEngine.kt:205-208`، `domain/SnackRule.kt:333-339`) و کاربر سالک فقط یکی را می‌بیند. | در `back()`/defer `decisionEntryId` را برای همان پیش‌نویس نگه دارید یا در `decideMeal` پیش از ساخت payload جدید هر پیش‌نویس `unconfirmedDraft` را که هنوز پاسخ نگرفته (مثلاً `pendingEntry()` جدیدترین) بازیابی/حذف کنید؛ در `savePendingDraft` جست‌وجو را `decisionEntryId ?: pendingMealEntryId ?: (پیش‌نویس قبلی همین تصمیم)` کنید و orphanها را حذف/بازنویسی کنید (نه انباشت). تست Integration: meal→RESULT(Inject)→back→تغییر غذا→continue→Inject→ دقیقاً یک ردیف pending؛ `pendingInsulin` در محاسبهٔ جدید false؛ سناریوی defer→وعدهٔ تازه هم فقط یک ردیف pending قابل‌مشاهده و گیت شفاف بدهد. |
| **U34-03** | اصلاح | متوسط | `integration/AppController.kt:1609-1633`؛ `domain/DoctorReport.kt:184, 235`؛ `ui/screens/LogReportScreens.kt:194-219` | `doctorReportLines`/`foodReportLines` وقتی ردیفی نیستند **یک رشتهٔ جایگزین** برمی‌گردانند، پس `doctor.isEmpty() && food.isEmpty()` هرگز true نیست: `emptyFa` («در این بازه چیزی ثبت نشده است.») **کد مرده** است و بازهٔ خالی دو کارت «جدول پزشک: در این بازه ثبتی نیست.»/«گزارش غذا: در این بازه غذایی ثبت نشده.» نشان می‌دهد. در حالت پُر، سرخط داخلی هر لیست («جدول قند و انسولین (جدول پزشک)»، «گزارش غذا (جدا از جدول پزشک)») با `titleFa` همان کارت تکرار می‌شود. | فهرست‌های خالی واقعی برگردانید (`emptyList`) و `emptyFa` را از `reportStatsLines`/`doctorTableRows`/`foodReportRows` تعیین کنید؛ سرخط‌های داخلی را از متن کارت بردارید. تست: بازهٔ بی‌داده → فقط کارت `emptyFa`؛ بازهٔ ۱۴روزه → سه کارت بدون سرخط تکراری؛ بازهٔ فقط‌غذا → بخش غذا دیده شود. |
| **U34-04** | اصلاح | متوسط | `domain/DoctorReport.kt:73-101` | (۱) `glucoseAfter` کاندیدها را به `kind == GLUCOSE` محدود نمی‌کند؛ فقط `glucose != null && !isContextOnly` را می‌گیرد. `nextMealAt` هم فقط وعده‌های `injected/no_insulin/not_injected` را مرز می‌گیرد، پس قندِ یک وعدهٔ `pending` (پیش‌نویس تازه) یا هر MEAL/HYPO با قند می‌تواند ستون «قند بعد» وعدهٔ قبلی را پر کند (اگر خواندن برچسب‌دار «دو ساعت بعد» نباشد). (۲) `glucoseBefore` تازه یک fallback ۰..۹۰ دقیقه قبل اضافه کرده که هیچ فیلتر برچسب/نوع ندارد؛ می‌تواند قند «دو ساعت بعد میان‌وعده» یا «قبل خواب» را به‌عنوان «قبل ناهار» جا بزند. | کاندیدهای `glucoseAfter` را `it.kind == EntryKind.GLUCOSE` کنید (و در `nextMealAt` وعده‌های `pending` را هم مرز بگیرید یا pending را کلاً از جدول حذف کنید). fallback `glucoseBefore` را به قندهای `GLOBAL` با برچسب‌های قبل‌وعده/ناشتا یا `meal.glucose` محدود کنید. تست واحد: وعدهٔ ناهار ۱۳:۰۰ + وعدهٔ `pending` ۱۵:۰۰ با قند ۱۱۰ → ستون بعد ناهار نه؛ قند ۱۵:۳۰ برچسب «دو ساعت بعد میان‌وعده» → ستون قبل ناهار نه. |
| **U34-05** | اصلاح | کم | `domain/DoctorReport.kt:57-61` | `usable` ردیف‌های `pending` (پیش‌نویس تأییدنشده) را هم وارد جدول پزشک/گزارش غذا می‌کند؛ روز/ستون بدون انسولین و بدون علامت «تأییدنشده» ساخته می‌شود. | `status == "pending"` را از `usable` حذف کنید یا با یادداشت «تأییدنشده» مشخص کنید. تست: فقط پیش‌نویس در روز → `doctorTableRows` ردیف نسازد. |
| **U34-06** | اصلاح | متوسط | `integration/AppController.kt:1376-1392`؛ `integration/AndroidPorts.kt:497-506`؛ `ui/screens/HomeScreen.kt:110-116` | نقص‌های UX جریان به‌روزرسانی: (a) اگر `appUpdate` `apkUrl`/`sha256`/`versionCode` نداشته باشد `installAppUpdate` بی‌صدا `return` می‌کند ولی کارت/دکمه هست → دکمهٔ مرده؛ (b) پیام «اول اجازه نصب از این برنامه را بده، بعد دوباره دکمه به‌روزرسانی را بزن» به دکمه‌ای اشاره دارد که اسمش «گرفتن و نصب نسخه تازه» است و مکانیزم بازگشت خودکار ندارد؛ Snackbar با `SnackbarDuration.Long` (~۱۰ثانیه) احتمالاً بعد از برگشت از Settings گم شده و کاربر باید حدس بزند؛ (c) هیچ پیشرفت/وضعیت ماندگار دانلود نیست و پس از پایان یا خطا فقط Snackbar موقت است؛ دانلود در پس‌زمینه با کشته‌شدن اپ بی‌صدا قطع می‌شود؛ (d) `update.apk` بعد از بازشدن نصب‌کننده پاک نمی‌شود (تا ۶۰MB در cache)؛ (e) خطای `catch (Throwable)` همهٔ علت‌ها را «اینترنت را بررسی کن» می‌کند. | در AppController اگر `appUpdate` ناقص است کارت را نشان ندهید یا خطای روشن بدهید؛ متن مجوز نصب با برچسب دکمه یکی شود و بعد از برگشت، دکمه‌ش یک‌بار قابل‌زدن بماند/خودکار ادامه دهد؛ پیام مرحله‌ای در `HomeUiState.updateProgressFa` (دانلود/بررسی/نصب) با دکمهٔ غیرفعال؛ `conn.disconnect()` و حذف فایل بعد از `startActivity` موفق یا در شروع بعدی؛ نگاشت خطا به پیام‌های متمایز. تست: build/state test برای `appUpdate` ناقص؛ تست UI برای وضعیت busy. |
| **U34-07** | اصلاح | متوسط | `integration/AppController.kt:1376-1392`؛ `integration/AppController.kt:289-311` | `installAppUpdate` کل دانلود را داخل `launchBusy`/`busyMutex` می‌برد؛ دانلود یک APK (تا ۶۰MB) می‌تواند ده‌ها ثانیه طول بکشد و در این مدت همهٔ ثبت‌های دیگر (از جمله «زدم» روی صفحهٔ تأیید) پشت همان mutex صف می‌شوند. چون دکمهٔ خانه `state.busy` را نگاه نمی‌کند و `launchBusy` «صف می‌کند نه دور می‌ریزد»، ضربهٔ دوباره یک دانلود کامل دوم را هم صف می‌کند. | دانلود/بررسی فایل را خارج از `busyMutex` (فقط یک قفل/پرچم اختصاصی `updateInFlight`) اجرا کنید؛ دکمه در HomeScreen با `state.updateBusy` غیرفعال شود؛ `withContext(IO)` فقط برای I/O کافی است. تست: FakePlatform با دانلود کند → `injected()` فوراً تمام شود نه پشت به‌روزرسانی؛ دو ضربه → یک دانلود. |
| **U34-08** | اصلاح | متوسط | `integration/AndroidPorts.kt:406-431` | `instanceFollowRedirects = false` و شرط `responseCode in 200..299`؛ هر URL HTTPS که ۳۰۱/۳۰۲ بدهد (رایج برای assetهای GitHub Release) با «فایل به‌روزرسانی از سرور نیامد.» شکست می‌خورد و چون نصب داخل‌برنامه‌ای تازه است کاملاً بی‌اثر می‌شود. | ریدایرکت‌های HTTPS را تا سقف چند پرش دنبال کنید و در هر پرش فقط `https` را بپذیرید (و در صورت ریدایرکت به http خطا)؛ یا مستند کنید که `apkUrl` باید مستقیم و بدون ریدایرکت باشد. تست واحد/محلی با سرور استاب ۳۰۲→۲۰۰ و ۳۰۲→http (رد). |
| **U34-09** | اصلاح | متوسط | `MainActivity.kt:94-99, 196-213`؛ `integration/AppController.kt:5173-5186, 4742-4870, 651, 972` | حلقهٔ foreground از ۱۲۰ به **۱۵ ثانیه** کاهش یافت و هر بار `refreshFromServerQuietly` → `syncNowInternal(pull=true, quiet=true)`: pull کامل همهٔ صفحات (`pullServerState`)، `store.allEntries`، و `refreshAll()` که `platform.scheduleAlarms` (با commit همگام در SharedPreferences) و `platform.updateWidget` را بدون تشخیص تغییر داده اجرا می‌کند. نتیجه: باتری/داده/شارژ و کندی روی گوشی مادر، فشار روی سرور. علاوه بر این `updateCurrentNetworkState` هنوز فقط `NET_CAPABILITY_INTERNET` است (نه `VALIDATED`) و `NetworkCallback` فقط `onAvailable/onLost` دارد (بدون `onCapabilitiesChanged`) — همان باقی‌ماندهٔ U33-19. | فاصلهٔ polling را ≥۶۰ ثانیه یا تنها با سیگنال تغییر (نسخه/updatedAt سرور) کنید و در حالت idle pull سبک (فقط settings/updatedAt) بزنید؛ `refreshAll` را با «داده عوض شد» گیت کنید تا `scheduleAlarms`/widget هر ۱۵ثانیه زده نشود؛ `NET_CAPABILITY_VALIDATED` و `onCapabilitiesChanged` را اضافه کنید. تست: FakeSync شمارنده در ۶۰ثانیه idle ≤۱ pull و `scheduleAlarms` ≤۱ بار؛ تست شبکه بدون VALIDATED → offline. |
| **U34-10** | اصلاح | متوسط | `domain/DoctorTitration.kt:282-297`؛ `integration/AppController.kt:2618-2629` | متن کاهش پایه «یک واحد کمتر» را هاردکد کرده در حالی که `basalStepUnits` قابل تنظیم است (`DoctorTitration.kt:15`، `SettingsCodec.kt:75`)؛ اگر گام ۰٫۵ یا ۲ باشد متن با عدد (`eff.units`) نمی‌خواند. همچنین این کاهش «خودکار نمایش/ثبت» با پیشنهاد «کاهش انسولین پایه» که «اعمال» آن `applyTitration` را صدا می‌زند و `saveDoctorOrder` مقدار پایه را دائمی کم می‌کند (`AppController.kt:4462-4484`) هم‌پوشانی دارد؛ مدیر ممکن است فکر کند باید اعمال کند و پایه فردا هم کم بماند (به بازبین محاسبات/هوشمند هم مربوط است). | متن‌ها را با `faNum(rule.basalStepUnits)` بسازید («${faNum(step)} واحد کمتر»)؛ در پیشنهاد/کارت به مدیر صریح بگویید که کاهش امروز خودکار است و «اعمال» فقط ثبت تصمیم برای روزهای بعد است یا «اعمال» را برای BASAL_DOWN حذف کنید. تست: `basalStepUnits=0.5` → متن «۰٫۵ واحد» و `unreduced=21.5`. |
| **U34-11** | اصلاح | متوسط | `ui/screens/ManagerScreens.kt:604-628, 770-795`؛ `ui/UiModels.kt:292` | `LearningSwitchRow` تازه: فقط `Switch` کلیک‌پذیر است و کل ردیف نه (همان الگوی U33-31)؛ `contentDescription = labelFa` روی Switch باعث می‌شود TalkBack برچسب را دوبار بخواند (یک‌بار Text، یک‌بار Switch). دکمه‌های «با پزشک مطرح می‌کنم»/«رد» تازهٔ پیشنهاد تحلیل `state.busy` را نگاه نمی‌کنند، تأیید/بازخورد ندارند و دوبار‌زدن‌شان دو نوشتن settings پشت‌هم صف می‌کند. `AnalysisUiState.learningEnabled` پیش‌فرض `true` است (پیش از پر شدن از settings) و preview/ состояния اولیه نادرست نشان می‌دهد. | ردیف را `Modifier.toggleable(value=checked, enabled=enabled, role=Role.Switch, onValueChange=onChange)` کنید و `contentDescription` را از Switch بردارید (یا `MergeDescendants` + `clearAndSetSemantics`)؛ دکمه‌های پیشنهاد `enabled = !state.busy && suggestion.status=="pending"` و پس از کلیک برچسب «در حال ثبت…»؛ پیش‌فرض `learningEnabled` را null/خوانده‌شده کنید. تست Compose: کلیک روی متن سوییچ را عوض کند؛ TalkBack یک گره؛ دکمه در busy غیرفعال. |
| **U34-12** | اصلاح | متوسط | `ui/screens/MealScreens.kt:525-545`؛ `ui/components/Common.kt:304-340` | در Inject صفحهٔ نتیجه، سه دکمه در یک `Row` با وزن‌های ۱٫۴/۱/۱٫۲ و فاصلهٔ ۸dp قرار دارند: «زدم» + «نزدم» + «ده دقیقه دیگر می‌زنم» با آیکون ۲۲dp. در عرض ۳۶۰dp وفونت ۱٫۶، متن ۲۱حرفی دکمهٔ سوم در عرض ~۵۰dp می‌پیچد و نوار چسبان بلند/ناهم‌ارتفاع می‌شود (ایستا؛ screenshot لازم است). | «ده دقیقه دیگر می‌زنم» را به ردیف دوم تمام‌عرض یا دکمه‌ای با برچسب کوتاه‌تر «۱۰ دقیقه دیگر» منتقل کنید؛ اسکرین‌شات ۳۶۰×۶۴۰ fontScale=۱٫۶ برای Inject و ConfirmPending اضافه کنید و ارتفاع نوار/خوانابودن هر سه برچسب را تأیید کنید. |
| **U34-13** | اصلاح | کم | `integration/AppController.kt:1384, 3882, 4664, 5318-5328`؛ `integration/AndroidPorts.kt:505`؛ `domain/Alarms.kt:747-749`؛ `ui/screens/HomeScreen.kt:80-84, 123-128`؛ `ui/screens/FamilyMessagesScreen.kt:79-80` | ناهم‌خوانی‌های متنی: «فایل نسخه تازه **دارد گرفته** و بررسی می‌شود…» (دستور غلط؛ «دارد گرفته می‌شود و بررسی می‌شود»)؛ «دکمه به‌روزرسانی» vs برچسب «گرفتن و نصب نسخه تازه»؛ «این ثبت عدد قابل اصلاح ندارد.» برای یادداشت/pending؛ عنوان آلارم اصلاحی «اصلاحی هنوز تزریق نشده؛ بزن و ثبتش کن.» ولی متن اعلان «بگو انسولین را زدی یا نزدی تا دفتر کامل شود.» (`AppController.kt:531-535` برای هر confirmInsulin)؛ ویجت/عنوان خانه هنوز «انسولین را زدی؟» (`AppController.kt:977-1000`) در حالی که کارت خانه «هنوز تزریق نشده» و دکمه «ثبت تزریق با زمان» شده (گزینهٔ «نزدم» از برچسب دکمه پیداست نمی‌شود)؛ «نسخه سرور برمی‌گردد» → «برگشت»؛ پیام «وقتی اینترنت برگشت، مدیر دوباره ارسالش کند» وقتی گوشی اصلاً جفت نیست یا علت PIN است، و `FamilyMessagesScreen.kt:79-80` ورودی را همان لحظهٔ کلیک خالی می‌کند پس متن پیام گم می‌شود (بازماندهٔ U33-27). | متن‌ها را یکدست کنید (جدول رشته‌ها در جزئیات)؛ لابل دکمهٔ خانه یا «ثبت زدم/نزدم» یا کارت «هنوز تزریق نشده» را با گزینه‌ها هم‌راستا کنید؛ برای dosePurpose متن اعلان را جدا کنید؛ draft پیام خانواده را تا موفقیت نگه دارید. تست رشته‌ای/اسکرین‌شات. |
| **U34-14** | اصلاح | کم | `integration/AppController.kt:1109-1121` | `resultFa = serverAnalysisText ?: st.analysis.resultFa` در `refreshAll`؛ اگر سرور یک `aiAnalysis` قدیمی داشته باشد، نتیجهٔ تازهٔ محلیِ «درخواست تحلیل تازه» بلافاصله با متن کهنهٔ سرور جایگزین می‌شود (تا pull بعدی سرور). | زمان/نسخهٔ هر دو را نگه دارید و تازه‌تر را نشان دهید یا نتیجهٔ محلی را تا رسیدن پاسخ سرور نگه دارید؛ تست کنترلر با `settingsMap.learning.aiAnalysis` قدیمی و `requestAnalysis` محلی. |
| **U34-15** | اصلاح | کم (تست) | `app/src/test/java/ir/ckar/diabetesapp/domain/Test34FixesTest.kt`؛ `app/src/test/java/ir/ckar/diabetesapp/domain/Test30DismissStaleTest.kt:17-34`؛ `app/src/test/java/ir/ckar/diabetesapp/ui/FoodPickerUiTest.kt:105-107` | شکاف‌های تست تازه: (a) هیچ تستی دکمهٔ defer/Destination.RESULT یا orphan draft (U34-01/02) را نمی‌گیرد؛ (b) `effectiveBasalToday` فقط گام=۱ تست شده؛ (c) گزارش خالی/انتساب قند (U34-03/04) تست ندارد؛ (d) متن‌های جریان به‌روزرسانی/PIN تست ندارند؛ (e) تست تاتولوژی `Test30DismissStaleTest.deletedGlucoseSupersedesAdvice` و تست کهنهٔ `FoodPickerUiTest.emptyStatesExplainThemselves` («…از دسته‌ها انتخاب کن.» در برابر UI «…«پاک کن» را بزن…») هنوز باز‌اند (U33-17/18). | تست‌های نام‌برده اضافه شوند؛ `Test30` با کنترلر واقعی بازنویسی و `FoodPickerUiTest:106` با متن تازه هم‌راستا شود. |
| **D34-06** | حذف | کم | `platform/AlarmFollowUp.kt:180`؛ `domain/DoctorTitration.kt:208, 256`؛ `ui/screens/LogReportScreens.kt:216-219` | کد/فیلد مردهٔ تازه: `NON_URGENT_PRE_FIRE_SYNC_TIMEOUT_MS` (بی‌ارجاع بعد از حذف تایم‌اوت)، `EffectiveBasal.lowAtMs` (فقط set می‌شود، هیچ مصرفی ندارد)، و شاخهٔ `summaryLinesFa` در `ReportScreen` که چون `doctorLinesFa` هرگز خالی نیست هرگز اجرا نمی‌شود (به U34-03 وصل است). | grep صفر یا حذف شاخهٔ مرده پس از رفع U34-03؛ کامپایل بدون هشدار unused. |

**حذف‌های قبلی (وضعیت):** D33-01..05 (که به D34-01..05 ادامه می‌یابند) **همه باز**: `ui/components/JalaliPickers.kt:43` (`JalaliDatePickerDialog` هنوز فقط تست/تعریف)، `res/values/strings.xml:6-11` (`shortcut_*`)، `res/drawable/ic_calendar.xml`، فیلدهای مردهٔ `ui/UiModels.kt` (`pinChecking`/`saving`/`draftFa`/`activeInsulinUnits`)، `platform/NextStepWidget.kt:88`/`WidgetState.kt:31` (`updatedFa` هنوز نمایش داده نمی‌شود).

---

### وضعیت همهٔ ردیف‌های U33 (test33 → test34)

راهنما: ✅ رفع کامل · ◐ نیمه/با نقص تازه · ⬜ باز.

| شناسه | وضعیت | شاهد در test34 |
|---|---|---|
| U33-01 فونت‌های Vazirmatn (بیلد) | ⬜ **بحرانی** | `ui/theme/Theme.kt:123-127`، `platform/ReportExporter.kt:106,109`؛ `find` هیچ `*.ttf/*.otf` و `res/font/` ندارد؛ `app/src/main/res/` = drawable, layout, mipmap-anydpi-v26, values, values-night, xml. `app/build.gradle.kts` فقط version 64/test34. |
| U33-02 کلید مشترک `rememberSaveable("page")` | ✅ | `ui/components/Common.kt:83-91, 132-134` (`scrollKey: String? = null` + `LocalPageScrollKey`)؛ `ui/DiabetesApp.kt:367-377` (`ProvidePageScrollKey("page-"+destination.name+mealStep)`)؛ `MealScreens.kt:96` هنوز `scrollKey="meal-food"`. |
| U33-03 صف `updateSettings` بدون PIN پیام/رسید | ✅ | `integration/AppController.kt:5320-5342` (بدون enqueue، متن «به سرور نرسید…»)، `:5395-5408` (رسید فقط محلی/با مدیر)؛ `Test29ControllerTest:205-222` به‌روز شد. |
| U33-04 ردیف pending و آلارم «زدی؟» | ✅ (با عارضهٔ U34-02) | `AppController.kt:1997-2036` (`savePendingDraft`/`deletePendingDraft`), `:3158-3170` (`decideMeal`), `:3332-3365` (`confirmPendingInternal`), `Alarms.kt:741-754`؛ تست‌ها: `IntegrationTest:268-271, 513-520, 536-539`، `Test29ControllerTest:136-144, 324-336`. |
| U33-05 جدول پزشک `finalUnits` برای «نزدم» | ✅ | `domain/DoctorReport.kt:69-72, 118, 122-125, 224-225`؛ `Test34FixesTest:20-46`. |
| U33-06 بستن اصلاحی ادغام پیش از تأیید | ◐ | `decideMeal` دیگر `closeMergedCorrectionRows` ندارد (`AppController.kt:2907-2914`) و در `confirmPendingInternal:3433-3446`/`saveNoInsulin:3472, 3512` بسته می‌شود؛ ولی دکمهٔ «غذا می‌خواهد بخورد» (`mergeCorrectionWithFood:3261`) **همان‌جا** ردیف اصلاحی را `not_injected` با یادداشت «با غذای بعدی یکجا حساب شد» می‌کند پیش از آنکه غذایی ثبت شود؛ اگر مادر بعد پشیمان شود ردیف «حساب شد» می‌ماند (فقط `mergedCorrectionGlucose` ۳ ساعته در حافظه می‌ماند). |
| U33-07 جداکنندهٔ شماره‌های راهنما | ✅ | `ui/screens/GuidesScreen.kt:26-28, 58-68`؛ `ui/screens/ManagerScreens.kt:205-218` (هر دو راهنمای ویجت/ساعت)؛ grep `کن.۲.`/`بگذار.۴.` صفر (بازبینی متنی). |
| U33-08 «یادآوری محمد» | ✅ | `platform/AlarmNotifications.kt:75, 162` «یادآوری قند»؛ grep «محمد» در `app/src/main` صفر. |
| U33-09 تایم‌اوت ۳ثانیه‌ای بی‌اثر | ✅ | `platform/Receivers.kt:68-96` (بدون `withTimeoutOrNull`/`syncBlocking`؛ `refreshAlarmsBlocking` محلی + `fire(stillWanted)`). |
| U33-10 وعدهٔ پاک‌شدن سرور بدون صف | ✅ | `AppController.kt:5677` متن صریح «ولی روی سرور هنوز پاک نشده است… دوباره قطع رضایت را بزند». |
| U33-11 ده‌ها کارت گزارش | ✅ (با U34-03) | `LogReportScreens.kt:193-216` سه کارت؛ `AppController.kt:1609-1633`. |
| U33-12 انتساب قند بعد از وعده | ✅ (با U34-04) | `DoctorReport.kt:73-101` (`nextMealAt`, ۹۰–۱۸۰دقیقه, اولویت «دو ساعت بعد» + fallback ۰..۹۰ قبل)؛ `Test34FixesTest:47-66`. |
| U33-13 پرانتز ناقص منبع روتین | ✅ | `domain/RoutineLearning.kt:69`. |
| U33-14 پیام خودی به «همه» | ◐ | `domain/FamilyMessage.kt:141-147` (شرط `targetRole == deviceRole`)؛ `AppController.kt:5237-5240, 5358-5361`؛ `Test34FixesTest:110-120`. باقی‌مانده: در صفحهٔ ارسال گیرندهٔ هم‌نقشِ همین گوشی با برچسب «(همین گوشی)» علامت/غیرفعال نمی‌شود (`ui/screens/FamilyMessagesScreen.kt:118-136`). |
| U33-15 `pinIsNew` در مسیر MANAGER_PIN | ✅ | `AppController.kt:1881-1891` (`navigate`)، `:3694-3701` (`entryEditGate`)، `:3718-3726` (حذف ثبت تزریق‌شده). |
| U33-16 کانال اعلان توصیه | ✅ | `AlarmNotifications.kt:136-147`؛ `AndroidPorts.kt:556-562`؛ `AppController.kt:2432-2440, 2487-2500, 3628-3635`؛ تست واحد تازه ندارد. |
| U33-17 تست کهنهٔ `FoodPickerUiTest` | ⬜ | `ui/screens/MealScreens.kt:215` متن «خوراکی پیدا نشد. «پاک کن» را بزن یا اسمش را ساده‌تر بنویس.»؛ تست `ui/FoodPickerUiTest.kt:105-107` هنوز «…از دسته‌ها انتخاب کن.» را می‌خواهد → در `run-screenshot-tests.sh` شکست. |
| U33-18 تست تاتولوژی `Test30` | ⬜ | `domain/Test30DismissStaleTest.kt:17-34` بدون تغییر؛ هیچ کد production صدا نمی‌زند. |
| U33-19 همگام‌سازی quiet/تک‌پرواز | ◐ (بدتر از نظر بار) | `AppController.kt:4742-4760` (`syncMutex`, `tryLock` برای quiet)، `:4766-4795` (یک pull)، `:4857-4871` (quiet پیام/خطا نمی‌نویسد)، `:5173-5186`؛ ولی `MainActivity.kt:94-99` فاصله ۱۲۰→**۱۵**ثانیه و pull کامل+`refreshAll` هر بار؛ `MainActivity.kt:196-213` بدون `NET_CAPABILITY_VALIDATED`/`onCapabilitiesChanged`؛ U34-09. |
| U33-20 ساعت دستی RESULT | ◐ (U34-01) | `AppController.kt:2662-2676` فقط `MEAL/RESULT` (با `lastMealDecisionInput:2902`)؛ `Destination.RESULT` بازمحاسبه ندارد؛ `EntryTimeSelector.kt:73-84` هنوز `System.currentTimeMillis()`؛ `lastMealDecisionInput` در process death از دست می‌رود. |
| U33-21 Snackbar روی نوار چسبان | ⬜ | `ui/DiabetesApp.kt:233-260`، `HomeScreen.kt`/`MealScreens.kt` بدون تغییر؛ `showInlineNoticeOnScreen` همان سه صفحه. |
| U33-22 صفحهٔ تحلیل (`requestAnalysis` و گیت `aiEnabled`) | ✅ | `ManagerScreens.kt:678-682` (`enabled = !busy && aiEnabled`)؛ `AppController.kt:5426-5433, 5435-5441` (حفظ state/خطای روشن)، `:1091` (`== true`)، `:1109-1130` (suggestions/learning fields)؛ `IntegrationTest:442-443`، `Phase3Test:306`. |
| U33-23 ویرایشگرهای مدیر | ⬜ | `ManagerSubScreens.kt:42-345` بدون تغییر؛ `saveEmergencyCard` (`AppController.kt:4306`) اعتبارسنجی تلفن ندارد؛ خطای ذخیره جای خود. |
| U33-24 نشان ردیف متعارض | ◐ | `AppController.kt:746-752` فقط تعداد را به `syncConflictFa` اضافه می‌کند؛ `LogEntryUi`/دفتر هنوز `conflictFa`/نشان ندارند (`grep conflictFa` خالی). |
| U33-25 چیپ وضعیت قند/کنتراست | ⬜ | `HomeScreen.kt:317-330` همان آستانه‌های هاردکد (`<70/<80/≤150/≤250`) و رنگ `high` برای «پایین»؛ `Theme.kt:101-106` بدون تغییر. |
| U33-26 بازگشت از آموزش | ⬜ | `AppController.kt:1962-1965` و `openLesson:5783-5787` بدون `lessonReturn`. |
| U33-27 صفحهٔ پیام خانواده | ⬜ | `FamilyMessagesScreen.kt:62-80` (خالی حالت ندارد؛ `draft = ""` پیش از نتیجه `:79-80`)؛ `ackFamilyMessage` (`AppController.kt:5351-5405`) حالا بی‌صدا محلی است. |
| U33-28 سیاست ویرایش/حذف | ◐ | `AppController.kt:3880-3886` (note/pending با خطا رد می‌شوند)، `:3918-3930` (hypo با `finalGlucose`+readings درست شد)، ولی `logUiEntries:1561` هنوز `editable = e.deletedAtIso == null` → دکمهٔ «اصلاح» برای note/pending هست و همیشه خطا می‌دهد؛ `deleteEntryFromLog:3705-3808` حذف امن تازه دارد. |
| U33-29 گارد draft غذا/فرم خوراکی | ⬜ | `AppController.kt:2755-2769` شرط هنوز `destination == MEAL`؛ `MealScreens.kt:184-189, 262-345` بدون تغییر. |
| U33-30 بستهٔ U31..U35 | ◐ | دکمه‌های بازهٔ گزارش ✓/`selected` (`LogReportScreens.kt:171-192`) ✅؛ ولی «اندازه یا رنگ…» (`ManagerScreens.kt:208`)، متن بکاپ (`:858`)، تکرار `KETONE_NO_STRIP_DETAIL_FA` (`GlucoseScreen.kt:110,121`؛ `MealScreens.kt:617`)، دلیل اجباری برای عدد واقعی برابر (`MealScreens.kt:690-693`؛ `MealScreens.kt:624-627`) بازند. |
| U33-31 `ToggleRow`/IME | ⬜ | `ManagerSubScreens.kt:391-417` همان `Switch`-only؛ `DiabetesApp.kt:310` `if (showTabs && !imeVisible)`؛ `BottomBarInsetsTest` بدون insets تزریقی؛ `LearningSwitchRow` تازه هم همان الگو (U34-11). |
| U33-32 ورودی‌ها/autoFocus/پاک‌شدن خطا | ⬜ | `GlucoseScreen.kt:81` `autoFocus=true`؛ ورودی‌ها `remember` (`GlucoseScreen.kt:50-51`، `MealScreens.kt:76-89`)؛ خطا با تایپ پاک نمی‌شود. |
| U33-33 `writeDoctorPdf`/commit/`failedReasonFa` | ⬜ | `MainActivity.kt:238-245` `ReportExporter.writeDoctorPdf` هنوز بیرون `runCatching`؛ `AlarmScheduler.kt:328` `commit()`؛ `AppController.kt:1505` هنوز `failedReasonFa` خام. |
| U33-34 ویجت/پیکر/`searchFood` | ⬜ | `WidgetConfigActivity.kt:47,89` بدون دکمهٔ انصراف؛ `NextStepWidget.kt:179-186` رنگ متن urgent عوض نمی‌شود؛ `AppController.kt:3522` `askDone` بدون تأیید؛ `AppController.kt:2788-2795` `searchFood` هنوز `refreshAll`. |

**جمع U33:** ✅ ۱۴ · ◐ ۷ · ⬜ ۱۳ (۳۴ ردیف)؛ D33-01..05 همه ⬜.

---

### جزئیات هر یافتهٔ تازه

#### U34-01 — دکمهٔ «ده دقیقه دیگر می‌زنم» و ساعت دستی در مسیر اصلاحی صفحهٔ قند مرده‌اند (بالا)
**شاهد:** `saveGlucoseInternal` برای اصلاحی خودکار (مستقل یا دو ساعت بعد) `destination = Destination.RESULT` می‌گذارد (`integration/AppController.kt:2414, 2423`) و `savePendingDraft(correctionPayload, nowMs)` پیش‌نویس را می‌سازد (`:2395-2399`). در `ui/DiabetesApp.kt:432-446`، شاخهٔ `Destination.RESULT -> DoseResultScreen(...)` بعد از `onManualTimeChanged` تمام می‌شود و **`onDefer` را پاس نمی‌دهد**؛ در `ui/screens/MealScreens.kt:505-506` مقدار پیش‌فرض `onDefer: () -> Unit = {}` است و دکمهٔ `:534-543` رندر می‌شود و بی‌اثر می‌ماند. در مقابل، شاخهٔ `MEAL/RESULT` (`DiabetesApp.kt:423-430`) و `CONFIRM_PENDING` (`:456-458`) `onDefer = callbacks.deferPendingInsulin` دارند.
همچنین `setMealManualTime` (`AppController.kt:2662-2676`) فقط برای `destination == MEAL && mealStep == RESULT` بازمحاسبه می‌کند؛ در `Destination.RESULT` انتخابگر «ساعت واقعی تزریق» (`MealScreens.kt:611-620`) ظاهر می‌شود اما فقط `refreshAll` می‌زند (بدون بازمحاسبهٔ دوز/گیت شب ۲۲:۳۰–۰۴:۵۹ که تازه اضافه شده).
**چه می‌بیند:** مادر قند بالا ۳۱۶ می‌زند → کارت «۲ واحد بزن» → «ده دقیقه دیگر می‌زنم» را می‌زند → هیچ اتفاقی نمی‌افتد (نه پیام، نه یادآوری، نه برگشت خانه). اگر «ساعت واقعی» را عوض کند، چیپ عوض می‌شود ولی دوز/گیت تغییر نمی‌کند.
**اصلاح:** پاس‌دادن `onDefer = callbacks.deferPendingInsulin` در شاخهٔ `Destination.RESULT` (deferPendingInsulin با `decisionEntryId` که `savePendingDraft` ست کرده کار می‌کند) و یا تعمیم `setMealManualTime`/ذخیرهٔ ورودی تصمیم برای این مسیر؛ در صورت انتخاب گزینهٔ دوم، تصمیم اصلاحی را با زمان دستی از همان `correctionPayload` بازمحاسبه کنید.
**معیار پذیرش:** تست کنترلر `saveGlucose("316")` (شب/روز) → `destination==RESULT` → `deferPendingInsulin()` → `pendingRemindAtMs≈now+10m`، `home.pendingConfirmFa != null`؛ تست Compose: دکمه در `Destination.RESULT` با کلیک callback را صدا بزند.

#### U34-02 — پیش‌نویس‌های orphan و قفل‌شدن گیت pendingInsulin (بالا)
**شاهد:** `back()` در `MEAL/RESULT` (`AppController.kt:1942-1950`) `decisionEntryId = null; pendingMealEntryId = null; pendingPayload = null` و به `MealStep.FOOD` برمی‌گردد؛ پیش‌نویس `pending/LOCAL_ONLY/unconfirmedDraft` باقی می‌ماند (طبق `Test29ControllerTest:324-336`). اگر مادر دوباره «ادامه» بزند و غذا/قند را تأیید کند، `decideMeal` → `savePendingDraft` (`:1997-2026`) `existing` را فقط با `decisionEntryId` پیدا می‌کند که `null` است → **ردیف تازه** با `idGen()` جدید می‌سازد و ردیف قبلی orphan می‌شود. `deferPendingInsulin` (`:1407-1409`) هم همان دو شناسه را صفر می‌کند؛ وعدهٔ تازه پس از defer همان رفتار را دارد.
سپس `pendingInsulin` (`:2964-2976`) هر `meal/pending` دیگری جز `decisionEntryId`/`mergedEntryIdAtStart` را true می‌کند؛ orphan بعدی همیشه true است → `DoseEngine.kt:205-208` هشدار «یک انسولین ثبت شده ولی هنوز معلوم نیست زده شده یا نه» می‌دهد و `SnackRule.kt:333-339` میان‌وعده را ASK می‌کند. `pendingEntry()` (`:1276-1281`) فقط اولی را برمی‌گرداند؛ orphan در دفتر «تأیید نشده» می‌ماند و در `DoctorReport` هم ردیف می‌سازد (U34-05). حذف دستی از دفتر ممکن است ولی نیاز به پیدا کردن دارد.
**اصلاح:** در `back()`/defer شناسهٔ پیش‌نویس را برای یادآوری نگه دارید (یا `savePendingDraft` را طوری کنید که آخرین `unconfirmedDraft` بی‌پاسخ را بازیافت کند) و در `decideMeal` پیش از ساخت پیش‌نویس تازه، هر پیش‌نویس کهنهٔ `unconfirmedDraft` را حذف/انتقال دهد؛ مهم‌تر: `pendingInsulin` را فقط به **جدیدترین** پیش‌نویس بی‌پاسخ (یا به پیش‌نویس‌های همان روز/بازهٔ معتبر) محدود کنید، نه هر ردیف ته‌مانده.
**معیار پذیرش:** تست Integration: (۱) meal→RESULT(Inject)→`back()`→تغییر غذا→continue→Inject → `store.rows.count { status=="pending" } == 1` و محاسبهٔ دوز دوم `pendingInsulin=false` (یا شفاف)؛ (۲) defer→`startMeal`→…→Inject → یک ردیف pending جدید و ردیف قبلی یا پاسخ داده شده یا رسماً معلق با یک آلارم؛ نبود انباشت پس از ۳ بار تکرار.

#### U34-03 — گزارش خالی هرگز خالی نشان داده نمی‌شود + سرخط تکراری (متوسط)
**شاهد:** `domain/DoctorReport.kt:184` `if (rows.isEmpty()) return listOf("جدول پزشک: در این بازه ثبتی نیست.")` و `:235` `if (rows.isEmpty()) return listOf("گزارش غذا: در این بازه غذایی ثبت نشده.")`. بنابراین در `AppController.reportUiState` (`:1609-1633`) شرط `stats.isEmpty() && doctor.isEmpty() && food.isEmpty()` همیشه false است → `emptyFa` هرگز ست نمی‌شود. `LogReportScreens.kt:194-196` صرفاً چون `emptyFa == null` است بخش‌ها را نشان می‌دهد؛ بازهٔ بی‌داده دو کارت «ثبتی نیست» دارد. در حالت داده، `doctorLinesFa[0]` = «جدول قند و انسولین (جدول پزشک)» داخل کارتی با عنوان «جدول پزشک» و `foodLinesFa[0]` = «گزارش غذا (جدا از جدول پزشک)» داخل «گزارش غذا» تکرار می‌شود. `summaryLinesFa` نیز فقط در شاخهٔ دست‌نیافتنی `:216-219` استفاده می‌شود (D34-06).
**اصلاح و معیار:** در `reportUiState` از وجود واقعی ردیف‌ها (`doctorTableRows`/`foodReportRows`/`reportStatsLines`) استفاده کنید؛ placeholder را فقط وقتی آن بخش نمایش داده می‌شود یا اصلاً تولید نکنید؛ سرخط را از لیست‌ها حذف کنید. تست: بازهٔ خالی → فقط `emptyFa`؛ بازهٔ فقط غذا → کارت غذا بدون «جدول پزشک»؛ snapshot ۱۴روزه ≤۳ کارت و بدون تکرار عنوان.

#### U34-04 — کاندیدهای «قند بعد/قبل» در جدول پزشک (متوسط)
**شاهد:** `DoctorReport.kt:89-107`:
```
val nextMealAt = dayLogs.filter { it.kind == MEAL && !it.isPostMealCorrection &&
    it.status in setOf("injected","no_insulin","not_injected") && it.occurredAtMs > mealAt }...
val candidates = dayLogs.filter { it.glucose != null && !it.isContextOnly &&
    it.occurredAtMs > mealAt && it.occurredAtMs < nextMealAt &&
    it.occurredAtMs - mealAt in 90*60_000L..180*60_000L }
```
`kind` فیلتر نشده؛ یک وعدهٔ `pending` (پیش‌نویس) یا وعدهٔ `no_insulin` که قند پیش‌وعده دارد و در `nextMealAt` نیست (pending) می‌تواند به‌عنوان «قند دو ساعت بعد» وعدهٔ قبلی گزارش شود (قند پیش‌وعدهٔ وعدهٔ بعدی به دکتر به‌عنوان قند بعد از وعدهٔ قبلی!). همچنین `glucoseBefore:78-87` fallback `0..90min` قبل را بدون فیلتر label/kind برمی‌دارد.
**اصلاح و معیار:** `it.kind == EntryKind.GLUCOSE` در کاندیدها (و پیش‌نویس pending در جدول نباشد، U34-05)؛ در `glucoseBefore` فقط `kind==GLUCOSE` با برچسب‌های قبل‌وعده/ناشتا یا `meal.glucose` خود وعده. تست: `Test34FixesTest` را با وعدهٔ `no_insulin` ۱۵:۰۰ قند ۹۰ و `pending` ۱۵:۰۰ گسترش دهید → ستون بعد ناهار نه؛ قند ۱۶:۰۰ برچسب «دو ساعت بعد میان‌وعده» ستون قبل شام نه.

#### U34-05 — ردیف pending در جدول پزشک (کم)
`doctorTableRows` `usable` فقط `deletedAtMs == null && trusted && in range` است (`DoctorReport.kt:57-61`)؛ پیش‌نویس `LOCAL_ONLY` trusted است (`EntryCodec.kt:53` + `Models.kt` trusted). روزی که فقط پیش‌نویس دارد ردیف با ستون‌های خالی می‌سازد و در PDF «—» چاپ می‌شود. پیشنهاد: `status != "pending"` یا یادداشت «تأییدنشده». تست: `Test34FixesTest:20-46` یک ردیف `pending` دارد و درست است چون با not_injected/injected هم‌روز است؛ تست جدا برای روز فقط‌pending اضافه شود.

#### U34-06/U34-07/U34-08 — جریان به‌روزرسانی داخل‌برنامه (متوسط ×۳)
**چه چیزی خوب است (تأیید ایستا):** `AndroidPorts.kt:396-520`: `appVersionCode()` (API 28+ longVersionCode)، اجباری HTTPS (`:413-416`)، `connectTimeout=15s/readTimeout=60s`، سقف ۶۰MB، SHA-256 روی جریان، `getPackageArchiveInfo` + تطابق packageName/versionCode/نصب فقط نسخهٔ بالاتر (`:466-476`)، مقایسهٔ گواهی امضا با برنامهٔ نصب‌شده (`:482-495`)، بررسی `canRequestPackageInstalls` و بازکردن `ACTION_MANAGE_UNKNOWN_APP_SOURCES` (`:497-506`)، `FileProvider` با authority `${applicationId}.fileprovider` (Manifest:76-85) و `cache-path updates` (file_paths.xml:4)، `ACTION_VIEW` + `FLAG_GRANT_READ_URI_PERMISSION` (`:507-521`). Manifest `REQUEST_INSTALL_PACKAGES` اضافه شد (Manifest:13). امنیت این زنجیره خوب است.
**نقص‌ها:**
1. ریدایرکت: `instanceFollowRedirects = false` (`:421`) و فقط `200..299` (`:426`). اگر `apkUrl` روی GitHub Release/سرور واسط ریدایرکت بدهد، همیشه «فایل به‌روزرسانی از سرور نیامد.» (U34-08). پیشنهاد: دنبال‌کردن ریدایرکت‌های https فقط، با سقف ۳ پرش و بازبینی اسکیم هر پرش.
2. `installAppUpdate` (`AppController.kt:1376-1392`): نبود هر یک از `apkUrl/sha256/versionCode` → `return` بی‌صدا؛ کارت `updateAvailableFa` بر اساس `settingsMap.appUpdate.versionCode` ساخته می‌شود و می‌تواند بدون این فیلدها باشد → دکمهٔ مرده (U34-06a).
3. پیام‌ها: `:1384` «فایل نسخه تازه دارد گرفته و بررسی می‌شود…» (غلط دستوری)؛ `AndroidPorts.kt:505` «دکمه به‌روزرسانی» (دکمه اسمش «گرفتن و نصب نسخه تازه» است، `HomeScreen.kt:113`)؛ نه پیشرفت درصدی، نه وضعیت پایدار بعد از auto-dismiss Snackbar (~۱۰ثانیه)، نه ادامه پس از برگشت از Settings؛ `catch (Throwable)` (`:515-517`) همهٔ خطاها را «اینترنت را بررسی کن» می‌کند (U34-06b-e).
4. `match`: `conn.disconnect()` نیست و `update.apk` بعد از موفقیت پاک نمی‌شود (`:417, 507-521`) (U34-06d).
5. قفل: کل تابع داخل `launchBusy` است (`:1381`) و `withBusy` تا پایان دانلود `busyMutex` را نگه می‌دارد (`:289-311`)؛ در این مدت `injected()`/`saveGlucose()`/`saveNoInsulin()` و بقیه (همه `launchBusy`) در صف می‌مانند. دکمهٔ خانه `state.busy` را نگاه نمی‌کند و `launchBusy` «صف می‌کند نه حذف» → دو ضربه = دو دانلود کامل پشت هم (U34-07).
6. `getPackageArchiveInfo` + `GET_SIGNING_CERTIFICATES` روی API 28+: تصور می‌شود `signingInfo` برای APK آرشیو پر شود؛ در برخی نسخه‌ها/ROMها ممکن است `certs(archive)` خالی برگردد و همیشه «امضای فایل… یکی نیست» بدهد — **نیازمند تأیید روی دستگاه**. در صورت خالی‌بودن، fallback `GET_SIGNATURES` یا `PackageInstaller`-محور لازم است.
7. `REQUEST_INSTALL_PACKAGES` در توزیع خارج از Play مشکلی نیست؛ در Play Store سیاست «Install unknown apps» آن را رد می‌کند — مسیر توزیع GitHub/سرور باید مستند شود.
**تست‌های پیشنهادی:** جداسازی منطق «اعتبارسنجی آرشیو/امضا» در یک تابع خالص/تزریق‌شده که با Robolectric/واحد تست شود؛ تست وضعیت UI (busy/غیرفعال‌شدن دکمه)؛ تست ریدایرکت با سرور محلی؛ تست `updateAvailableFa` با `appUpdate` ناقص.

#### U34-09 — polling ۱۵ثانیه‌ای با pull کامل + refreshAll (متوسط)
**شاهد:** `MainActivity.kt:94-99`:
```
while (true) { delay(15_000L); viewModel.controller.refreshFromServerQuietly() }
```
در test33 این عدد ۱۲۰ثانیه بود. `refreshFromServerQuietly` (`:5173-5186`) هر بار `syncNowInternal(pull = true, quiet = true)` می‌زند: `syncNowLocked` (`:4756-4885`) `sync.flush()` و `pullServerState()` (همهٔ صفحات entries + settings) و سپس `entries = store.allEntries()`، `refreshAll()` که `platformAlarms` + `scheduleAlarms` (`:651`, `AlarmScheduler.kt:328` با `commit()` همگام) + `updateWidget` (`:972`) را هر بار اجرا می‌کند. `quiet` فقط پیام/خطای `pairing` را ساکت می‌کند، نه بار شبکه/دیسک/باتری. `MainActivity.updateCurrentNetworkState` (`:196-203`) هنوز فقط `NET_CAPABILITY_INTERNET` است و `NetworkCallback` (`:210-219`) `onCapabilitiesChanged` ندارد (باقی‌ماندهٔ U33-19).
**چه می‌بیند:** روی گوشی مادر (و گوشی‌های دیگر خانواده)، هر ۱۵ثانیه که اپ باز است درخواست‌های pull و نوشتن SharedPreferences/ویجت انجام می‌شود؛ باتری، مصرف داده و پاسخ‌گویی پایین‌تر می‌شود؛ در حالت قطعی/بدشبکه هر ۱۵ثانیه یک تلاش با تایم‌اوت تا ۳۰ثانیه‌ای می‌شود.
**اصلاح:** polling idle را ≥۶۰–۱۲۰ثانیه یا با backoff کنید؛ مسیر سبک «فقط settingsUpdatedAt/version» یا long-poll/ETag اضافه کنید و فقط با تغییر داده `refreshAll` را صدا بزنید؛ `NET_CAPABILITY_VALIDATED` و `onCapabilitiesChanged`؛ در `syncNowLocked` اگر چیزی تغییر نکرد `scheduleAlarms`/widget را Skip کنید. `quietSyncInFlight` + `tryLock` خوب است؛ حفظ شود.
**معیار:** تست شمارنده FakeSync/Platform: در ۶۰ثانیه idle ≤۱ pull، `scheduleAlarms` ≤۱ بار؛ با دادهٔ عوض‌نشده `updateWidget` صدا نشود؛ با `NET_CAPABILITY_INTERNET` بدون `VALIDATED` شبکه آفلاین فرض شود.

#### U34-10 — «یک واحد کمتر» هاردکد و هم‌پوشانی کاهش امروز با «اعمال» پیشنهاد (متوسط)
**شاهد:** `DoctorTitration.kt:286-297` («…پایه امروز یک واحد کمتر است…») و `AppController.basalDetailText:2618-2629` («پایه امروز یک واحد کمتر از … واحد است») در حالی که `effectiveBasalToday:253` مقدار را از `rule.basalStepUnits` کم می‌کند (`DoctorTitrationSettings.basalStepUnits` قابل تغییر است، `SettingsCodec.kt:75`). اگر گام ۰٫۵/۱٫۵/۲ باشد متن با عدد نمایش‌داده‌شده (`eff.units`) نمی‌خواند.
همچنین کارت خانه `titrationFa` پیشنهاد «کاهش انسولین پایه» را نشان می‌دهد که دکمهٔ «اعمال» آن `applyTitration` → `saveDoctorOrder` (`AppController.kt:4462-4484`) مقدار پایه را **دائمی** کم می‌کند؛ در حالی که همان کاهش امروز قبلاً خودکار روی صفحه/ثبت اعمال شده. متن پیشنهاد می‌گوید «برنامه همین مقدار کمتر را نشان می‌دهد و ثبت می‌کند» ولی از مدیر نمی‌خواهد که آیا باید پایه فردا هم کم شود؛ این با قاعدهٔ «همان روز −۱ و روز بعد برگردد» (`basalReturnFa:803-820`) ناهم‌خوان است. (بخش محاسبات/هوشمندی را هم تیم مرور ببیند.)
**اصلاح/معیار:** متن‌ها با `faNum(rule.basalStepUnits)`؛ تصمیم مدیر برای «فقط امروز» یا «از فردا هم کم» صریح شود؛ تست `basalStepUnits=0.5` و تست عدم اعمال دوباره روی روز بعد.

#### U34-11 — سوییچ‌های یادگیری و دکمه‌های پیشنهاد تحلیل (متوسط)
`LearningSwitchRow` (`ManagerScreens.kt:604-628`): `Row` بدون `toggleable`، `Switch` با `contentDescription = labelFa` در حالی که `Text(labelFa)` کنارش هست → TalkBack دو بار («یادگیری روشن است» + «یادگیری روشن است، سوییچ»). مثل U33-31 فقط خود Switch قابل ضربه است (هدف لمسی کوچک برای مادر). پیشنهاد: `Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(value=checked, enabled=enabled, role=Role.Switch, onValueChange=onChange).padding(...)` روی Row و حذف `contentDescription` از Switch.
دکمه‌های `ManagerScreens.kt:770-795` (پیشنهاد تحلیل): `SecondaryButton(...) { onSuggestionDecision(id, true/false) }` بدون `enabled = !state.busy` و بدون بازخورد busy؛ هر دو دکمه روی وضعیت `pending` هم کلیک‌پذیر می‌مانند (یک بار که ثبت شد، `refreshAll` وضعیت را عوض می‌کند؛ ولی در فاصلهٔ نوشتن، دوبار کلیک هر دو `persistManagerSettingsMap` را صف می‌کند). پیشنهاد: `enabled = !busy && status=="pending"`، برچسب busy، و در صورت خطا/موفقیت از `analysis.messageFa/errorFa` استفاده شود (موجود است).
`UiModels.kt:292` `learningEnabled: Boolean = true` پیش‌فرض نادرست برای state اولیه/preview؛ null یا `false` و از settings پر شود.
`setLearningSetting` (`AppController.kt:5544-5598`) `doctorConfirmed` را مستقل قابل تغییر می‌دهد و `applyToDose` را با `!enabled` صفر می‌کند — منطق درست است، ولی هیچ‌کدام تست ندارند (U34-15).

#### U34-12 — چیدمان سه‌دکمه‌ای RESULT در عرض کم (متوسط)
`MealScreens.kt:525-545`: `Row` با `BigButton("زدم", weight 1.4)` + `SecondaryButton("نزدم", weight 1)` + `SecondaryButton("ده دقیقه دیگر می‌زنم", icon 22dp, weight 1.2)` و `spacedBy(8.dp)`. `BigButton`/`SecondaryButton` (`Common.kt:304-340`) پدینگ پیش‌فرض Material (۲۴dp افقی) و بدون `maxLines` دارند؛ در عرض محتوای ۳۲۸dp (۳۶۰dp منهای padding صفحه) سهم دکمهٔ سوم ~۱۰۴dp است که ~۴۸dp پدینگ و ~۳۰dp آیکون/فاصله می‌ماند → ~۲۶dp عرض متن برای ۲۱ نویسه؛ در فونت ۱٫۶ به چند خط می‌شکند و ارتفاع نوار چسبان را بزرگ می‌کند (ایستا؛ تأیید با اسکرین‌شات). پیشنهاد: دکمهٔ defer در ردیف دوم تمام‌عرض، یا برچسب کوتاه «۱۰ دقیقه دیگر» + حذف آیکون در حالت شلوغ، یا `Column` دوردیفه. تست: اسکرین‌شات `360x640 fontScale=1.6` برای RESULT Inject و ConfirmPending و بررسی ارتفاع/عدم برش.

#### U34-13 — فهرست ناهم‌خوانی‌های متنی (کم)
| محل | متن فعلی | پیشنهاد |
|---|---|---|
| `AppController.kt:1384` | «فایل نسخه تازه دارد گرفته و بررسی می‌شود…» | «فایل نسخه تازه گرفته می‌شود و بررسی می‌شود…» |
| `AndroidPorts.kt:505` | «…بعد دوباره دکمه به‌روزرسانی را بزن.» | «…بعد دوباره «گرفتن و نصب نسخه تازه» را بزن.» |
| `AppController.kt:3882` | «این ثبت عدد قابل اصلاح ندارد.» | «این ثبت قابل اصلاح نیست؛ برای وعدهٔ تأییدنشده از صفحهٔ «ثبت تزریق با زمان» استفاده کن.» |
| `AppController.kt:4664` | «…نسخه سرور برمی‌گردد.» | «…نسخهٔ سرور برگشت.» |
| `AppController.kt:531-535` | متن اعلان confirmInsulin: «بگو انسولین را زدی یا نزدی تا دفتر کامل شود.» | برای `dosePurpose != null`: «بعد از تزریق اصلاحی، ثبتش کن.» |
| `AppController.kt:977-1000` ویجت | «انسولین را زدی؟» | هم‌راستا با خانه: «هنوز تزریق نشده» / «ثبت تزریق» |
| `HomeScreen.kt:80-84` | دکمهٔ «ثبت تزریق با زمان» | یا «زدم یا نزدم؟ ثبت با زمان» تا گزینهٔ «نزدم» در صفحهٔ بعد لو نرود، یا صفحهٔ ConfirmPending را با عنوان روشن باز کنید |
| `AppController.kt:5326` | «…وقتی اینترنت برگشت، مدیر دوباره ارسالش کند.» | علت را تفکیک کنید: جفت‌نشده vs خطای سرور؛ و چون پیام در لیست «پیام‌های ارسال‌شده» هست ولی دکمهٔ «ارسال دوباره» ندارد، دکمهٔ بازفرست/نگه‌داشتن draft لازم است (`FamilyMessagesScreen.kt:79-80` draft را زود پاک می‌کند) |

#### U34-14 — نتیجهٔ محلی تحلیل با متن کهنهٔ سرور جایگزین می‌شود (کم)
`AppController.kt:1109-1121` در `refreshAll`: `resultFa = serverAnalysisText ?: st.analysis.resultFa`. اگر `settingsMap.learning.aiAnalysis` از قبل موجود باشد (سرور یا درخواست قبلی)، بعد از «درخواست تحلیل تازه» `requestAnalysis` `resultFa` محلی را ست می‌کند (`:5485-5488`) ولی همان `refreshAll` انتهای تابع (`:5489-5492` → `refreshAll` قبلی؟ در `requestAnalysis` update بعد از put؛ ولی `launchBusy` پایان → `busy=false` update؛ `refreshAll` بعدی در sync/pull) متن قدیمی سرور را برمی‌گرداند. تا وقتی `aiAnalysis` سرور به‌روز شود، مادر/مدیر متن قدیمی را می‌بیند. پیشنهاد: مقایسهٔ زمان/نسخه یا نگه‌داشتن نتیجهٔ محلی تا رسیدن `aiAnalysis` جدید (یا نمایش هر دو با زمان).

#### U34-15 — کیفیت تست (کم)
- `Test34FixesTest.kt:1-223` ده تست، همه assert روی توابع production؛ خوب: `doctorTableIgnoresMissedBasalAndNotInjected`، `doctorAfterGlucoseOnlyTwoHourWindow`، `adviceNotificationNotSweptAsStaleAlarm`، `fixedCoefficientOnlyWhenUseFixed`، `ownFamilyMessageHasNoUnreadCard`، `nightLowReducesTodayBasal`، `exactNightLow64Then89Basal22To21AndRapid240` (ارقام ۱٫۵۳ و ۲٫۰ را از فرمول می‌گیرد)، `alternatingRoutineIsVariable`.
- ملاحظات: تست `exactNightLow64Then89Basal22To21AndRapid240` بخش `calculateDose` را به موضوع پایه می‌چسباند (سرعنوان گمراه‌کننده)؛ `standaloneCorrectionBlockedAtNightUnlabelled` فقط ۲۳:۰۰ را می‌زند نه مرزهای ۲۲:۳۰ و ۰۵:۰۰؛ `alternatingRoutineIsVariable` به `RoutineStability` و پنجرهٔ زمانی وابسته است و روی تغییرات آیندهٔ وزن‌دهی می‌شکند (شکننده ولی قابل قبول؛ همان روزها را صریح بگویید).
- شکاف‌ها: هیچ تستی برای `deferPendingInsulin`/دکمهٔ مردهٔ `Destination.RESULT` (U34-01)، orphan draft/back+redecide (U34-02)، `reportUiState` خالی/بدون تکرار سرخط (U34-03)، `glucoseAfter` با وعدهٔ pending/no_insulin (U34-04)، `setLearningSetting`/`decideAnalysisSuggestion`، و رشته‌های جریان به‌روزرسانی نیست.
- `Test30DismissStaleTest.deletedGlucoseSupersedesAdvice` هنوز تاتولوژی است (U33-18) و `FoodPickerUiTest.emptyStatesExplainThemselves` هنوز متن قدیمی را می‌خواهد (U33-17).
- `tools/run-unit-tests.sh:20-29`: کشف خودکار خوب است؛ بررسی کردم ۴۷ `class *Test` در ۴۵ فایل وجود دارد: ۷ کلاس اسکرین‌شات حذف می‌شوند، ۴۰ کلاس واحد کشف می‌شوند + `DomainGoldenTestsKt` جداگانه = ۴۱ (test33: ۴۰). پوشش کم نشده؛ `Test34FixesTest` هم کشف می‌شود چون نامش `*Test.class` است. یک نکته: کلاس تازه‌ای که نامش به `Test` ختم نشود خودکار اجرا نمی‌شود (مستندش کنید). و همچنان تا فونت (U33-01) نباشد `build.sh :app:compileDebugUnitTestKotlin` شکست می‌خورد و هیچ تستی اجرا نمی‌شود.

---

### پوشش تست (به‌روز)

**آمار:** ۴۰۷ `@Test` در ۴۵ فایل (test33: ۳۹۷/۴۶ فایل — یکی از فایل‌ها ادغام/تقسیم شده، ۱۰ تست تازه در `Test34FixesTest.kt`). کلاس‌های unit در `run-unit-tests.sh` خودکار کشف می‌شوند (۴۰ کلاس + golden)؛ ۷ کلاس اسکرین‌شات/Compose با Gradle (`run-screenshot-tests.sh`).

| فایل/تغییر | تست‌ها | کیفیت |
|---|---|---|
| `domain/Test34FixesTest.kt` | ۱۰ تازه | خوب و غیرتاتولوژی؛ شکاف‌های بالا (U34-15) |
| `integration/IntegrationTest.kt` | به‌روز (draft، آنالیز) | هم‌راستا با رفتار جدید؛ `setAiAnalysisEnabled(true)` قبل `requestAnalysis` ≤؛ تست `merge` اکنون بستن اصلاحی را بعد از `injected()` می‌سنجد |
| `integration/Test29ControllerTest.kt` | به‌روز (draft/back/family message) | خوب؛ ولی مسیر orphan (back→redecide) را نمی‌پوشاند |
| `domain/DomainGoldenTests.kt` | تغییر ردیف CSV + تست‌های coefficient با وعدهٔ injected | هم‌راستا با `ReportStats.kt:587` و `DoctorTitration.mealCoefficientOf` |
| `domain/Test27RemainingFixesTest.kt` | تغییر انتظار برچسب (۱۵۰ دقیقه) | هم‌راستا با `NextStep.kt:337` |
| `Phase8MultiDeviceSyncTest.kt` | امضای `notifyAdvice` | فقط کامپایل هم‌راستا شد |
| `ui/FoodPickerUiTest.kt` | بدون تغییر | **کهنه** (U33-17) |
| `domain/Test30DismissStaleTest.kt` | بدون تغییر | **تاتولوژی** (U33-18) |
| `ScreenshotTest.kt`/`Phase2UxTest`/`Phase3Test` | بدون اسکرین‌شات تازه | هیچ اسکرین‌شاتی برای کارت به‌روزرسانی، سه‌دکمه‌ای RESULT، گزارش سه‌بخشی، سوییچ‌های یادگیری، پیشنهاد تحلیل، یا کارت «هنوز تزریق نشده» اضافه نشده؛ اسکرین‌شات‌های موجود هم به‌روز نشده‌اند (گویا تست‌ها اجرا نشده‌اند) |

**شکاف‌های تست تازه:** defer/orphan/گزارش خالی/انتساب قند/جریان به‌روزرسانی/سوییچ‌های یادگیری/متن‌های U34-13/BottomBarInsets با سه دکمه.

---

### نیازمند گوشی واقعی / تأیید نمی‌شود ایستا

- بیلد شدن (U33-01 — تقریباً قطعی شکست؛ کامپایلر این‌جا نیست).
- نصب به‌روزرسانی: `getPackageArchiveInfo` + `GET_SIGNING_CERTIFICATES` روی API 28+ (خالی‌نبودن `signingInfo` برای آرشیو)، مسیر Settings «نصب از این برنامه»، ریدایرکت URL واقعی سرور، و رفتار روی ROMهای سخت‌گیر (MIUI/HyperOS) برای `ACTION_MANAGE_UNKNOWN_APP_SOURCES` و نصب.
- `REQUEST_INSTALL_PACKAGES` و پیام‌های Play Protect «نصب ناشناس».
- polling ۱۵ثانیه‌ای: مصرف باتری/داده واقعی و رفتار Doze.
- چیدمان سه دکمه‌ای RESULT در ۳۶۰dp و fontScale ۱٫۶ (U34-12) و Snackbar روی نوار چسبان (U33-21).
- آلارم «ده دقیقه دیگر می‌زنم»: زمان‌بندی، نمایش روی صفحه‌قفل، و رفتار اندروید ۱۴+ با آلارم دقیق.
- گفت‌وگوی TalkBack روی `LearningSwitchRow`/`ToggleRow`.
- PDF جدولی (فونت/انتخاب صفحه) و صفحهٔ گزارش سه‌بخشی روی دستگاه.
- escape از process death: `lastMealDecisionInput` و `mealManualTimeHhMm` (U33-20/32) و `pendingRemindAtMs`.

**پیوست:** `scratch/s34-uiux/diff-app.diff`، `scratch/s34-uiux/diff-tools.diff`؛ گزارش قبلی: `review/s33-uiux.md`. فایل‌های اسنپ‌شات gh33/gh34 تغییر داده نشدند.
