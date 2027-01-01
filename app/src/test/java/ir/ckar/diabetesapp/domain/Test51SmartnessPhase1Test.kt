package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * test51 phase-1 smartness (proposals 1, 2, 5a). Synthetic data
 * only. Guardrails pinned here:
 *  - Home shows ONE main action; routine extras fold behind
 *    «کار دیگر»; safety items (hypo/ketone recheck, night check)
 *    are NEVER folded or hidden.
 *  - «چرا؟» is one plain Persian sentence per step.
 *  - Learning suggestions: no percent, no technical term, simple
 *    «X بار از Y بار» ratio, fixed «دوز را خودت عوض نکن».
 *  - «با دکتر مطرح شد» / «فعلاً نبینم» hide for 21 days or until a
 *    meaningful new pattern (≥3 new pattern cases).
 *  - Frequent-food chips: per meal, 21-day half-life decay,
 *    max 3, only from food actually eaten.
 * Nothing here may change dose/coefficient/basal or delay/silence
 * a safety alarm — these are presentation/learning-text rules.
 */
class Test51SmartnessPhase1Test {
    private fun t(wall: String): Long = tehranWallToMs(wall)!!

    private fun glucose(
        id: String, wall: String, value: Double, label: String = "",
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = value,
        label = label,
    )

    private fun meal(
        id: String, wall: String, key: MealKey = MealKey.LUNCH,
        status: String = "injected", glucose: Double? = 150.0,
        items: List<EntryItem> = emptyList(),
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.MEAL,
        status = status, occurredAtMs = t(wall), meal = key,
        glucose = glucose, foodUnits = 3.0,
        actualUnits = 6.0, finalUnits = 6.0, items = items,
        coefficient = DoctorDefaults.COEFFICIENT,
    )

    private fun basal(wall: String) = LogEntry(
        id = "basal-$wall", clientMutationId = "basal-$wall",
        kind = EntryKind.BASAL, status = "done",
        occurredAtMs = t(wall), basalUnits = 22.0,
    )

    private fun step(
        now: String,
        entries: List<LogEntry>,
        nextAlarms: List<TimedAlarm> = emptyList(),
        basalTime: String = "11:00",
        bedtimeTime: String = "23:30",
    ) = decideNextStep(
        NextStepInput(
            nowMs = t(now), entries = entries, basalTime = basalTime,
            bedtimeTime = bedtimeTime, twoHourMinutes = 120,
            nightCheckEnabled = true, nextAlarms = nextAlarms,
        ),
    )

    /* ---------- 1) one main action + folded routine ---------- */

    @Test fun twoHourPrimaryBasalFoldedWithWhy() {
        // Lunch 12:30 injected, basal (11:00) not logged, now 14:35:
        // both due. One main action (two-hour check); basal folds.
        val decision = step(
            "2027-01-10T14:35",
            listOf(meal("lunch", "2027-01-10T12:30")),
        )
        assertEquals(
            listOf(DueKind.TWO_HOUR, DueKind.BASAL), decision.due,
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.TWO_HOUR, plan.primary?.kind)
        // test53: basal is safety too — never folded.
        assertEquals(
            listOf(DueKind.BASAL), plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.folded.isEmpty())
        // test67: «چرا؟» answers WHY in plain words, never the clock.
        assertEquals(WHY_TWO_HOUR_FA, plan.primary!!.whyFa)
        assertEquals(WHY_BASAL_FA, plan.safetyExtras.single().whyFa)
        assertTrue(plan.primary.safety)
        assertTrue(plan.safetyExtras.single().safety)
    }

    @Test fun singleDueHasNoExtras() {
        val decision = step(
            "2027-01-10T14:35",
            listOf(
                basal("2027-01-10T11:00"),
                meal("lunch", "2027-01-10T12:30"),
            ),
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.TWO_HOUR, plan.primary?.kind)
        assertTrue(plan.safetyExtras.isEmpty())
        assertTrue(plan.folded.isEmpty())
    }

