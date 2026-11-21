# ADR 006 — Explorateur statistique en lecture seule

Statut proposé pour D2e. Android assure la saisie et le bilan de séance.
L’explorateur Desktop assemble des sélections historiques à partir des archives
déjà ouvertes et des projections du cœur épinglé par l’[ADR 005](005-integration-groupements-d2d.md).

## Sélection et calcul

Une sélection porte sur des séances entières ou sur un ensemble d’identifiants
de volée par séance et par instantané. Les bornes de période sont inclusives et
s’appliquent à la date civile enregistrée de la séance. Une borne vide est
ouverte. La configuration exacte et le statut filtrent les volées, y compris
dans une séance mixte. Retirer un filtre rend à nouveau disponibles les choix
qu’il masquait.

**Analyser** lance le calcul sur les seules volées retenues, hors du fil
d’affichage. Les résultats conservent les critères appliqués. L’unité et la
mesure du graphique sont des réglages de présentation. Les valeurs du dernier
calcul restent consultables pendant la préparation d’une autre sélection.
Desktop lit les fichiers avec le lecteur V1 à V4 existant.

`summarizeConfiguredEnds` fournit le score actif final et son plafond pour
chaque volée. `calculateEndGrouping` fournit les mesures géométriques et
`measurementsIn` leurs conversions nominales. Le filtre M s’applique au
groupement, selon la décision finale. Les annulations sont écartées des deux
mesures actives. La volée d’origine donne accès aux décisions, repositionnements
et annulations. Une mesure indisponible est représentée par « — ».

## Lecture des séries et des recoupements

Une série partage la configuration complète, le statut et la politique M.
Elle suit les instants enregistrés des séances et les index des volées.
Les archives restent sur des bandes distinctes, avec une échelle commune pour
la mesure de cette série. Les effectifs de séances et de volées sont présentés
par archive. Chaque carte ouvre la volée dans son instantané.

Lorsque les deux archives participent à une sélection, Desktop indique les UUID
de séance communs. Pour un UUID de volée commun, il distingue le contenu égal
dans la même version et la même séance, le contenu divergent, et le recoupement
indéterminé entre versions ou rattachements. La comparaison porte sur la volée,
sa configuration et sa capture lorsqu’elle existe. Un UUID d’impact commun sous
une autre volée ou séance est signalé à part. Le contrôle porte sur les impacts
archivés des volées retenues, annulations comprises. Des UUID différents laissent
la relation indéterminée. L’explorateur conserve les deux provenances dans tous
les cas et donne des compteurs distincts.

## Contrat à proposer au cœur pour des agrégats futurs

La progression D2e expose les valeurs individuelles en ordre chronologique.
Une moyenne des centres, une moyenne des diamètres et un diamètre global
correspondent à trois mesures distinctes. Avant d’en exposer une, proposer
dans `core:scoring` une API JVM pure avec les éléments suivants.

- Entrées par volée contextualisée, identité vérifiée dans une portée de calcul,
  même configuration et statut, politique M explicite, sélection et provenance
  déterminées avant l’appel.
- Position moyenne des groupements avec poids indiqué, effectifs et unités.
  Des poids égaux par volée et par impact donnent deux indicateurs distincts.
- Dispersion globale calculée sur les impacts admissibles et décrite comme
  telle, avec le nombre de volées, d’impacts et les règles d’indisponibilité
  explicites. Une moyenne des diamètres par volée garderait son propre intitulé
  et son dénominateur.

Le cœur et ses tests devront valider cette API avant son utilisation dans une vue
Desktop. Un score géométrique, une calibration photo ou une identification de
doublons par ressemblance demanderaient des contrats distincts.

## Préférences et données futures

Le brouillon, l’unité et la mesure sont conservés en mémoire tant que les mêmes
instantanés sont chargés. Des préréglages locaux pourraient enregistrer plus
tard une politique M, une unité, une mesure et une préférence de statut dans
les réglages Desktop. Une persistance de sélection nominative demanderait
une décision dédiée sur la confidentialité, l’identification et l’invalidation
des archives.

Les contrats Android de lieux, de lignes orientées et d’observations météo
facultatives pourront fournir des filtres par lieu et observation, puis une
lecture des performances par rapport à la direction du vent fournie par le
cœur. L’analyse devra indiquer la couverture des observations et leur période
de validité. Une sélection sans observation conserve ses statistiques habituelles.
Les identités versionnées de flèches physiques permettront des séries par flèche
après validation de leur provenance et des configurations compatibles. L’UUID
d’un impact identifie le tir enregistré. Les champs de ces futurs filtres
relèvent des ADR et formats versionnés Android.
