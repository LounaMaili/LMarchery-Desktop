package com.lmarchery.desktop

internal enum class ArchiveSlot {
    A, B;

    val other get() = if (this == A) B else A
    val label get() = "Archive $name"
}

internal data class ArchiveLoadFailure(val slot: ArchiveSlot, val rejection: OpenArchiveResult.Rejected)

/** Commits a new snapshot only after the reader has accepted the entire file. */
internal data class ArchiveWorkspace(
    val primary: OpenedArchive? = null,
    val secondary: OpenedArchive? = null,
    val failure: ArchiveLoadFailure? = null,
) {
    operator fun get(slot: ArchiveSlot) = if (slot == ArchiveSlot.A) primary else secondary

    fun afterOpen(slot: ArchiveSlot, result: OpenArchiveResult?): ArchiveWorkspace = when (result) {
        null -> this // The chooser was cancelled.
        is OpenArchiveResult.Rejected -> copy(failure = ArchiveLoadFailure(slot, result))
        is OpenArchiveResult.Opened -> when (slot) {
            ArchiveSlot.A -> copy(primary = result.archive, failure = null)
            ArchiveSlot.B -> copy(secondary = result.archive, failure = null)
        }
    }
}

/** UUIDs are local to this immutable archive snapshot. */
internal class ArchiveSession(val archive: OpenedArchive, val source: SessionSource) {
    val header get() = source.header
    fun analysis(): Result<SessionAnalysis> = archive.analysis(source)
}

internal enum class ComparisonSeat { A, B }
internal enum class RepeatedSessionUuid { EQUAL_CONTENT, DIFFERENT_CONTENT, DIFFERENT_REPRESENTATION }

internal data class ArchiveComparison(val left: ArchiveSession, val right: ArchiveSession) {
    val sameArchive get() = left.archive === right.archive

    init {
        require(!sameArchive || left.header.uuid != right.header.uuid) { "Choisissez deux séances distinctes." }
    }

    operator fun get(seat: ComparisonSeat) = if (seat == ComparisonSeat.A) left else right

    fun candidates(seat: ComparisonSeat): List<ArchiveSession> {
        val entries = this[seat].archive.entries
        if (!sameArchive) return entries
        val other = if (seat == ComparisonSeat.A) right else left
        return entries.filter { it.header.uuid != other.header.uuid }
    }

    fun analyze(): SessionComparison {
        val comparison = compareSessions(left.analysis().getOrThrow(), right.analysis().getOrThrow())
        if (left.header.uuid != right.header.uuid) return comparison
        val relation = when {
            left.source::class != right.source::class -> RepeatedSessionUuid.DIFFERENT_REPRESENTATION
            left.source == right.source -> RepeatedSessionUuid.EQUAL_CONTENT
            else -> RepeatedSessionUuid.DIFFERENT_CONTENT
        }
        return comparison.copy(repeatedUuid = relation)
    }
}