    /* ---------- 1) safety never folded ---------- */

    @Test fun ketoneRecheckExtraIsSafetyNeverFolded() {
        // Two-hour check due 14:30 (primary); an overdue ketone
        // recheck due 14:32 must stay a full safety card, and the
        // unlogged basal folds — safety is never in the fold.
        val decision = step(
            "2027-01-10T14:35",
            listOf(meal("lunch", "2027-01-10T12:30")),
            nextAlarms = listOf(
                TimedAlarm(
                    id = "ketoneRecheck:g1",
                    titleFa = "چک دوباره قند و کتون",
                    atMs = t("2027-01-10T14:32"),
                    urgent = false,
                ),
            ),
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.TWO_HOUR, plan.primary?.kind)
        assertEquals(
            listOf(DueKind.CHECK, DueKind.BASAL),
            plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.safetyExtras.all { it.safety })
        assertTrue(plan.safetyExtras.first().whyFa.contains("کتون"))
        assertTrue(plan.folded.isEmpty())
        assertTrue(plan.folded.none { it.safety })
    }

    @Test fun urgentHypoRecheckIsPrimaryBasalFolded() {
        val decision = step(
            "2027-01-10T14:35",
            listOf(basal("2027-01-09T11:00")),
            nextAlarms = listOf(
                TimedAlarm(
                    id = "hypoRetest:g1",
                    titleFa = "تست دوباره افت قند",
                    atMs = t("2027-01-10T14:20"),
                    urgent = true,
                ),
            ),
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.CHECK, plan.primary?.kind)
        assertTrue(plan.primary!!.safety)
        assertEquals(WHY_HYPO_RETEST_FA, plan.primary.whyFa)
        assertEquals(
            listOf(DueKind.BASAL), plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.folded.isEmpty())
    }

    @Test fun nightCheckIsSafetyWithWhy() {
        // 03:10, no night reading yet, basal slot 02:00 unlogged:
        // night check is the safety primary, basal folds.
        val decision = step(
            "2027-01-11T03:10",
            listOf(basal("2027-01-10T02:00")),
            basalTime = "02:00",
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.NIGHT, plan.primary?.kind)
        assertTrue(plan.primary!!.safety)
        assertEquals(WHY_NIGHT_FA, plan.primary.whyFa)
        assertEquals(
            listOf(DueKind.BASAL), plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.folded.none { it.safety })
    }

    @Test fun bedtimeWhyAndFoldedBehindTwoHour() {
        // Dinner 21:45, two-hour due 23:45, bedtime slot 23:30,
        // basal done. Now 23:50: two-hour primary, bedtime folds
        // (routine), with its own why sentence.
        val decision = step(
            "2027-01-10T23:50",
            listOf(
                basal("2027-01-10T11:00"),
                meal(
                    "dinner", "2027-01-10T21:45",
                    key = MealKey.DINNER,
                ),
            ),
        )
        val plan = homeActionPlan(decision)
        assertEquals(DueKind.TWO_HOUR, plan.primary?.kind)
        assertEquals(
            listOf(DueKind.BEDTIME), plan.folded.map { it.kind },
        )
        assertEquals(WHY_BEDTIME_FA, plan.folded.single().whyFa)
        assertTrue(plan.safetyExtras.isEmpty())
    }

