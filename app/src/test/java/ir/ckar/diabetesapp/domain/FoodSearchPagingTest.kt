package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Food picker contract: one page of 6 at a time with «نمایش
 * بیشتر» until the end; smart Persian search (exact first, then
 * derivatives); learning from previous picks inside each match
 * class; frequent-first browsing. Ranking/display only — the
 * bank and every calculation stay untouched.
 */
class FoodSearchPagingTest {
    private val foods = FoodBank.ITEMS
    private val now = 1_767_225_600_000L
    private val day = 86_400_000L

    private fun ids(list: List<FoodItem>) = list.map { it.id }
    private fun idx(list: List<FoodItem>, id: String) =
        list.indexOfFirst { it.id == id }

    /* ---------- paging ---------- */

    @Test fun firstPageIsSixAndShowMoreWalksToTheEnd() {
        var show = FOOD_PAGE_SIZE
        var page = paginateFoods(foods, show, emptySet())
        assertEquals(6, page.visible.size)
        assertEquals(249, page.totalCount)
        assertEquals(243, page.remainingCount)
        assertTrue(page.hasMore)
        var previous = ids(page.visible)
        var taps = 0
        while (page.hasMore) {
            show = nextShowCount(show, page.totalCount)
            page = paginateFoods(foods, show, emptySet())
            taps++
            val current = ids(page.visible)
            // Each tap adds one page (last one may be partial) and
            // never reshuffles what was already shown.
            assertTrue(current.size - previous.size in 1..FOOD_PAGE_SIZE)
            assertEquals(previous, current.take(previous.size))
            assertEquals(current.size, current.toSet().size)
            previous = current
            assertTrue(taps < 100)
        }
        assertEquals(249, page.visible.size)
        assertEquals(0, page.remainingCount)
        assertFalse(page.hasMore)
        // Tapping again at the end changes nothing.
        assertEquals(249, nextShowCount(show, 249))
    }

    @Test fun searchResultsPageTheSameWay() {
        val results = searchFoods(foods, "شیر")
        assertTrue(results.size > 12)
        var show = FOOD_PAGE_SIZE
        var page = paginateFoods(results, show, emptySet())
        assertEquals(6, page.visible.size)
        while (page.hasMore) {
            show = nextShowCount(show, page.totalCount)
            page = paginateFoods(results, show, emptySet())
        }
        assertEquals(ids(results), ids(page.visible))
    }

    @Test fun pagingEdgeCases() {
        assertEquals(12, nextShowCount(6, 249))
        assertEquals(249, nextShowCount(246, 249))
        assertEquals(0, nextShowCount(6, 0))
        assertEquals(4, nextShowCount(6, 4))
        val empty = paginateFoods(emptyList(), 6, emptySet())
        assertTrue(empty.visible.isEmpty())
        assertFalse(empty.hasMore)
        // A broken showCount still yields exactly one page.
        assertEquals(6, paginateFoods(foods, 0, emptySet()).visible.size)
        assertEquals(6, paginateFoods(foods, -3, emptySet()).visible.size)
        // Fewer foods than a page: all of them, no button.
        val few = paginateFoods(foods.take(4), 6, emptySet())
        assertEquals(4, few.visible.size)
        assertFalse(few.hasMore)
    }

    @Test fun selectingFoodNeverMovesVisibleFoods() {
        // test33 scroll-jump regression: tapping + on a food must
        // not reorder anything already on screen (the old code
        // pulled the pick to the top and the page jumped up).
        val results = searchFoods(foods, "شیر")
        val before = paginateFoods(results, 6, emptySet())
        // Selected inside the first page: order is untouched.
        val inPageId = results[3].id
        val inPage = paginateFoods(results, 6, setOf(inPageId))
        assertEquals(ids(before.visible), ids(inPage.visible))
        // Selected deep in the list: first page untouched, the
        // pick is appended below it, never pulled to the top.
        val deepId = results[20].id
        val deep = paginateFoods(results, 6, setOf(deepId))
        assertEquals(7, deep.visible.size)
        assertEquals(ids(before.visible), ids(deep.visible.take(6)))
        assertEquals(deepId, deep.visible.last().id)
        assertTrue(deep.hasMore)
        // Several deep picks keep their original relative order.
        val deepIds = listOf(results[20].id, results[9].id)
        val several = paginateFoods(results, 6, deepIds.toSet())
        assertEquals(ids(before.visible), ids(several.visible.take(6)))
        assertEquals(
            listOf(results[9].id, results[20].id),
            ids(several.visible.drop(6)))
        // More selected than one page: every pick stays visible.
        val many = ids(results.take(8)).toSet()
        val all = paginateFoods(results, 6, many)
        assertEquals(8, all.visible.size)
        assertEquals(ids(results.take(8)), ids(all.visible))
        // A selected food outside the results changes nothing.
        val outside = paginateFoods(results, 6, setOf("sangak"))
        assertEquals(ids(results.take(6)), ids(outside.visible))
    }

