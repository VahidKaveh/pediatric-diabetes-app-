package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** test70 plan items 1-2, 6 (part): C54-08 fasting-only basal
 *  reduction + basal-up guard, S54-06/15 report window/notes.
 *  Synthetic data only. */
class Test70BasalReportTest {
    private fun t(wall: String) = tehranWallToMs(wall)!!
    private val dose = DoseSettings(basalUnits = 22.0)
    private val rule = DoctorTitrationSettings()

    private fun glucose(
        id: String, wall: String, value: Double, label: String,
    ) = LogEntry(
        id = id, clientMutationId = id, kind = EntryKind.GLUCOSE,
        status = "done", occurredAtMs = t(wall), glucose = value,
        label = label,
    )

    @Test fun fastingLowTodayReducesEffectiveBasal() {
        val eff = effectiveBasalToday(
            listOf(glucose(
                "f", "2027-01-10T09:00", 72.0,
                "ناشتا / قبل صبحانه")),
            dose, rule, t("2027-01-10T10:00"),
        )
        assertTrue(eff.reduced)
        assertEquals(21.0, eff.units, 0.0)
        assertEquals(72.0, eff.lowGlucose!!, 0.0)
    }

    @Test fun nonFastingLowsTodayNeverReduceBasal() {
        for ((id, wall, label) in listOf(
            Triple("n", "2027-01-10T03:00", "۳ بامداد"),
            Triple("b", "2027-01-10T09:30", "قبل خواب"),
            Triple("p", "2027-01-10T15:00", "دو ساعت بعد غذا"),
            Triple("l", "2027-01-10T12:30", "قبل ناهار"),
        )) {
            val eff = effectiveBasalToday(
                listOf(glucose(id, wall, 64.0, label)),
                dose, rule, t("2027-01-10T16:00"),
            )
            assertFalse(label, eff.reduced)
            assertEquals(label, 22.0, eff.units, 0.0)
        }
    }

    @Test fun basalUpGuardIgnoresNonFastingLowToday() {
        val entries = listOf(
            glucose("f1", "2027-01-09T09:00", 194.0,
                "ناشتا / قبل صبحانه"),
            glucose("f2", "2027-01-10T09:00", 201.0,
                "ناشتا / قبل صبحانه"),
            glucose("n", "2027-01-10T03:00", 64.0, "۳ بامداد"),
        )
        val proposals = titrationProposals(
            entries, dose, 2.0, rule, t("2027-01-10T10:00"))
        assertTrue(proposals.any {
            it.kind == TitrationKind.BASAL_UP && it.toValue == 23.0
        })
        assertFalse(proposals.any {
            it.kind == TitrationKind.BASAL_DOWN
        })
    }

    @Test fun fastingLowTodayBlocksBasalUpAndStepsDown() {
        val entries = listOf(
            glucose("f1", "2027-01-09T09:00", 194.0,
                "ناشتا / قبل صبحانه"),
            glucose("f2", "2027-01-10T09:00", 72.0,
                "ناشتا / قبل صبحانه"),
        )
        val proposals = titrationProposals(
            entries, dose, 2.0, rule, t("2027-01-10T10:00"))
        assertFalse(proposals.any {
            it.kind == TitrationKind.BASAL_UP
        })
        val down = proposals.single {
            it.kind == TitrationKind.BASAL_DOWN
        }
        assertTrue(down.key.startsWith("basal-down:fasting:"))
        assertEquals(21.0, down.toValue, 0.0)
    }

    @Test fun reportNotesReducedAndMissedBasal() {
        val reduced = LogEntry(
            id = "b1", clientMutationId = "b1",
            kind = EntryKind.BASAL, status = "done",
            occurredAtMs = t("2027-01-10T11:00"), basalUnits = 21.0,
            basalReducedForLowGlucose = true, basalLowGlucose = 72.0,
        )
        val row = doctorTableRows(
            listOf(reduced),
            t("2027-01-10T00:00"), t("2027-01-11T00:00"),
        ).single()
        assertEquals(21.0, row.basalMorning!!, 0.0)
        assertTrue(row.noteFa.contains("پایه به‌خاطر قند پایین"))
        assertTrue(row.noteFa.contains("۷۲"))
        assertTrue(row.noteFa.contains("۲۱ واحد"))

        val missed = LogEntry(
            id = "b2", clientMutationId = "b2",
            kind = EntryKind.BASAL, status = "missed",
            occurredAtMs = t("2027-01-10T11:00"), basalUnits = 22.0,
        )
        val missedRow = doctorTableRows(
            listOf(missed),
            t("2027-01-10T00:00"), t("2027-01-11T00:00"),
        ).single()
        assertNull(missedRow.basalMorning)
        assertTrue(missedRow.noteFa.contains("پایه زده نشد"))
    }

    @Test fun reportDropsBlankRowsAndEmptyBranchText() {
        val noteOnly = LogEntry(
            id = "x", clientMutationId = "x",
            kind = EntryKind.NOTE, status = "done",
            occurredAtMs = t("2027-01-10T12:00"),
            note = "یادداشت داخلی بدون داده بالینی",
        )
        val rows = doctorTableRows(
            listOf(noteOnly),
            t("2027-01-10T00:00"), t("2027-01-11T00:00"),
        )
        assertTrue(rows.isEmpty())
        val lines = doctorReportLines(
            listOf(noteOnly),
            t("2027-01-10T00:00"), t("2027-01-11T00:00"),
        )
        // test74: empty branch returns no lines; the single
        // empty message is shown by the caller.
        assertEquals(emptyList<String>(), lines)
        assertTrue(doctorTableRows(
            emptyList(),
            t("2027-01-10T00:00"), t("2027-01-11T00:00"),
        ).isEmpty())
    }
}
