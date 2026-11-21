# ADR 003 — Proposition pour les groupements et la dispersion

Proposition initiale reprise par le
[contrat du moteur partagé](https://github.com/LounaMaili/LMarchery/blob/78c08b629ec98b73706a859cc3707d4b808f40da/docs/adr/051-groupements-et-dispersion.md)
et déclinée dans l’[ADR 005 Desktop](005-integration-groupements-d2d.md).

## État du cœur lors de la proposition

Audit des sources JVM `core:model`, `core:scoring` et `core:export` au commit
`26e8f42d83ea5abe4476973f5613e8d7e401f191`. Le modèle fournit `NormalizedPoint`,
`TargetType.diameterCm`, les décisions et traces d’impact, et `End.activeImpacts`.
La géométrie partagée calcule déjà la distance radiale d’un point au centre du
blason. Les agrégats `MixedScoreSummary` et `ScoringTotals` traitent les scores
et les volumes. Aucune API de centre de groupement, de dispersion axiale, de
rayon moyen ou de diamètre de nuage n’est disponible à ce SHA.

## Contrat proposé

Exposer dans `core:scoring` une fonction pure qui accepte des volées
contextualisées et renvoie des résultats par configuration exacte et par statut.
Réutiliser `EndScoringContext`, l’ordre canonique des volées et les profils
complets. Le résultat par volée porte son index et son identité. Toute vue
agrégée indique le nombre d’impacts retenus, le nombre de M retenus ou écartés,
le statut et la politique de filtre. Les résultats par statut restent séparés.
Le Desktop affiche les valeurs renvoyées par le cœur et les relie au blason.

| Mesure | Méthode, en unités de rayon |
|---|---|
| Centre moyen | Moyennes arithmétiques des coordonnées x et y des points retenus |
| Décalage du centre | Vecteur du centre du blason au centre moyen, avec norme euclidienne |
| Dispersion horizontale et verticale | Écarts-types de population par axe (racine de la moyenne des écarts quadratiques au centre moyen) |
| Rayon moyen | Moyenne des distances euclidiennes au centre moyen |
| Diamètre | Plus grande distance euclidienne entre deux points retenus |
| Régularité | Série des mesures par volée, ordonnée par index, avec effectifs et valeurs absentes |

Le point courant archivé participe à la mesure. Les positions historiques sont
accessibles comme preuves. Le score final, la décision manuelle et sa provenance
restent attachés à l’impact. Une correction de score ne modifie pas sa position
et la géométrie ne sert pas à réattribuer un score.

- Exclure systématiquement les annulations via `End.activeImpacts`.
- Proposer d’inclure par défaut tous les M actifs positionnés. Les coordonnées
  hors blason restent à leur place. Un filtre explicite « sans M » utilise la
  décision finale `isMiss`, y compris pour un M décidé à l’intérieur du blason.
  Documenter le filtre et comparer seulement des résultats ayant le même filtre.
- Pour zéro point, seul l’effectif vaut zéro. Pour un point, le centre et le
  décalage sont définis. La dispersion, le rayon moyen et le diamètre restent
  absents tant qu’il y a moins de deux points. Pour plusieurs points coïncidents,
  ces trois mesures valent zéro. Signaler l’effectif insuffisant dans l’affichage.
- Présenter le centrage (centre moyen et décalage) et la dispersion (écarts,
  rayon et diamètre) comme deux mesures distinctes. Un groupe serré peut être
  loin du centre du blason.
- Les axes suivent le repère enregistré, x vers la droite et y vers le bas.
  Calculer en `Double` sur des coordonnées finies. Conserver les valeurs en
  unités de rayon, avec `cm = valeur × (diameterCm / 2)` et `mm = cm × 10`.
  Appliquer l’arrondi à l’affichage. Comparer uniquement des configurations
  exactes, une politique de filtre et un statut identiques.
- Pour une série, afficher la mesure de chaque volée et son effectif. Une volée
  vide reste visible avec ses valeurs absentes. Un indicateur global de tendance
  ou de régularité demanderait un contrat de pondération distinct.

## Décisions retenues

Le cœur partagé inclut les M actifs par défaut et fournit un filtre par
décision finale. Il rend le centrage dès le premier impact et la dispersion
à partir du deuxième. Le diamètre repose sur l’enveloppe convexe et le
parcours des antipodes. La progression conserve les mesures descriptives de
chaque volée. Le jalon D2d épingle ce contrat et utilise ses conversions.
