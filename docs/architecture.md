# Architecture initiale — LMarchery Desktop

**Statut D1 à D3c.** Le lecteur Desktop présente les blasons, les traces, la progression, les comparaisons et les sélections historiques. Les vues de groupement consomment le moteur JVM partagé. Les photos sont conservées dans l’espace privé Desktop.

## Objectif produit

Application Linux et Windows dédiée à la consultation, l'analyse et à terme à l'accompagnement d'un archer par un coach. Android conserve le rôle de saisie, de caméra et de stockage primaire pendant la séance. Le desktop peut rester fermé ou déconnecté : la saisie Android doit toujours continuer sans latence supplémentaire.

## Architecture D1

- `Main.kt` contient la fenêtre Compose, le sélecteur de fichiers du JDK et la navigation dans la sauvegarde. La lecture et les calculs s’effectuent hors du fil d’affichage.
- `ArchiveReader.kt` limite la lecture à 16 Mio, ouvre les fichiers ordinaires en lecture seule et appelle `ArchiveDocumentDecoder`. Celui-ci sélectionne le codec strict publié et vérifie tout le graphe avant de le présenter. Un fichier vide ou invalide produit un diagnostic avec le code et le chemin du codec. Un document valide sans séance produit une liste vide.
- `SessionAnalysis.kt` prépare la présentation à partir des agrégats métier immuables. Il conserve les objets d’origine, y compris les profils complets, les dates civiles, les décisions et les traces. Les codes et chemins techniques restent disponibles dans les diagnostics.
- La sélection et les archives acceptées sont conservées en mémoire. L’application n’a besoin ni de base de données ni de réseau pour consulter une sauvegarde. Le sélecteur ouvre un fichier à la demande de l’utilisateur.

## Vues D2

`VisualAnalysis.kt` isole la projection et la sélection des impacts ainsi que la
répartition des décisions finales validées. `AnalysisPanels.kt` dessine le profil
exact, rend les annulations/repositionnements consultables et affiche la progression
par configuration. Les totaux et pourcentages proviennent toujours du cœur partagé.
Les tests de rendu Compose s'exécutent hors écran, sans ajout de bibliothèque.
Voir [ADR 001](adr/001-vues-analyse-d2.md) pour le cadrage, les dénominateurs et les
limites de l'historique.

`SessionComparison.kt` associe les groupes du moteur par configuration exacte.
`ComparisonScreen.kt` affiche la portée et les dénominateurs des résultats, puis
aligne les deux progressions par index. Les actions ouvrent la séance ou la
volée d’origine. Voir [ADR 002](adr/002-comparaison-seances-d2b.md).
`ArchiveWorkspace.kt` conserve deux instantanés acceptés et rattache chaque
séance à son archive. Voir [ADR 004](adr/004-comparaison-archives-d2c.md) pour
l’identité des séances et les effets d’une erreur de chargement.
`SessionGroupings.kt` indexe les séries du moteur pour une séance dans
son archive. `GroupingPanels.kt` affiche les mesures, les effectifs et les
progressions sur une échelle commune en comparaison. Voir
[ADR 005](adr/005-integration-groupements-d2d.md).

`StatisticsExplorer.kt` projette les volées sélectionnées à partir de leur
provenance et des agrégats du cœur. `ExplorerScreen.kt` conserve séparément
les critères en préparation et le dernier résultat. Voir
[ADR 006](adr/006-explorateur-statistique-d2e.md).

`ExplorerGlobalResults.kt` affiche les mesures du nuage et les moyennes par
volée, par archive, configuration et statut. `ExplorerHeatmap.kt` dessine
les cellules du moteur sur le blason exact et partage l’échelle de la
métrique entre les archives compatibles. Les calculs sont déclenchés sur
demande, en dehors du fil d’affichage. Voir
[ADR 007](adr/007-statistiques-globales-heatmaps-d2f.md).

`ExplorerZoneDistribution.kt` affiche l’histogramme et le tableau par zone.
Les effectifs et pourcentages proviennent du moteur pour chaque archive. Voir
[ADR 008](adr/008-presentation-zones-blason-d2g.md).

## Cœur partagé et reproductibilité