    @Test fun mealStartAndFutureCarryWhy() {
        val mealStart = step(
            "2027-01-10T12:40",
            listOf(
                basal("2027-01-10T11:00"),
                meal(
                    "bf", "2027-01-10T09:00",
                    key = MealKey.BREAKFAST,
                ),
                glucose("g", "2027-01-10T11:05", 140.0),
            ),
        )
        assertEquals(MealKey.LUNCH, mealStart.mealStart)
        assertEquals(WHY_MEAL_START_FA, mealStart.whyFa)
        assertTrue(homeActionPlan(mealStart).primary == null)

        val future = step(
            "2027-01-10T15:00",
            listOf(
                basal("2027-01-10T11:00"),
                meal("lunch", "2027-01-10T12:30"),
                glucose("g2", "2027-01-10T14:32", 140.0),
            ),
            nextAlarms = listOf(
                TimedAlarm(
                    id = "beforeSnack",
                    titleFa = "وقت تست قند قبل میان‌وعده است",
                    atMs = t("2027-01-10T16:30"),
                ),
            ),
        )
        assertEquals(t("2027-01-10T16:30"), future.futureAtMs)
        assertEquals(WHY_FUTURE_FA, future.whyFa)
    }

    /* test67: every future alarm kind answers its own why. */
    @Test fun futureWhyCoversEveryAlarmKind() {
        assertEquals(WHY_HYPO_RETEST_FA, futureWhyFa("hypoRetest:g1"))
        assertEquals(WHY_KETONE_RETEST_FA, futureWhyFa("ketoneRecheck:g1"))
        assertEquals(WHY_SICK_RETEST_FA, futureWhyFa("sickRecheck:g1"))
        assertEquals(WHY_LATE_FAT_FA, futureWhyFa("lateFatProtein:e1"))
        assertEquals(WHY_HIGH_RETEST_FA, futureWhyFa("highRecheck:g1"))
        assertEquals(WHY_TWO_HOUR_FA, futureWhyFa("twoHour:e1"))
        assertEquals(WHY_NIGHT_FA, futureWhyFa("night"))
        assertEquals(WHY_BEDTIME_FA, futureWhyFa("bedtime"))
        assertEquals(WHY_BASAL_FA, futureWhyFa("basal"))
        assertEquals(WHY_MEAL_START_FA, futureWhyFa("fasting"))
        assertEquals(WHY_FUTURE_FA, futureWhyFa("beforeSnack"))
        // No why text is a clock restatement.
        for (w in listOf(WHY_HYPO_RETEST_FA, WHY_NIGHT_FA,
            WHY_TWO_HOUR_FA, WHY_BASAL_FA, WHY_FUTURE_FA)) {
            assertFalse(w.contains("ساعت"))
            assertTrue(w.isNotBlank())
        }
    }

    /* ---------- 2) plain suggestion text ---------- */

    private val allSuggestionIds = listOf(
        "coef-up-lunch", "coef-down-dinner", "snack-pattern-high",
        "food-pattern-نان", "basal-fasting-high", "basal-night-low",
        "correction-sensitivity", "snack-iob-trust",
        "fat-protein-late-rise", "fat-protein-tip-effect",
        "morning-rise", "hypo-pattern", "basal-timing-spread",
    )

    @Test fun motherEvidenceIsSimpleRatioNoPercentNoJargon() {
        val forbidden = listOf(
            "٪", "%", "مدل", "پیش‌بینی", "اعتماد", "ضریب مشاهده",
            "میانگین", "تیتراسیون", "CKAR",
        )
        for (id in allSuggestionIds) {
            val sug = LearningSuggestion(
                id = id, textFa = "x", evidenceFa = "y",
                confidence = Confidence.MEDIUM,
                sampleCount = 6, patternCount = 4,
            )
            val evidence = simpleSuggestionEvidenceFa(sug)
            for (word in forbidden) {
                assertFalse(
                    "$id evidence leaks '$word': $evidence",
                    evidence.contains(word),
                )
            }
            val note = formatLearningNoteFa(sug)
            assertTrue(
                "$id note missing fixed sentence: $note",
                note.contains("دوز را خودت عوض نکن"),
            )
            for (word in forbidden) {
                assertFalse(
                    "$id note leaks '$word': $note",
                    note.contains(word),
                )
            }
        }
        // The ratio itself, exactly «۴ بار» of «۶».
        val coef = LearningSuggestion(
            id = "coef-up-lunch", textFa = "", evidenceFa = "",
            confidence = Confidence.HIGH, sampleCount = 6,
            patternCount = 4,
        )
        assertEquals(
            "در ۶ ناهار بررسی‌شده با ضریب فعلی، ۴ بار قند بعد از غذا بالای ۱۸۰ بوده.",
            simpleSuggestionEvidenceFa(coef),
        )
    }

