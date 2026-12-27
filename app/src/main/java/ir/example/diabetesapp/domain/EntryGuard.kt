package ir.example.diabetesapp.domain

/* Entry edit/confirm guard (pure logic of 1.8.21 R1/R4).
 *
 * R1: a PENDING meal is not a dose yet — a can-write companion
 * (use/manager role) may confirm it injected / not_injected. An
 * INJECTED meal and a basal record are protected doses: a non-owner
 * may correct the actually-injected amount WITH a written reason,
 * but status, time and the formula finalUnits stay owner-only —
 * otherwise a companion could flip injected -> not_injected and
 * then delete it. The server enforces the same rule; this pure
 * function lets the client show/hide actions honestly and is unit
 * tested at logic level. */

enum class ActorRole { OWNER, MANAGER, USE, VIEW }

data class EntryEditRequest(
    val actor: ActorRole,
    val currentKind: EntryKind,
    val currentStatus: String,
    val nextStatus: String? = null,
    val timeChanged: Boolean = false,
    val finalUnitsChanged: Boolean = false,
    val actualUnitsChanged: Boolean = false,
    val basalUnitsChanged: Boolean = false,
    val reasonFa: String = "",
)

data class GuardDecision(val allowed: Boolean, val messageFa: String = "")

fun guardEntryEdit(req: EntryEditRequest): GuardDecision {
    if (req.actor == ActorRole.VIEW) {
        return GuardDecision(false, "این حساب فقط مشاهده است.")
    }
    val protectedDose = req.currentKind == EntryKind.BASAL ||
        (req.currentKind == EntryKind.MEAL &&
            req.currentStatus == "injected")
    if (!protectedDose || req.actor == ActorRole.OWNER) {
        return GuardDecision(true)
    }
    val nextStatus = req.nextStatus ?: req.currentStatus
    if (nextStatus != req.currentStatus) {
        return GuardDecision(
            false,
            "تغییر وضعیت ثبت تزریق‌شده فقط با حساب مدیر ممکن است؛ عدد " +
                "واقعی تزریق را با دلیل نوشته‌شده می‌توانی اصلاح کنی.",
        )
    }
    if (req.timeChanged) {
        return GuardDecision(
            false,
            "تغییر ساعت ثبت تزریق‌شده فقط با حساب مدیر ممکن است؛ عدد " +
                "واقعی تزریق را با دلیل نوشته‌شده می‌توانی اصلاح کنی.",
        )
    }
    if (req.currentKind == EntryKind.MEAL && req.finalUnitsChanged) {
        return GuardDecision(
            false,
            "عدد حساب‌شده (فرمول) ثبت تزریق‌شده فقط با حساب مدیر عوض " +
                "می‌شود؛ اگر عدد واقعی تزریق فرق داشته، همان را با دلیل " +
                "اصلاح کن.",
        )
    }
    val hasReason = req.reasonFa.trim().length >= 2
    if (req.currentKind == EntryKind.MEAL && req.actualUnitsChanged &&
        !hasReason
    ) {
        return GuardDecision(
            false,
            "اصلاح عدد واقعی تزریق دلیل نوشته‌شده می‌خواهد؛ دلیلش را در " +
                "یادداشت بنویس.",
        )
    }
    if (req.currentKind == EntryKind.BASAL && req.basalUnitsChanged &&
        !hasReason
    ) {
        return GuardDecision(
            false,
            "اصلاح مقدار انسولین پایه دلیل نوشته‌شده می‌خواهد؛ دلیلش را " +
                "در یادداشت بنویس.",
        )
    }
    return GuardDecision(true)
}

/** True when [actor] may confirm a pending meal (R1 companion path). */
fun canConfirmPending(actor: ActorRole, entry: LogEntry): Boolean =
    actor != ActorRole.VIEW &&
        entry.kind == EntryKind.MEAL && entry.status == "pending" &&
        guardEntryEdit(
            EntryEditRequest(
                actor = actor, currentKind = entry.kind,
                currentStatus = entry.status, nextStatus = "injected",
            ),
        ).allowed
