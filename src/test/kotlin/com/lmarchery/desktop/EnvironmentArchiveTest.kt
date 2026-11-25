package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveV4JsonCodec
import java.nio.file.Files
import java.nio.file.Path
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class EnvironmentArchiveTest {
    @TempDir lateinit var directory: Path

    private fun read(bytes: ByteArray): OpenArchiveResult {
        val file = Files.write(Files.createTempFile(directory, "synth-", ".json"), bytes)
        return ArchiveReader().open(file).also { assertContentEquals(bytes, Files.readAllBytes(file)) }
    }

    @Test fun completeDocumentsKeepTheirVersionAndUseTheSameSportingStatistics() {
        val baseline = assertIs<OpenArchiveResult.Opened>(read(ArchiveV4JsonCodec().encode(syntheticV4()))).archive
        val keys = mutableSetOf<PhotoEnd>()
        for (version in 5..8) {
            val bytes = syntheticEnvironment(version)
            val archive = assertIs<OpenArchiveResult.Opened>(read(bytes)).archive
            assertEquals(version, archive.version)
            val owner = archive.entries.first()
            val data = assertNotNull(archive.environment)
            val snapshot = data.snapshots.getValue(owner.header.uuid)
            assertEquals("Lieu historique synthétique", snapshot.site.name)
            assertEquals("Favori renommé", data.places.sites.single().name)
            assertEquals(12.0, snapshot.line!!.orientation!!.degrees)
            assertEquals(18.0, snapshot.orientation!!.degrees)
            assertEquals(if (version == 8) 15.0 else null, snapshot.orientation!!.reading?.magneticDegrees)
            assertEquals(if (version >= 6) 2 else 0, data.observations[owner.header.uuid].orEmpty().size)
            assertEquals(if (version >= 7) 2 else 0, data.estimates[owner.header.uuid].orEmpty().size)
            assertNull(data.snapshots[archive.entries.last().header.uuid])
            assertEquals(baseline.sessions, archive.sessions)
            val analysis = owner.analysis().getOrThrow()
            assertEquals(baseline.entries.first().analysis().getOrThrow().summary, analysis.summary)
            val comparison = ArchiveComparison(baseline.entries.first(), owner).analyze()
            assertEquals(RepeatedSessionUuid.EQUAL_CONTENT, comparison.repeatedUuid)
            assertTrue(comparison.groups.isNotEmpty() && comparison.groups.all { it.left.group == it.right.group })
            val key = archive.photoEnd(owner.header.uuid, analysis.ends.first().end.uuid)
            assertEquals(bytes.sha256(), key.archiveHash)
            assertTrue(keys.add(key))
        }
        assertEquals(4, keys.map { it.archiveHash }.distinct().size)
    }

    @Test fun weatherPresentationPreservesZeroUnknownScopeAndSource() {
        val archive = assertIs<OpenArchiveResult.Opened>(read(syntheticEnvironment(8))).archive
        val env = assertNotNull(archive.environment)
        val session = archive.entries.first()
        val end = session.analysis().getOrThrow().ends.first().end
        val observations = env.observations.getValue(session.header.uuid)
        val observed = observations.first().describe(mapOf(end.uuid to end.index))
        for (value in listOf("volée 1", "0.0 m/s", "rafales · valeur inconnue", "indéfinie (calme)",
            "0.0 °C", "aucune observée", "quantité · valeur inconnue")) assertContains(observed, value)
        assertContains(observations.last().describe(emptyMap()), "séance entière")
        assertContains(observations.last().describe(emptyMap()), "variable")
        val estimates = env.estimates.getValue(session.header.uuid)
        val estimate = estimates.first().estimate.describe()
        for (value in listOf("Estimation modélisée · Open-Meteo", "Maille · inconnue", "modèle identifié · inconnu",
            "0.0 mm", "900 s", "hauteur · 10.0 m")) assertContains(estimate, value)
        assertContains(estimates.last().estimate.describe(), "Prévision · Source synthétique")
        val orientation = env.snapshots.getValue(session.header.uuid).orientation.describe()
        assertContains(orientation, "18.0° · nord magnétique")
        assertContains(orientation, "15.0° magnétiques")
    }

    @Test fun twoDocumentsOfSameVersionWithOnlyWeatherDifferencesHaveIndependentPhotoKeys() {
        val original = syntheticEnvironment(8).decodeToString()
        val revised = original.replaceFirst("\"temperatureC\": 0.0", "\"temperatureC\": 1.0")
        assertNotEquals(original, revised)
        val a = assertIs<OpenArchiveResult.Opened>(read(original.encodeToByteArray())).archive
        val b = assertIs<OpenArchiveResult.Opened>(read(revised.encodeToByteArray())).archive
        val session = a.entries.first()
        val endId = session.analysis().getOrThrow().ends.first().end.uuid
        assertEquals(a.sessions, b.sessions)
        assertNotEquals(a.photoEnd(session.header.uuid, endId), b.photoEnd(session.header.uuid, endId))
        assertEquals(0.0, a.environment!!.observations.getValue(session.header.uuid).first().temperatureC)
        assertEquals(1.0, b.environment!!.observations.getValue(session.header.uuid).first().temperatureC)
    }

    @Test fun invalidMetadataAroundValidSportNeverReplacesAnOpenArchive() {
        val accepted = assertIs<OpenArchiveResult.Opened>(read(syntheticEnvironment(8)))
        val workspace = ArchiveWorkspace(primary = accepted.archive)
        for ((version, from, to) in listOf(
            Triple(5, "\"latitude\": 0.0", "\"latitude\": 91"),
            Triple(6, "\"meanMps\": 0.0", "\"meanMps\": -1"),
            Triple(7, "\"intervalSeconds\": 900", "\"intervalSeconds\": null"),
            Triple(8, "\"quality\": \"HIGH\"", "\"quality\": \"UNKNOWN\""),
            Triple(8, "\"magneticDegrees\": 30.0", "\"magneticDegrees\": 30, \"magneticDegrees\": 31"),
            Triple(7, "\"schemaVersion\": 7", "\"schemaVersion\": 9"),
        )) {
            val valid = syntheticEnvironment(version).decodeToString()
            val edited = valid.replaceFirst(from, to)
            assertNotEquals(valid, edited)
            val rejected = assertIs<OpenArchiveResult.Rejected>(read(edited.encodeToByteArray()))
            assertSame(accepted.archive, workspace.afterOpen(ArchiveSlot.A, rejected).primary)
        }
    }
}
