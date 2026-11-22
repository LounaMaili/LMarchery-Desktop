package com.lmarchery.desktop

import com.lmarchery.core.model.session.EndConfiguration

/** Identifiers stay available in the profile details. The variants distinguish exact
 *  configurations whose names and declared settings are otherwise identical. */
internal fun configurationLabels(configurations: List<EndConfiguration>): Map<EndConfiguration, String> =
    configurations.distinct().groupBy { configuration ->
        val edition = configuration.regulatoryEdition
            ?.takeUnless { configuration.targetType.name.endsWith(" ($it)") }
            ?.let { " · édition $it" }.orEmpty()
        configuration.shortLabel() + edition
    }.flatMap { (label, matches) ->
        matches.mapIndexed { index, configuration ->
            configuration to if (matches.size == 1) label else "Variante ${index + 1} · $label"
        }
    }.toMap()
