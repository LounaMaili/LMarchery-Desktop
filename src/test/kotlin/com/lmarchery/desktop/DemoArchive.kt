package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentDecoder
import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.ArchiveJsonCodec
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.equipment.Bow
import com.lmarchery.core.model.scoring.BoundaryValue
import com.lmarchery.core.model.scoring.ScoreDecisionRequest
import com.lmarchery.core.model.session.ArrowCountMode
import com.lmarchery.core.model.session.End
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.session.Session
import com.lmarchery.core.model.session.SessionStatus
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.NextEndConfigurationChoice
import com.lmarchery.core.model.session.ScoringMode
import com.lmarchery.core.model.target.TargetType
import com.lmarchery.core.model.time.SessionDateTime
import com.lmarchery.core.scoring.archive.*
import com.lmarchery.core.scoring.archive.v3.convertArchiveV1ToConfiguredContent
import com.lmarchery.core.scoring.archive.v4.*
import com.lmarchery.core.scoring.configured.ConfiguredSession
import com.lmarchery.core.scoring.configured.ConfiguredSessionMetadata
import com.lmarchery.core.scoring.fixtures.ClassicTargetFixtures
import com.lmarchery.core.scoring.profiles.BuiltInTargetRegistry
import com.lmarchery.core.scoring.profiles.WorldArcheryIndoorTargetProfiles
import com.lmarchery.core.scoring.scoreArrowImpact
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId

private val start = Instant.parse("2026-10-25T00:30:00.123456789Z")
private fun at(second: Long) = start.plusSeconds(second)
private fun id(number: Int) = "d1000000-0000-4000-8000-" + number.toString().padStart(12, '0')
private val bow = Bow(id(1), "Arc de démonstration", createdAt = start, updatedAt = start)

internal fun golden(filename: String): ByteArray =
    checkNotNull(ArchiveReader::class.java.getResourceAsStream("/" + filename)).use { it.readBytes() }

internal fun syntheticV2(): ByteArray {
    val source = (ArchiveDocumentDecoder().decode(golden("v1-rich-golden.json")) as ArchiveDocumentRead.V1).archive
    val sessions = source.sessions.toMutableList()
    sessions[0] = sessions[0].copy(bowUuid = bow.uuid)
    val snapshot = snapshotArchiveV2(source.profiles, sessions, listOf(bow), emptyList())
    return ArchiveJsonCodec().encode((reconstructArchiveV2(snapshot) as ArchiveV2Reconstruction.Accepted).archive)
}

internal fun syntheticV4(): DomainArchiveV4 {
    val classic = configuration(ClassicTargetFixtures.classic40, 18, true, 3)
    val compound = configuration(WorldArcheryIndoorTargetProfiles.compound40, 50, false, 6)
    val metadata = ConfiguredSessionMetadata(
        SessionDateTime.fromInstant(start, ZoneId.of("Europe/Paris")), "Séance mixte · salle et extérieur",
        plannedEndCount = 10, bowUuid = bow.uuid, arrowSetUuid = id(2), locationName = "Terrain de démonstration",
    )
    val first = id(10)
    val second = id(11)
    val traced = scoreArrowImpact(id(21), 2, classic.targetType, NormalizedPoint(.4f, 0f), classic.scoringMode, createdAt = at(2))
        .reposition(NormalizedPoint(.25f, 0f), at(3), "Repère affiné")
        .withFinalScore(classic.targetType,
            ScoreDecisionRequest.ExceptionalCorrection(BoundaryValue(9), "Cordon observé", at(4)), at(4))
    val session = ConfiguredSession.create(id(3), metadata, classic, start).start(start).createNextEnd(first, at(1))
        .withImpact(first, scoreArrowImpact(id(20), 1, classic.targetType, NormalizedPoint(0f, 0f), classic.scoringMode, createdAt = at(2)))
        .withImpact(first, traced)
        .withImpact(first, scoreArrowImpact(id(22), 3, classic.targetType, NormalizedPoint(1.1f, 0f), classic.scoringMode, createdAt = at(5)))
        .validateEnd(first, at(6))
        .createNextEnd(second, at(7), NextEndConfigurationChoice.Replace(compound))
        .withImpact(second, scoreArrowImpact(id(23), 1, compound.targetType, NormalizedPoint(.075f, 0f), compound.scoringMode, createdAt = at(8)))
        .withImpact(second, scoreArrowImpact(id(24), 2, compound.targetType, NormalizedPoint(0f, 0f), compound.scoringMode, createdAt = at(9)))
        .cancelImpact(second, id(24), at(10), "Saisie en double")
        .createNextEnd(id(12), at(11))
    val old = (ArchiveDocumentDecoder().decode(golden("v1-rich-golden.json")) as ArchiveDocumentRead.V1).archive
    val profiles = (listOf(TargetProfileSnapshot(classic.targetType, classic.regulatoryEdition),
        TargetProfileSnapshot(compound.targetType, compound.regulatoryEdition)) + old.profiles)
        .distinctBy { it.definition?.uuid }
    val snapshot = snapshotArchiveV4(profiles, listOf(session) + convertArchiveV1ToConfiguredContent(old).sessions,
        listOf(bow), emptyList())
    return (reconstructArchiveV4(snapshot) as ArchiveV4Reconstruction.Accepted).archive
}

internal fun largeHistoricalArchive(): ByteArray {
    val classic = ClassicTargetFixtures.classic40
    val target = classic.copy(uuid = id(92), isBuiltIn = false, maxScore = Int.MAX_VALUE,
        zones = classic.zones.map { if (it.score == classic.maxScore) it.copy(score = Int.MAX_VALUE) else it })
    val end = End(id(93), 1, EndStatus.EDITING, createdAt = start, updatedAt = start)
        .withImpact(scoreArrowImpact(id(94), 1, target, NormalizedPoint(0f, 0f), ScoringMode.TRAINING, createdAt = start))
        .withImpact(scoreArrowImpact(id(95), 2, target, NormalizedPoint(0f, 0f), ScoringMode.TRAINING, createdAt = start))
        .validate(start)
    val session = Session(id(96), SessionDateTime.fromInstant(start, ZoneId.of("Europe/Paris")),
        SessionStatus.IN_PROGRESS, startedAt = start, title = "Maximum synthétique", targetType = target,
        distanceM = 18, arrowCountMode = ArrowCountMode.FIXED, arrowCountPerEnd = 3, isIndoor = true,
        scoringMode = ScoringMode.TRAINING, ends = listOf(end), createdAt = start, updatedAt = start)
    val data = snapshotArchive(listOf(TargetProfileSnapshot(target, null)), listOf(session))
    return ArchiveJsonCodec().encode((reconstructArchive(data) as ArchiveReconstruction.Accepted).archive)
}

private fun configuration(target: TargetType, distance: Int, indoor: Boolean, arrows: Int) = EndConfiguration(
    target, checkNotNull(BuiltInTargetRegistry.find(target.uuid)).regulatoryEdition, distance,
    ArrowCountMode.FIXED, arrows, indoor, ScoringMode.TRAINING,
)

fun main(args: Array<String>) {
    val file = Path.of(args.single())
    Files.createDirectories(file.parent)
    Files.write(file, ArchiveV4JsonCodec().encode(syntheticV4()))
}
