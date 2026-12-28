package ir.ckar.diabetesapp.domain

/**
 * Professional edit/delete policy for log entries:
 * - First 2 hours after the entry time: easy edit/delete.
 * - After that (same day): manager PIN required.
 * - Previous days: manager PIN + a written reason, stricter.
 * Future-dated entries are treated as easy (clock/manual time).
 */
enum class EntryEditAccess { EASY, MANAGER, MANAGER_WITH_REASON }

const val ENTRY_EASY_EDIT_MS = 2 * 3600_000L

fun entryEditAccess(
    occurredAtMs: Long, nowMs: Long, sameDay: Boolean,
): EntryEditAccess = when {
    nowMs - occurredAtMs <= ENTRY_EASY_EDIT_MS -> EntryEditAccess.EASY
    !sameDay -> EntryEditAccess.MANAGER_WITH_REASON
    else -> EntryEditAccess.MANAGER
}

fun entryEditAccessFa(access: EntryEditAccess): String = when (access) {
    EntryEditAccess.EASY -> ""
    EntryEditAccess.MANAGER ->
        "از ثبت این مورد بیش از دو ساعت گذشته؛ برای اصلاح یا حذف رمز مدیر لازم است."
    EntryEditAccess.MANAGER_WITH_REASON ->
        "این ثبت مال روز قبل است؛ برای اصلاح یا حذف رمز مدیر و دلیل لازم است."
}
