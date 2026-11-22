# ADR 007 — Statistiques globales et heatmaps D2f

**Statut** — proposé dans D2f.

## Portée

L’explorateur reprend la sélection, les filtres et les origines de l’[ADR 006](006-explorateur-statistique-d2e.md).
Chaque portée regroupe une archive, une configuration exacte (profil et édition
compris) et un statut de volée. Desktop appelle séparément
`calculateSelectionGrouping` et `calculateSpatialDistribution` pour chaque portée.
La progression utilise aussi les mesures individuelles retournées par le cœur.
Deux archives compatibles restent deux résultats, avec leur nom et leurs
effectifs. Un UUID commun reste signalé par l’audit D2e, sans déduplication
ni agrégation entre archives.

Le gitlink et le fichier de contrôle épinglent
[`ca851ec5e2adf06d10aee4c6c56bf6819d2a7687`](https://github.com/LounaMaili/LMarchery/commit/ca851ec5e2adf06d10aee4c6c56bf6819d2a7687)
([PR Android #62](https://github.com/LounaMaili/LMarchery/pull/62), ADR 056).
Les archives V1 à V4 restent ouvertes en lecture seule. Les positions sont
celles enregistrées après repositionnement. Les annulations sont exclues.
Le filtre M porte sur la décision finale et conserve les M actifs par défaut.
Les mesures géométriques et les scores finaux gardent leurs propres effectifs.

## Indicateurs de groupement

- Nuage global — chaque impact retenu a le même poids. Le centre est le
  couple (x, y) moyen. Le décalage mesure sa distance à l’origine du blason.
  Le rayon moyen est mesuré autour de ce centre, avec les écarts-types
  horizontal et vertical. Le diamètre est la distance maximale entre deux
  impacts du nuage.
- Moyennes par volée — chaque volée contributrice a le même poids. Une volée
  avec au moins un impact contribue au centre moyen et aux distances des
  centres à l’origine. Une volée avec au moins deux impacts contribue aux
  moyennes des rayons et des diamètres. Les deux nombres de contributeurs
  sont affichés à côté du nombre de volées sélectionnées et d’impacts retenus.
- Le centre est indisponible sans impact et la dispersion demande au moins
  deux impacts. Deux impacts coïncidents peuvent donner un diamètre de zéro.
  Les rayons de blason, centimètres et millimètres utilisent les conversions
  du cœur pour le profil nominal. « — » indique une valeur indisponible.

## Carte et répartition

- Les grilles carrées proposées sont 8, 16, 32 et 64 cellules par axe,
  avec 16 par défaut. Le blason de la configuration donne le fond et le
  contour de la carte. Le repère va vers la droite en x et vers le bas en y.
- L’utilisateur choisit les impacts réels, la heatmap ou leur superposition.
  Les couleurs progressent du fond clair au maximum de la légende. A et B
  partagent la résolution, la métrique, la palette et le maximum des deux
  cartes lorsque les portées sont compatibles. Une cellule se consulte à
  la souris ou au clavier avec les flèches après prise de focus.
- Les cellules reçoivent les valeurs du cœur. La fréquence est un comptage.
  Le pourcentage rapporte ce compte à tous les impacts retenus de l’archive,
  y compris hors blason. La densité observée est le compte par rayon de
  blason carré, calculé sur l’aire rectangulaire entière de la cellule,
  même au bord. La peinture est découpée au cercle et utilise la valeur
  brute de la cellule, sans lissage.
- Les impacts hors du blason ne contribuent à aucune cellule. Ils restent
  comptés dans le total et les répartitions directionnelles. Ils conservent
  leurs coordonnées sur le dessin. Un champ élargi aide à les examiner et
  le panneau compte ceux qui restent hors cadre.
- Les axes répartissent gauche, axe, droite et haut, axe, bas. Les huit
  secteurs de 45° partent de la droite dans le sens horaire. L’origine a
  sa propre catégorie. Les axes, secteurs et compteurs intérieur/extérieur
  rapportent leurs pourcentages à tous les impacts retenus. Une carte de
  moins de dix impacts dans le blason affiche une indication de faible
  effectif. Ce seuil est un repère de lecture.

## Exécution et limites

L’action **Analyser** lance les agrégats et la grille initiale hors du fil
d’affichage. La première demande d’une autre résolution calcule ses grilles
sur ce même principe et les met en cache pour la sélection appliquée. Le
Canvas réutilise les positions et les valeurs. L’unité, la métrique affichée,
le mode et la palette restent des choix de présentation. Les comparaisons
à la fenêtre minimale empilent les deux cartes avec défilement vertical.

Le lot couvre les grilles brutes et les répartitions directionnelles. La
recette interactive Windows et le paquet MSI restent à qualifier séparément
de la CI. Voir la [recette D2f](../validation-desktop.md#recette-d2f).