    @Test fun learningSuggestionTextsArePlainWithFixedSentence() {
        // Five lunches ending high at two hours -> coef-up pattern.
        val entries = mutableListOf<LogEntry>()
        for (day in 5..9) {
            val lunchAt = t("2027-01-0${day}T13:00")
            entries += meal(
                "L$day", "2027-01-0${day}T13:00", glucose = 120.0,
                items = listOf(EntryItem(name = "غذای نمونه")),
            )
            entries += glucose(
                "G$day", "2027-01-0${day}T15:00", 260.0,
                "دو ساعت بعد غذا",
            )
            assertTrue(lunchAt > 0)
        }
        val learned = computeLearning(
            entries,
            LearningOptions(beforeMs = t("2027-01-10T12:00")),
        )
        assertTrue(learned.suggestions.isNotEmpty())
        for (sug in learned.suggestions) {
            assertFalse(
                "percent in ${sug.id}: ${sug.evidenceFa}",
                sug.textFa.contains("٪") ||
                    sug.evidenceFa.contains("٪"),
            )
            assertFalse(sug.textFa.contains("با دکتر صحبت با دکتر"))
            assertFalse(sug.evidenceFa.contains("پیش‌بینی"))
            assertFalse(sug.evidenceFa.contains("اعتماد مدل"))
            assertTrue(
                "${sug.id} missing fixed sentence: ${sug.textFa}",
                sug.textFa.contains("دوز را خودت عوض نکن"),
            )
        }
        val coefUp = learned.suggestions
            .firstOrNull { it.id == "coef-up-lunch" }
        assertTrue("coef-up-lunch expected: ${learned.suggestions}",
            coefUp != null)
        assertTrue(coefUp!!.evidenceFa.contains("بار"))
    }

    /* ---------- 2) feedback hide rules ---------- */

    private fun sug(pattern: Int, sample: Int = 8) =
        LearningSuggestion(
            id = "coef-up-lunch", textFa = "", evidenceFa = "",
            confidence = Confidence.MEDIUM,
            sampleCount = sample, patternCount = pattern,
        )

