package com.lmarchery.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ConfigurationLabelsTest {
    @Test fun `configuration labels distinguish exact profiles and editions without displaying UUIDs`() {
        val original = recipeArchive().sessions.first().initialConfiguration
        val otherId = original.copy(targetType = original.targetType.copy(uuid = "01234567-89ab-4def-8012-3456789abcde"))
        val otherFace = original.copy(targetType = original.targetType.copy(diameterCm = 80))
        val edition = original.copy(regulatoryEdition = "2026-01-27")
        val datedName = edition.copy(targetType = edition.targetType.copy(name = "${edition.targetType.name} (2026-01-27)"))
        val labels = configurationLabels(listOf(original, otherId, otherFace, edition, datedName, original))

        assertEquals(setOf(original, otherId, otherFace, edition, datedName), labels.keys)
        assertEquals(labels.size, labels.values.toSet().size)
        assertEquals("Variante 1 · ${original.shortLabel()}", labels.getValue(original))
        assertTrue(labels.getValue(edition).endsWith("édition 2026-01-27"))
        assertEquals(datedName.shortLabel(), labels.getValue(datedName))
        labels.forEach { (configuration, label) ->
            assertFalse(configuration.targetType.uuid in label)
            assertTrue(configuration.targetType.uuid in configuration.editionLabel())
        }
    }
}