D1 part de la tête `a3d71d58c1ed83f3136f6cfadb8cd9230727ea86` de la [PR Desktop #1](https://github.com/LounaMaili/LMarchery-Desktop/pull/1). Le sous-module `shared/lmarchery` et `gradle/lmarchery-core.ref` fixent le cœur à
[`0a1a5ccb2c7f788b3e07a546b86b816194441f25`](https://github.com/LounaMaili/LMarchery/commit/0a1a5ccb2c7f788b3e07a546b86b816194441f25), qui expose le groupement, les répartitions spatiales et les effectifs par zone dans `core:scoring`.
Gradle vérifie le commit et l’état des trois modules. Le build inclut leurs scripts et sources d’origine en JVM, écrit ses produits sous `build/shared` et inscrit le SHA dans la version des JAR. Le projet Desktop utilise ses propres paramètres Gradle. Les projets Android, Room, les manifests et le SDK restent hors du build. Une mise à niveau se fait en changeant ensemble la référence de sous-module et le fichier de contrôle, puis en relançant les tests croisés. Une publication Maven versionnée pourra remplacer la compilation locale si le cœur devient un artefact distribué.

Le build D1 utilise le JDK Temurin 21, [Gradle 8.10.2](https://docs.gradle.org/8.10.2/userguide/compatibility.html), [Kotlin 2.0.21](https://github.com/JetBrains/kotlin/releases/tag/v2.0.21), [Compose Multiplatform 1.7.3](https://github.com/JetBrains/compose-multiplatform/releases/tag/v1.7.3), coroutines Swing 1.9.0 et Gson 2.13.2 hérité de l’export. Le wrapper garde le checksum de distribution. Compose utilise le paquet natif de l’hôte. Les formats RPM/DEB et MSI relèvent de la distribution sur leurs systèmes respectifs.

Les composants Kotlin, Compose, Gradle et Gson publient des termes Apache 2.0, avec des notices séparées pour les éléments réemployés. Skiko publie ses termes et sa pile native inclut Skia avec ses propres notices. Aucun fichier de licence n’est présent dans l’arbre LMarchery épinglé. Le réemploi local suit l’autorisation de ce lot. Avant toute distribution, préciser les droits sur le cœur LMarchery et inventorier les notices du JDK et des dépendances du paquet, y compris natives. [Kotlin](https://github.com/JetBrains/kotlin/blob/v2.0.21/license/LICENSE.txt) · [Compose](https://github.com/JetBrains/compose-multiplatform) · [Skiko](https://github.com/JetBrains/skiko/blob/master/LICENSE) · [Gson](https://github.com/google/gson/blob/gson-parent-2.13.2/LICENSE)

## Compatibilité des archives

| Format | Lecteur JVM appelé | Contenu préservé | Limite de la version |
|---|---|---|---|
| V1 | `ArchiveJsonCodec.decodeVersioned` | Séances homogènes, profils exacts, jugements, traces et références éventuelles | Catalogue absent. La configuration est celle de la séance. |
| V2 | `ArchiveJsonCodec.decodeVersioned` | V1 et catalogue arcs/flèches, y compris vide | Une référence sans fiche reste opaque. Séances homogènes. |
| V3 | `ArchiveV3JsonCodec` | Catalogue, profils complets et éditions, séances historiques ou configurables, réglages effectifs et origine de chaque volée | Le format précède les preuves d’annulation. |
| V4 | `ArchiveV4JsonCodec` | V3 et preuves d’annulation, avec conservation des impacts, décisions et traces d’origine | Les impacts annulés restent consultables et sont exclus des statistiques actives. |
| V5 | `ArchiveV5JsonCodec` | Sport V4, catalogue de lieux/lignes et instantanés de séance | Relevés météo absents du format. |
| V6 | `ArchiveV6JsonCodec` | V5 et relevés météo manuels de séance ou de volées | Estimations absentes du format. |
| V7 | `ArchiveV7JsonCodec` | V6 et estimations ou prévisions attribuées | Orientations manuelles. |
| V8 | `ArchiveV8JsonCodec` | Sport V4, lieux, météo et mesures magnétiques d’origine avec confirmation | Médias et calibrations conservés localement. |

La version JSON, l’empreinte du document et la portée sportive sont conservées séparément. [ADR 012](adr/012-archives-v5-v8.md)

Les versions inconnues, les documents malformés et les graphes contradictoires sont refusés. Les archives ne contiennent pas de photos. D1 affiche les références de matériel d’une séance et leur nom si la fiche existe. Les fiches complètes et les profils non référencés restent dans le graphe consulté. Leur écran d’inventaire est prévu après D1.

## Statistiques et suites

D1 présente score, volées et flèches actives par statut, moyennes par flèche et volée validées, compteurs 10, 9, X, M et flèches au maximum du profil. Les calculateurs historiques fournissent les indicateurs validés des V1/V2 lorsque leur total tient dans un Int. Les profils personnalisés aux scores plus élevés utilisent les totaux Long vérifiés du moteur contextualisé. Pour leurs maxima enregistrés et leurs volées provisoires, le moteur contextualisé reçoit la configuration homogène déclarée par la séance. Cette affectation sert au calcul, sans fabriquer de capture ni d’origine. V3 à V8 utilisent `summarizeConfiguredSession` et les configurations effectivement enregistrées. Les sommes utilisent les décisions finales. X reste un indicateur.

- En FIXED, la capacité correspond au nombre déclaré de places multiplié par le maximum du profil pour chaque volée enregistrée de la portée.
- En FREE, la capacité correspond au maximum des flèches actives présentes dans la portée. Pour FIXED, ce maximum est affiché séparément.
- Le pourcentage correspond aux flèches actives des volées validées. Le nombre de volées prévues est un attribut affiché, distinct de ce dénominateur.
- Une séance hétérogène sépare ses configurations exactes. Les sommes globales sont descriptives. Les maximums et pourcentages sont contextualisés par groupe.
- La progression D2 réutilise les `SessionSource`, `EndReading` et le graphe accepté par configuration exacte. La comparaison s’appuie sur ces mêmes résultats par configuration. Pour les groupements, les `EndScoringContext` de `SessionAnalysis.summary.ends` alimentent le moteur dans une série par configuration exacte et statut.

## Photos et données associées

Le cadrage D3 propose un espace local privé avec fichiers binaires séparés et
associations liées à l’empreinte de l’archive sportive. La calibration manuelle
part du profil exact de la volée et conserve les repères pour la réouverture.
Le lecteur V1 à V8 continue d’utiliser le moteur JVM épinglé. L’image, la
calibration, les annotations et les décisions sportives ont des responsabilités
distinctes. Voir l’[ADR 009](adr/009-photos-calibration-manuelle-d3.md) pour la
portabilité, les bornes de décodage et les conditions du redressement.

L’éditeur D3b passe au calcul géométrique indépendant les repères de la photo
orientée. Le lecteur régional fournit des pixels bornés et leur position dans
l’original. Le stockage privé v2 rattache la révision à l’association et à
l’empreinte de l’image. [ADR 010](adr/010-calibration-photo-d3b.md)
D3c organise les vues de chaque volée dans l’index privé v3. Chaque vue possède ses propres repères, sa calibration et un affichage facultatif des impacts actifs archivés. [ADR 011](adr/011-vues-et-annotations-photo.md)


## Connexion temps réel — phase ultérieure

Architecture candidate : **desktop hôte local de session**, Android client opt-in, découverte/appairage utilisateur, authentification mutuelle ou jetons courts à portée limitée, transport chiffré lorsqu'exposé au-delà d'un contexte local de confiance, révocation et contrôles de consentement du coach.

- Les événements envoyés sont durables, versionnés et identifiés ; accusés de réception/idempotence, reprise depuis curseur et retransmission après coupure.
- Les mises à jour en direct n'exécutent aucune écriture Android et n'attendent jamais le serveur pour valider une flèche.
- Les photos : miniature asynchrone puis image pleine taille à la demande, limite mémoire, backpressure. Aucun streaming vidéo requis pour le premier jalon.
- Les révisions concurrentes entre appareils nécessiteront un contrat dédié et ne seront pas résolues en choisissant le timestamp le plus récent.
- Éviter exposition publique, ports ouverts automatiquement, télémétrie ou cloud imposé.

## Critères de validation initiaux

Fedora KDE, lancement de l’application, import V1 à V8 sur fixtures synthétiques, vérification des mêmes scores et décisions que le cœur, refus des archives incompatibles et conservation du fichier original. La CI Desktop exécute les tests et construit une distribution Linux/Windows, puis reconstruit les JAR hors ligne. Son résultat doit être vérifié sur chaque SHA. La recette graphique Windows et les mesures sur des volumes représentatifs restent à qualifier. Voir [validation-desktop.md](validation-desktop.md).

Voir [roadmap.md](roadmap.md).
