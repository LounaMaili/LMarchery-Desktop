# ADR 005 — Intégration Desktop du moteur de groupement

Statut proposé pour D2d. La [PR Android #59](https://github.com/LounaMaili/LMarchery/pull/59)
publie l’API de l’[ADR Android 051](https://github.com/LounaMaili/LMarchery/blob/78c08b629ec98b73706a859cc3707d4b808f40da/docs/adr/051-groupements-et-dispersion.md).
Le gitlink et le fichier de référence Desktop épinglent ensemble le commit
`78c08b629ec98b73706a859cc3707d4b808f40da`.

## Données et calcul

Desktop appelle `summarizeEndGroupings` avec les `EndScoringContext`
de `SessionAnalysis.summary.ends`. Les archives V1 et V2 suivent les
configurations homogènes déjà résolues par le lecteur. V3 et V4 conservent leurs
contextes effectifs. L’analyse reste une projection en lecture seule. Les
archives, scores finaux, repositionnements et décisions sont conservés.

Chaque instantané d’archive borne son cache à deux séances. Une séance mise
en cache mémorise ses séries calculées par politique M. Les calculs et la
préparation des comparaisons utilisent `Dispatchers.Default`. Sélectionner une
volée retrouve son résultat par UUID dans la séance courante. Changer d’unité
appelle `measurementsIn` à partir des résultats existants. Deux instantanés
sont traités par des appels distincts, même pour un UUID de séance ou de
volée commun.

L’interface utilise `GroupingMissPolicy.INCLUDE_MISSES` par défaut. Le filtre
explicite exclut les M identifiés par leur décision finale `isMiss`. Le cœur
écarte les annulations dans les deux politiques. Les coordonnées hors blason
restent dans les calculs et l’historique. Les cartes et le détail affichent
l’effectif retenu et les nombres de M inclus et exclus.

## Représentations

Sur le blason, un losange indique le centre moyen et un trait le décalage
depuis l’origine. Un contrôle facultatif affiche le cercle de rayon moyen.
Le calque suit le repère normalisé du blason. Les impacts se dessinent par-dessus
et gardent leur sélection et leurs traces. Les mesures hors cadre restent
disponibles dans le panneau numérique. Seule la longueur du diamètre maximal
est affichée.

Le panneau sépare le centrage (coordonnées, décalages et distance à l’origine)
de la dispersion (écarts-types de population par axe, rayon moyen et diamètre
maximal). Les unités sont le rayon du blason, le centimètre et le millimètre.
Les conversions du cœur utilisent le profil nominal et décrivent les points
archivés sur ce profil. La notation scientifique conserve les petites valeurs
non nulles à l’affichage. « — » représente une mesure absente, tandis que zéro
est une valeur disponible, notamment pour des impacts coïncidents.

## Progression et comparaison

La progression propose les sept mesures par volée. La série garde l’index,
le statut, l’effectif et la configuration exacte, y compris pour les volées
vides. Les barres utilisent une échelle descriptive par série et un repère
central pour les décalages signés. Le panneau de comparaison utilise une
échelle commune pour les deux séances. L’unité et le filtre s’appliquent
aux deux côtés. Seuls les groupes de configuration et de statut identiques
sont alignés par index. Un index manquant reste distinct d’une volée présente
avec une mesure indisponible. Les cartes ouvrent la volée dans son archive
d’origine. Le retour à la comparaison conserve la paire et les réglages
communs.

Ces séries décrivent les volées enregistrées. Un indice global de régularité,
une mesure photographique calibrée ou une comparaison entre configurations
différentes nécessitent chacun un contrat distinct.