    /* ---------- exact first, then derivatives ---------- */

    @Test fun exactFoodBeforeDerivatives() {
        val milk = searchFoods(foods, "شیر")
        assertEquals("milk", milk.first().id)
        assertTrue(idx(milk, "chocolate-milk") < idx(milk, "banana-milk"))
        assertTrue(idx(milk, "banana-milk") < idx(milk, "danish-pastry"))
        // The derivative itself, typed in full, is the exact match.
        assertEquals("banana-milk", searchFoods(foods, "شیرموز").first().id)
        assertEquals(
            "chocolate-milk", searchFoods(foods, "شیرکاکائو").first().id)
        assertEquals(
            "chocolate-milk", searchFoods(foods, "شیر کاکائو").first().id)
        // سیب the fruit before سیب‌زمینی the potato.
        val apple = searchFoods(foods, "سیب")
        assertEquals("apple", apple.first().id)
        assertTrue(idx(apple, "apple") < idx(apple, "boiled-potato"))
        assertTrue(idx(apple, "boiled-potato") < idx(apple, "chips"))
        // Preferred everyday foods lead their word.
        assertEquals("sangak", searchFoods(foods, "نان").first().id)
        assertEquals("cooked-rice", searchFoods(foods, "برنج").first().id)
        assertEquals("egg", searchFoods(foods, "تخم مرغ").first().id)
        assertEquals("water", searchFoods(foods, "آب").first().id)
    }

    @Test fun persianNormalization() {
        // Arabic ي/ك from another keyboard: identical results.
        assertEquals(
            ids(searchFoods(foods, "شیر")), ids(searchFoods(foods, "شير")))
        assertEquals(
            ids(searchFoods(foods, "کیک")), ids(searchFoods(foods, "كيك")))
        assertTrue(searchFoods(foods, "بيسكويت").isNotEmpty())
        // ZWNJ, space and glued spellings are the same food.
        for (q in listOf("تخم‌مرغ", "تخم مرغ", "تخممرغ")) {
            assertEquals(q, "egg", searchFoods(foods, q).first().id)
        }
        assertEquals(
            "banana-milk", searchFoods(foods, "  شیر   موز ").first().id)
        assertEquals(
            ids(searchFoods(foods, "آب")), ids(searchFoods(foods, "اب")))
        // ئ/ي in کشک مایع, plural ها, modifier words.
        assertTrue(idx(searchFoods(foods, "مايع"), "kashk") >= 0)
        assertEquals("milk", searchFoods(foods, "شیرها").first().id)
        assertEquals("milk", searchFoods(foods, "شیر کم چرب").first().id)
        assertTrue(searchFoods(foods, "بیسکویت‌ها").isNotEmpty())
    }

    @Test fun synonymsStillWork() {
        for ((query, _) in SEARCH_SYNONYMS) {
            assertTrue(
                "synonym $query finds something",
                searchFoods(foods, query).isNotEmpty())
        }
        assertEquals(
            "cream-biscuit", searchFoods(foods, "اوریو").first().id)
        assertTrue(
            searchFoods(foods, "کوکا").first().nameFa.contains("نوشابه"))
        assertTrue(
            searchFoods(foods, "آبمیوه").first().nameFa.contains("آب"))
        assertEquals("egg", searchFoods(foods, "نیمرو").first().id)
    }

    @Test fun emptyAndHopelessQueries() {
        assertTrue(searchFoods(foods, "").isEmpty())
        assertTrue(searchFoods(foods, "   ").isEmpty())
        assertTrue(searchFoods(foods, "ززززز").isEmpty())
        assertTrue(searchFoods(foods, "ش").isNotEmpty())
    }

    /* ---------- learning from previous picks ---------- */

    @Test fun frequentPickRisesInsideItsMatchClass() {
        // Cream biscuit starts last among biscuits; after being
        // picked often it leads the next بیسکویت search.
        val plain = searchFoods(foods, "بیسکویت")
        assertTrue(idx(plain, "cream-biscuit") > 0)
        val learned = searchFoods(
            foods, "بیسکویت",
            mapOf("cream-biscuit" to FoodUsage(8, now - day)), now)
        assertEquals("cream-biscuit", learned.first().id)
        // Barley bread rises among breads, sangak still leads.
        val bread = searchFoods(
            foods, "نان",
            mapOf("barley-bread" to FoodUsage(8, now - day)), now)
        assertEquals("sangak", bread.first().id)
        assertEquals("barley-bread", bread[1].id)
        // شیرموز rises above شیربرنج but never above شیر itself
        // or the word-start derivative شیر کاکائو.
        val milk = searchFoods(
            foods, "شیر",
            mapOf(
                "banana-milk" to FoodUsage(20, now - day),
                "chocolate-milk" to FoodUsage(20, now - day),
            ), now)
        assertEquals("milk", milk.first().id)
        assertTrue(idx(milk, "chocolate-milk") < idx(milk, "banana-milk"))
        assertTrue(idx(milk, "banana-milk") < idx(milk, "shir-berenj"))
    }

