package ir.ckar.diabetesapp.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ir.ckar.diabetesapp.sync.Json
import ir.ckar.diabetesapp.sync.asObject
import ir.ckar.diabetesapp.sync.num

/**
 * test64: 2026-12-31 night snack — phone held the snack pending
 * with a parked confirm edit while the 13u injection was already
 * recorded on the server; «معلوم نیست تزریق شده یا نه», unsaved
 * and conflict cards never cleared.
 */
class Test64ServerResolutionTest {

    @Test fun recordedInjectionSupersedesOpenLocalRow() {
        assertTrue(serverResolutionSupersedesLocal(
            "pending", "injected"))
        assertTrue(serverResolutionSupersedesLocal(
            "not_injected", "injected"))
        assertTrue(serverResolutionSupersedesLocal(
            "pending", "no_insulin"))
        assertTrue(serverResolutionSupersedesLocal(
            "pending", "not_injected"))
    }

    @Test fun sameDoseConfirmSupersedesStaleQueue() {
        // test69: 2027-01-01 breakfast — queued confirm says
        // injected 7u, server already recorded injected 7u;
        // same fact, card must clear on sync.
        assertTrue(serverResolutionSupersedesLocal(
            "injected", "injected", 7.0, 7.0))
        assertTrue(serverResolutionSupersedesLocal(
            "no_insulin", "no_insulin"))
        // Different dose / unknown dose stays a real conflict.
        assertFalse(serverResolutionSupersedesLocal(
            "injected", "injected", 5.0, 7.0))
        assertFalse(serverResolutionSupersedesLocal(
            "injected", "injected", null, 7.0))
        assertFalse(serverResolutionSupersedesLocal(
            "injected", "injected", 7.0, null))
    }

    @Test fun sameFinalDoseWithoutActualUnitsSupersedes() {
        // test72: lunch 5u confirmed at the proposed dose —
        // neither side carries actualUnits, finalUnits=5 both.
        // The controller passes the effective dose, so this is
        // the same fact and the parked item must clear.
        assertTrue(serverResolutionSupersedesLocal(
            "injected", "injected", 5.0, 5.0))
    }

    @Test fun jsonNumberPayloadDoseSupersedes() {
        // test73: real phone v102, 2027-01-01 14:05 — lunch 5u
        // and snack 1u were already injected on the server with
        // the same dose, yet conflict + unsaved cards stayed.
        // Payload numbers parsed from JSON are JsonNumber, not
        // Number; the controller must read them with Map.num.
        val local = Json.parse(
            """{"actualUnits":5,"finalUnits":5}""").asObject()!!
        val server = Json.parse(
            """{"actualUnits":5.0,"finalUnits":5}""").asObject()!!
        assertTrue(serverResolutionSupersedesLocal(
            "injected", "injected",
            local.num("actualUnits") ?: local.num("finalUnits"),
            server.num("actualUnits") ?: server.num("finalUnits")))
        val snackLocal = Json.parse(
            """{"finalUnits":1}""").asObject()!!
        val snackServer = Json.parse(
            """{"actualUnits":1,"finalUnits":1}""").asObject()!!
        assertTrue(serverResolutionSupersedesLocal(
            "injected", "injected",
            snackLocal.num("actualUnits")
                ?: snackLocal.num("finalUnits"),
            snackServer.num("actualUnits")
                ?: snackServer.num("finalUnits")))
    }

    @Test fun localResolutionIsNeverSilentlyOverwritten() {
        // A local injected edit with its own dose stays a real
        // conflict for the parents, never auto-adopted away.
        assertFalse(serverResolutionSupersedesLocal(
            "injected", "injected"))
        assertFalse(serverResolutionSupersedesLocal(
            "injected", "not_injected"))
        assertFalse(serverResolutionSupersedesLocal(
            "no_insulin", "injected"))
        assertFalse(serverResolutionSupersedesLocal(
            "done", "injected"))
    }

    @Test fun openServerRowSupersedesNothing() {
        assertFalse(serverResolutionSupersedesLocal(
            "pending", "pending"))
        assertFalse(serverResolutionSupersedesLocal(
            "not_injected", "not_injected"))
        assertFalse(serverResolutionSupersedesLocal(
            "not_injected", "pending"))
    }
}
