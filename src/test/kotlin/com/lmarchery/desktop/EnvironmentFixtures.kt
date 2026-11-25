package com.lmarchery.desktop

import com.lmarchery.core.export.*
import com.lmarchery.core.model.place.*
import com.lmarchery.core.model.weather.*
import com.lmarchery.core.scoring.archive.v5.DomainArchiveV5
import com.lmarchery.core.scoring.archive.v6.DomainArchiveV6
import com.lmarchery.core.scoring.archive.v7.DomainArchiveV7

/** Constructed for the tests. Coordinates (0,0) are deliberately unrelated to a real session. */
internal fun syntheticEnvironment(version: Int): ByteArray {
    val sport = syntheticV4()
    val session = sport.sessions.first()
    val date = session.createdAt
    fun id(n: Int) = "ee000000-0000-4000-8000-" + n.toString().padStart(12,'0')
    fun orientation(raw: Double, retained: Double) = if (version < 8)
        LineOrientation.manual(retained, NorthReference.TRUE_NORTH, 0.0, date)
    else LineOrientation(retained, NorthReference.MAGNETIC_NORTH, OrientationOrigin.SENSOR_CONFIRMED,
        confirmedAt = date, reading = CompassReading(raw, date.minusSeconds(2), CompassMethod.ROTATION_VECTOR, CompassQuality.HIGH))
    val site = ShootingSite(id(1), "Lieu historique synthétique", "Instantané", GeoPosition(0.0, 0.0))
    val line = ShootingLine(id(2), site.uuid, "Ligne adoptée", orientation = orientation(10.0, 12.0))
    val places = ShootingPlaces(listOf(site.copy(name = "Favori renommé", position = null)),
        listOf(line.copy(name = "Ligne désactivée", active = false, orientation = orientation(30.0, 34.0))),
        listOf(SessionPlace(session.uuid, date, site, line, orientation(15.0, 18.0))))
    val v5 = DomainArchiveV5(sport, places)
    if (version == 5) return ArchiveV5JsonCodec().encode(v5)
    val obs = WeatherObservation(id(3), session.uuid, WeatherScope(listOf(session.ends.first().uuid)),
        date, date, meanMps = 0.0, temperatureC = 0.0, rain = RainReport.NO_RAIN)
    val v6 = DomainArchiveV6(v5, listOf(obs, obs.copy(uuid = id(4), scope = WeatherScope(), meanMps = null,
        variableWind = true, rain = null)))
    if (version == 6) return ArchiveV6JsonCodec().encode(v6)
    val estimate = WeatherEstimate("Open-Meteo", EstimateKind.PROVIDER_ESTIMATE, "best_match", null,
        date, null, date, 900, WeatherPoint(0.0, 0.0), null, 10.0, 2.0, 0.0, null, null, null, 0.0)
    val v7 = DomainArchiveV7(v6, listOf(SessionEstimate(id(5), session.uuid, estimate),
        SessionEstimate(id(6), session.uuid, estimate.copy(provider = "Source synthétique", kind = EstimateKind.FORECAST,
            validAt = date.plusSeconds(3600), grid = WeatherPoint(0.0, 0.0)))))
    return when (version) {
        7 -> ArchiveV7JsonCodec().encode(v7)
        8 -> ArchiveV8JsonCodec().encode(v7)
        else -> error("Version de fixture inattendue")
    }
}