    @Test fun recentPickBeatsOlderPickAtSameCount() {
        val results = searchFoods(
            foods, "بیسکویت",
            mapOf(
                "petit-beurre" to FoodUsage(2, now - 60 * day),
                "saghe-talaei" to FoodUsage(2, now - day),
            ), now)
        assertTrue(idx(results, "saghe-talaei") < idx(results, "petit-beurre"))
    }

    private fun meal(
        id: String, status: String, atMs: Long,
        items: List<EntryItem>,
        deleted: Boolean = false, unverified: Boolean = false,
        correction: Boolean = false,
    ) = LogEntry(
        id = id, kind = EntryKind.MEAL, status = status,
        occurredAtMs = atMs, items = items,
        deletedAtMs = if (deleted) atMs + 1 else null,
        unverifiedImport = unverified,
        dosePurpose = if (correction) {
            LogEntry.POST_MEAL_CORRECTION_PURPOSE
        } else null,
    )

    @Test fun usageCountsOnlyEatenTrustedMeals() {
        val entries = listOf(
            meal("1", "injected", now - day, listOf(
                EntryItem(foodId = "egg", factor = 2.0),
                EntryItem(foodId = "egg", factor = 2.0), // same meal: once
                EntryItem(foodId = "unknown:xyz"),
                EntryItem(foodId = null),
            )),
            meal("2", "no_insulin", now - 2 * day,
                listOf(EntryItem(foodId = "doogh"))),
            meal("3", "pending", now - day,
                listOf(EntryItem(foodId = "milk"))),
            meal("4", "not_injected", now - day,
                listOf(EntryItem(foodId = "milk"))),
            meal("5", "injected", now - day,
                listOf(EntryItem(foodId = "egg")), deleted = true),
            meal("6", "injected", now - day,
                listOf(EntryItem(foodId = "egg")), unverified = true),
            meal("7", "injected", now - day,
                listOf(EntryItem(foodId = "egg")), correction = true),
            meal("8", "injected", now - 3 * day,
                listOf(EntryItem(foodId = "egg", factor = 1.0))),
        )
        val usage = foodUsageStats(entries)
        assertEquals(2, usage["egg"]?.count)
        assertEquals(2.0, usage["egg"]!!.lastFactor, 0.0)
        assertEquals(1, usage["doogh"]?.count)
        assertFalse(usage.containsKey("milk"))
        // frequentFoods rides the same counter, seeds fill the rest.
        val frequent = frequentFoods(entries, limit = 4)
        assertEquals("egg", frequent.first().foodId)
        assertEquals(4, frequent.size)
    }

    /* ---------- empty-query browsing ---------- */

    @Test fun browseShowsFrequentThenSeeds() {
        val firstPage = paginateFoods(
            browseFoods(foods, null), FOOD_PAGE_SIZE, emptySet())
        assertEquals(
            FREQUENT_SEED_IDS.take(6), ids(firstPage.visible))
        val learned = browseFoods(
            foods, null,
            mapOf(
                "egg" to FoodUsage(5, now - day),
                "doogh" to FoodUsage(3, now - day),
            ))
        assertEquals("egg", learned[0].id)
        assertEquals("doogh", learned[1].id)
        assertEquals("barley-bread", learned[2].id)
        assertEquals(249, learned.size)
        assertEquals(249, ids(learned).toSet().size)
    }

    @Test fun browseCategoryFrequentFirst() {
        val dairy = browseFoods(foods, "لبنیات")
        assertEquals(12, dairy.size)
        assertTrue(dairy.all { it.categoryFa == "لبنیات" })
        assertEquals("doogh", dairy.first().id) // family seed
        val learned = browseFoods(
            foods, "لبنیات",
            mapOf("milk" to FoodUsage(4, now - day)))
        assertEquals("milk", learned.first().id)
        // Unknown/empty category browses to nothing, safely.
        assertTrue(browseFoods(foods, "دسته ناموجود").isEmpty())
        // Category pages walk to the end like search does.
        var show = FOOD_PAGE_SIZE
        var page = paginateFoods(dairy, show, emptySet())
        assertEquals(6, page.visible.size)
        assertTrue(page.hasMore)
        show = nextShowCount(show, page.totalCount)
        page = paginateFoods(dairy, show, emptySet())
        assertEquals(12, page.visible.size)
        assertFalse(page.hasMore)
    }

    @Test fun rankingNeverTouchesTheBank() {
        val milkBefore = FoodBank.byId("milk")!!
        searchFoods(foods, "شیر", mapOf("milk" to FoodUsage(9, now)), now)
        browseFoods(foods, null, mapOf("milk" to FoodUsage(9, now)))
        assertEquals(249, FoodBank.ITEMS.size)
        assertEquals(milkBefore, FoodBank.byId("milk"))
    }
}