    @Test fun hideForNowLasts21Days() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now, patternCount = 4, sampleCount = 6,
        )
        assertTrue(isSuggestionHidden(sug(4), fb, now))
        assertTrue(
            isSuggestionHidden(sug(4), fb, now + 20 * 86400000L),
        )
        assertFalse(
            isSuggestionHidden(sug(4), fb, now + 21 * 86400000L),
        )
        assertFalse(
            isSuggestionHidden(sug(4), fb, now + 30 * 86400000L),
        )
    }

    @Test fun doctorDoneHidesTheSameWay() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.DOCTOR_DONE,
            atMs = now, patternCount = 4, sampleCount = 6,
        )
        assertTrue(isSuggestionHidden(sug(4), fb, now + 86400000L))
        assertFalse(
            isSuggestionHidden(sug(4), fb, now + 21 * 86400000L),
        )
    }

    @Test fun meaningfulNewPatternBringsItBackEarly() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now, patternCount = 4, sampleCount = 6,
        )
        val day5 = now + 5 * 86400000L
        // +1 / +2 new pattern cases: still hidden.
        assertTrue(isSuggestionHidden(sug(5), fb, day5))
        assertTrue(isSuggestionHidden(sug(6), fb, day5))
        // +3 new pattern cases: meaningful, returns at once.
        assertFalse(isSuggestionHidden(sug(7), fb, day5))
        // A different suggestion is never hidden by this feedback.
        val other = sug(4).copy(id = "hypo-pattern")
        assertFalse(isSuggestionHidden(other, fb, day5))
        // No feedback: visible.
        assertFalse(isSuggestionHidden(sug(4), null, day5))
    }

    @Test fun visibleSuggestionsFiltersOnlyHidden() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now, patternCount = 4, sampleCount = 6,
        )
        val all = listOf(sug(4), sug(4).copy(id = "hypo-pattern"))
        assertEquals(
            listOf("hypo-pattern"),
            visibleSuggestions(all, listOf(fb), now).map { it.id },
        )
        assertEquals(
            2,
            visibleSuggestions(all, listOf(fb), now + 21 * 86400000L)
                .size,
        )
    }

    /* ---------- 3) frequent-food chips ---------- */

    private fun foodMeal(
        id: String, wall: String, key: MealKey,
        vararg foodIds: String, status: String = "injected",
    ) = meal(
        id, wall, key = key, status = status,
        items = foodIds.map {
            EntryItem(name = it, foodId = it, factor = 1.0)
        },
    )

    @Test fun chipsRankByDecayedFrequencyPerMealMax3() {
        val now = t("2027-02-01T13:00")
        val entries = mutableListOf<LogEntry>()
        // A: 4 lunches 42 days ago -> score 4 * 0.25 = 1.0
        for (i in 0..3) {
            entries += foodMeal(
                "a$i", "2026-12-21T13:00", MealKey.LUNCH, "food-a",
            )
        }
        // B: 2 lunches today/yesterday -> score ~2.0
        entries += foodMeal("b0", "2027-02-01T12:00", MealKey.LUNCH, "food-b")
        entries += foodMeal("b1", "2027-01-31T13:00", MealKey.LUNCH, "food-b")
        // C: 3 lunches 21 days ago -> score 3 * 0.5 = 1.5
        for (i in 0..2) {
            entries += foodMeal(
                "c$i", "2027-01-11T13:00", MealKey.LUNCH, "food-c",
            )
        }
        // D: 1 lunch today -> score 1.0, loses the tie to A on
        // recency? No: D is more recent, so D ranks above A; both
        // are cut by the max-3 limit after B and C... A and D tie
        // at 1.0, D newer -> order B, C, D.
        entries += foodMeal("d0", "2027-02-01T13:00", MealKey.LUNCH, "food-d")
        // Breakfast food must not leak into lunch chips.
        entries += foodMeal(
            "bf0", "2027-02-01T09:00", MealKey.BREAKFAST, "food-bf",
        )
        entries += foodMeal(
            "bf1", "2027-01-31T09:00", MealKey.BREAKFAST, "food-bf",
        )
        entries += foodMeal(
            "bf2", "2027-01-30T09:00", MealKey.BREAKFAST, "food-bf",
        )

        val lunch = frequentFoodChips(entries, MealKey.LUNCH, now)
        assertEquals(3, lunch.size)
        assertEquals(
            listOf("food-b", "food-c", "food-d"),
            lunch.map { it.foodId },
        )
        assertTrue(lunch[0].score > lunch[1].score)
        assertTrue(lunch[1].score > lunch[2].score)

        val breakfast = frequentFoodChips(
            entries, MealKey.BREAKFAST, now,
        )
        assertEquals(listOf("food-bf"), breakfast.map { it.foodId })
        assertEquals(3, breakfast.single().count)

        // Snack with no history: no chips, never invented.
        assertTrue(
            frequentFoodChips(entries, MealKey.SNACK, now).isEmpty(),
        )
        assertTrue(
            frequentFoodChips(emptyList(), MealKey.LUNCH, now)
                .isEmpty(),
        )
    }

    @Test fun chipsOnlyFromFoodActuallyEaten() {
        val now = t("2027-02-01T13:00")
        val entries = listOf(
            foodMeal("ok", "2027-02-01T12:00", MealKey.LUNCH, "food-ok"),
            foodMeal(
                "pend", "2027-02-01T12:00", MealKey.LUNCH,
                "food-pending", status = "pending",
            ),
            foodMeal(
                "notin", "2027-02-01T12:00", MealKey.LUNCH,
                "food-notinjected", status = "not_injected",
            ),
            foodMeal(
                "del", "2027-02-01T12:00", MealKey.LUNCH,
                "food-deleted",
            ).copy(deletedAtMs = now),
            foodMeal(
                "draft", "2027-02-01T12:00", MealKey.LUNCH,
                "food-draft",
            ).copy(unconfirmedDraft = true),
            foodMeal(
                "corr", "2027-02-01T12:00", MealKey.LUNCH,
                "food-correction",
            ).copy(dosePurpose = "post_meal_correction"),
            foodMeal(
                "unk", "2027-02-01T12:00", MealKey.LUNCH,
                "unknown:xyz",
            ),
            foodMeal(
                "future", "2027-02-03T12:00", MealKey.LUNCH,
                "food-future",
            ),
            // Same food twice in one meal counts once.
            foodMeal(
                "dup", "2027-01-31T13:00", MealKey.LUNCH,
                "food-ok", "food-ok",
            ),
            // no_insulin food was eaten: counts.
            foodMeal(
                "noins", "2027-01-31T13:00", MealKey.LUNCH,
                "food-noinsulin", status = "no_insulin",
            ),
        )
        val chips = frequentFoodChips(entries, MealKey.LUNCH, now)
        assertEquals(
            listOf("food-ok", "food-noinsulin"),
            chips.map { it.foodId },
        )
        assertEquals(2, chips[0].count)
    }

    @Test fun chipHalfLifeIs21Days() {
        val now = t("2027-02-01T13:00")
        val entries = listOf(
            foodMeal("x", "2027-01-11T13:00", MealKey.LUNCH, "food-x"),
        )
        val chip = frequentFoodChips(entries, MealKey.LUNCH, now)
            .single()
        assertTrue(
            "score=${chip.score}",
            chip.score in 0.49..0.51,
        )
    }

    /* ---------- review51 round-1 fixes ---------- */

    @Test fun displacedPrimarySafetyNeverVanishes() {
        // Urgent hypo recheck is primary, but the hypo/pending top
        // card displaces it: it must stay a full safety card.
        val decision = step(
            "2027-01-10T14:35",
            listOf(basal("2027-01-09T11:00")),
            nextAlarms = listOf(
                TimedAlarm(
                    id = "hypoRetest:g1",
                    titleFa = "تست دوباره افت قند",
                    atMs = t("2027-01-10T14:20"),
                    urgent = true,
                ),
            ),
        )
        val plan = homeActionPlan(decision, primaryDisplaced = true)
        assertEquals(
            listOf(DueKind.CHECK, DueKind.BASAL),
            plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.folded.isEmpty())
        // Displaced routine primary folds, never vanishes either.
        val routine = step(
            "2027-01-10T14:35",
            listOf(meal("lunch", "2027-01-10T12:30")),
        )
        val rPlan = homeActionPlan(routine, primaryDisplaced = true)
        assertEquals(
            listOf(DueKind.TWO_HOUR, DueKind.BASAL),
            rPlan.safetyExtras.map { it.kind },
        )
        assertTrue(rPlan.folded.isEmpty())
    }

    @Test fun sickAndLateFatChecksAreSafetyNeverFolded() {
        for (id in listOf("sickRecheck:g1", "lateFatProtein:m1")) {
            val decision = step(
                "2027-01-10T14:35",
                listOf(meal("lunch", "2027-01-10T12:30")),
                nextAlarms = listOf(
                    TimedAlarm(
                        id = id,
                        titleFa = "چک دوباره قند",
                        atMs = t("2027-01-10T14:32"),
                        urgent = false,
                    ),
                ),
            )
            val plan = homeActionPlan(decision)
            assertEquals(
                id, listOf(DueKind.CHECK, DueKind.BASAL),
                plan.safetyExtras.map { it.kind },
            )
            assertTrue(plan.folded.none { it.safety })
            assertTrue(
                plan.folded.none { it.kind == DueKind.CHECK },
            )
        }
    }

    @Test fun legacyCheckSynthesisIsSafety() {
        val legacy = NextStepDecision(
            due = listOf(DueKind.TWO_HOUR, DueKind.CHECK),
            mealStart = null, futureTitleFa = null,
            futureAtMs = null, futureTomorrow = false,
        )
        val plan = homeActionPlan(legacy)
        assertEquals(
            listOf(DueKind.CHECK), plan.safetyExtras.map { it.kind },
        )
        assertTrue(plan.folded.isEmpty())
    }

    @Test fun futureFeedbackTimestampDoesNotHide() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now + 365L * 86400000L,
            patternCount = 4, sampleCount = 6,
        )
        assertFalse(isSuggestionHidden(sug(4), fb, now))
        // Small skew within tolerance still hides.
        val near = fb.copy(atMs = now + 60000L)
        assertTrue(isSuggestionHidden(sug(4), near, now))
    }

    @Test fun unknownBaselineHidesUntil21DaysOnly() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now, patternCount = null, sampleCount = 0,
        )
        // Even a large current count cannot resurrect it early.
        assertTrue(
            isSuggestionHidden(sug(9), fb, now + 86400000L),
        )
        assertFalse(
            isSuggestionHidden(sug(9), fb, now + 21 * 86400000L),
        )
    }

    @Test fun decreasingPatternCountRebasesBaseline() {
        val now = t("2027-01-10T12:00")
        val fb = SuggestionFeedback(
            suggestionId = "coef-up-lunch",
            action = SuggestionFeedbackAction.HIDE_FOR_NOW,
            atMs = now, patternCount = 10, sampleCount = 12,
        )
        // Window drops to 5, then 3 new cases raise it to 8.
        val rebased = rebaseSuggestionFeedbacks(
            listOf(sug(5)), listOf(fb),
        ).single()
        assertEquals(5, rebased.patternCount)
        assertTrue(
            isSuggestionHidden(sug(7), rebased, now + 86400000L),
        )
        assertFalse(
            isSuggestionHidden(sug(8), rebased, now + 86400000L),
        )
        // Baseline never rises through rebase.
        val kept = rebaseSuggestionFeedbacks(
            listOf(sug(12)), listOf(fb),
        ).single()
        assertEquals(10, kept.patternCount)
    }

    @Test fun updateNoticeDecisionOncePerVersion() {
        // New version on server: notify once.
        assertEquals(
            UpdateNoticeAction.NOTIFY,
            updateNoticeAction(81, 80, 0),
        )
        // Already notified for 81: never repeat.
        assertEquals(
            UpdateNoticeAction.NONE,
            updateNoticeAction(81, 80, 81),
        )
        // Installed caught up: clear.
        assertEquals(
            UpdateNoticeAction.CLEAR,
            updateNoticeAction(81, 81, 81),
        )
        // Server withdrew the update: clear.
        assertEquals(
            UpdateNoticeAction.CLEAR,
            updateNoticeAction(0, 80, 81),
        )
        // Nothing newer offered: clear (orphan-safe, idempotent).
        assertEquals(
            UpdateNoticeAction.CLEAR,
            updateNoticeAction(80, 80, 0),
        )
        assertEquals(
            UpdateNoticeAction.CLEAR,
            updateNoticeAction(0, 80, 0),
        )
        // Unknown installed code: never notify.
        assertEquals(
            UpdateNoticeAction.NONE,
            updateNoticeAction(81, 0, 0),
        )
        // Server rollback below the notified high-water mark:
        // stale tray notice removed, no new alert; restoring it
        // does not repeat either.
        assertEquals(
            UpdateNoticeAction.CLEAR_STALE,
            updateNoticeAction(81, 80, 82),
        )
        assertEquals(
            UpdateNoticeAction.NONE,
            updateNoticeAction(82, 80, 82),
        )
        // Next version notifies again.
        assertEquals(
            UpdateNoticeAction.NOTIFY,
            updateNoticeAction(82, 81, 81),
        )
    }

    @Test fun chipsFilterStaleIdsBeforeCap() {
        val now = t("2027-02-01T13:00")
        val entries = mutableListOf<LogEntry>()
        // 5 stale foods eaten often, 1 valid food eaten once.
        for (i in 0..4) {
            entries += foodMeal(
                "s$i", "2027-01-31T13:00", MealKey.LUNCH,
                "stale-$i",
            )
        }
        entries += foodMeal(
            "v", "2027-01-20T13:00", MealKey.LUNCH, "food-valid",
        )
        val chips = frequentFoodChips(
            entries, MealKey.LUNCH, now,
            validFoodIds = setOf("food-valid"),
        )
        assertEquals(listOf("food-valid"), chips.map { it.foodId })
    }

    /* ---------- 2026-12-31 incident: 12:03 stale notification ---------- */

    @Test fun glucose139At1144ClearsBreakfastTwoHour1203() {
        // Exact incident: breakfast + 7u at 10:03, glucose 139
        // logged 11:44 as a snack, notification fired 12:03.
        val breakfast = meal(
            "breakfast", "2027-01-10T10:03",
            key = MealKey.BREAKFAST, glucose = 125.0,
        ).copy(actualUnits = 7.0, finalUnits = 7.0)
        val snack = meal(
            "snack", "2027-01-10T11:44",
            key = MealKey.SNACK, glucose = 139.0,
        )
        val entries = listOf(
            basal("2027-01-10T11:00"), breakfast, snack,
        )
        val now = t("2027-01-10T12:03")
        val checks = checkAlarms(now, AlarmSettings(), 120, entries)
        assertTrue(
            "checks=$checks",
            checks.none { it.id == "twoHour:breakfast" },
        )
        assertTrue(checks.none {
            it.kind == CheckAlarmKind.TWO_HOUR && it.dueAtMs <= now
        })
        val decision = step("2027-01-10T12:03", entries)
        assertFalse(decision.due.contains(DueKind.TWO_HOUR))
        // Same with a plain glucose entry instead of a snack.
        val plain = listOf(
            basal("2027-01-10T11:00"), breakfast,
            glucose("g139", "2027-01-10T11:44", 139.0),
        )
        assertTrue(
            checkAlarms(now, AlarmSettings(), 120, plain)
                .none { it.id == "twoHour:breakfast" },
        )
        assertFalse(
            step("2027-01-10T12:03", plain).due
                .contains(DueKind.TWO_HOUR),
        )
    }

    @Test fun twoHourEarlyCoverBoundary30Minutes() {
        val breakfast = meal(
            "breakfast", "2027-01-10T10:03",
            key = MealKey.BREAKFAST, glucose = 125.0,
        )
        val now = t("2027-01-10T12:03")
        // due-30 (11:33) clears; due-31 (11:32) does not — the
        // official two-hour check is preserved.
        val at30 = listOf(
            breakfast, glucose("g30", "2027-01-10T11:33", 139.0),
        )
        assertTrue(
            checkAlarms(now, AlarmSettings(), 120, at30)
                .none { it.id == "twoHour:breakfast" },
        )
        val at31 = listOf(
            breakfast, glucose("g31", "2027-01-10T11:32", 139.0),
        )
        assertTrue(
            checkAlarms(now, AlarmSettings(), 120, at31)
                .any { it.id == "twoHour:breakfast" },
        )
        assertTrue(
            step("2027-01-10T12:03", at31).due
                .contains(DueKind.TWO_HOUR),
        )
        // No reading at all: the check still fires.
        assertTrue(
            checkAlarms(now, AlarmSettings(), 120, listOf(breakfast))
                .any { it.id == "twoHour:breakfast" },
        )
    }
}
