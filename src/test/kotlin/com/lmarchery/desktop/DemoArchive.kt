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
import com.lmarchery.core.model.target.TargetZone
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

/** Companion dataset for extended desktop recipe, independent of existing golden expectations. */
internal fun recipeArchive(): DomainArchiveV4 {
    val demo = syntheticV4()
    val classic = demo.sessions.first().initialConfiguration
    val custom = classic.targetType.copy(
        uuid = id(200), name = "Blason de recette · 42 cm", diameterCm = 42, isBuiltIn = false,
        maxScore = 42, minScore = 3, innerTenRadiusNormalized = 0f, xRingEnabled = false,
        zones = listOf(TargetZone(42, 0f, .6f, "vert recette", "#00AA68"),
            TargetZone(3, .6f, 1f, "bleu recette", "#3949AB")),
    )
    val customConfiguration = classic.copy(targetType = custom, regulatoryEdition = null,
        arrowCountMode = ArrowCountMode.FREE, arrowCountPerEnd = null)
    val day = at(86_400)
    fun newSession(uuid: String, title: String, configuration: EndConfiguration) = ConfiguredSession.create(
        uuid, ConfiguredSessionMetadata(SessionDateTime.fromInstant(day, ZoneId.of("Europe/Paris")), title),
        configuration, day,
    ).start(day)
    var long = newSession(id(201), "Recette · profil personnalisé et 72 volées", customConfiguration)
    for (index in 1..72) {
        val endUuid = id(1000 + index)
        val time = day.plusSeconds(index.toLong() * 10)
        long = long.createNextEnd(endUuid, time)
        if (index == 72) continue
        val first = scoreArrowImpact(id(2000 + index), 1, custom, NormalizedPoint(.2f, -.2f),
            customConfiguration.scoringMode, createdAt = time)
        long = long.withImpact(endUuid, first)
        if (index == 1) {
            val traced = scoreArrowImpact(id(2200), 2, custom, NormalizedPoint(.8f, .1f),
                customConfiguration.scoringMode, createdAt = time)
                .withFinalScore(custom, ScoreDecisionRequest.ExceptionalCorrection(BoundaryValue(42),
                    "Premier jugement synthétique", time.plusSeconds(1)), time.plusSeconds(1))
                .reposition(NormalizedPoint(.4f, -.1f), time.plusSeconds(2), "Premier déplacement")
                .reposition(first.point, time.plusSeconds(3), "Deuxième déplacement")
            val miss = scoreArrowImpact(id(2201), 3, custom, NormalizedPoint(1.65f, -.1f),
                customConfiguration.scoringMode, createdAt = time.plusSeconds(4))
            long = long.withImpact(endUuid, traced).withImpact(endUuid, miss)
        }
        long = long.validateEnd(endUuid, time.plusSeconds(5))
    }
    var reference = newSession(id(202), "Recette · comparaison classique à 18 m", classic)
    for (index in 1..3) {
        val endUuid = id(3000 + index)
        val time = day.plusSeconds(index.toLong() * 10)
        reference = reference.createNextEnd(endUuid, time)
        if (index == 3) continue
        reference = reference.withImpact(endUuid, scoreArrowImpact(id(3100 + index), 1, classic.targetType,
            NormalizedPoint(if (index == 1) .04f else .25f, 0f), classic.scoringMode, createdAt = time))
        reference = reference.validateEnd(endUuid, time.plusSeconds(1))
    }
    val snapshot = snapshotArchiveV4(demo.profiles + TargetProfileSnapshot(custom, null),
        demo.sessions + listOf(long, reference), demo.bows, demo.arrowSets)
    return (reconstructArchiveV4(snapshot) as ArchiveV4Reconstruction.Accepted).archive
}

internal fun crossArchive(base: DomainArchiveV4): DomainArchiveV4 {
    val original = base.sessions.first()
    val configuration = original.initialConfiguration
    val time = at(172_800)
    val metadata = ConfiguredSessionMetadata(SessionDateTime.fromInstant(time, ZoneId.of("Europe/Paris")),
        "Recette B · autre contenu, même UUID")
    val endId = original.ends.first().uuid
    var revision = ConfiguredSession.create(original.uuid, metadata, configuration, time).start(time)
        .createNextEnd(endId, time.plusSeconds(1))
    listOf(NormalizedPoint(.04f, 0f), NormalizedPoint(.25f, 0f)).forEachIndexed { index, point ->
        revision = revision.withImpact(endId, scoreArrowImpact(id(20 + index), index + 1,
            configuration.targetType, point, configuration.scoringMode, createdAt = time.plusSeconds(2)))
    }
    revision = revision.validateEnd(endId, time.plusSeconds(3))
    val shared = base.sessions.single { it.metadata.title.startsWith("Séance synthétique") }
    val snapshot = snapshotArchiveV4(base.profiles, listOf(revision, shared), base.bows, base.arrowSets)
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
    val file = Path.of(args[0])
    Files.createDirectories(file.parent)
    val codec = ArchiveV4JsonCodec()
    Files.write(file, codec.encode(syntheticV4()))
    args.getOrNull(3)?.let { Files.write(Path.of(it), syntheticEnvironment(8)) }
    args.getOrNull(1)?.let {
        val recipe = recipeArchive()
        Files.write(Path.of(it), codec.encode(recipe))
        args.getOrNull(2)?.let { second -> Files.write(Path.of(second), codec.encode(crossArchive(recipe))) }
    }
}
