# ADR 008 — Présentation de la répartition par zones du blason

Statut proposé pour D2g. L’[ADR 007](007-statistiques-globales-heatmaps-d2f.md)
définit la présentation des heatmaps et des répartitions directionnelles.
L’[ADR 057 Android](https://github.com/LounaMaili/LMarchery/blob/87f69eca7ffcd7996b89b35565679421cd8499ff/docs/adr/057-repartition-geometrique-zones-blason.md)
définit les zones, les frontières exactes, le X et les dénominateurs.

## Calcul à la demande

`ExplorerArchiveGeometry` conserve le résultat de
`calculateTargetZoneDistribution` pour chaque archive d’une série. La
configuration exacte, le statut et le filtre M sont ceux de la sélection
appliquée. L’action **Analyser** prépare le résultat hors du fil d’affichage.
Le changement de résolution de la heatmap réutilise le résultat des zones.
Les contrôles de provenance et de recoupement suivent toujours l’ADR 006.
Les archives V1 à V4 restent ouvertes en lecture seule.

## Histogramme et tableau

La section **Répartition par zones du blason** suit les mesures et répartitions
directionnelles. Chaque ligne associe une barre à son nombre d’impacts et à
son pourcentage. Le tableau suit l’ordre centre–bord retourné par le
moteur, y compris les zones vides et les scores non consécutifs. Il affiche
les deux bornes radiales et ajoute une ligne **Hors blason**.

L’échelle des barres est linéaire et va de zéro au plus grand effectif parmi
ces catégories. A et B compatibles partagent cet axe et les lignes du tableau,
avec une barre identifiée par archive pour chaque catégorie. Chaque
pourcentage garde le dénominateur fourni par le cœur pour cette archive,
hors blason compris. À dénominateur nul, le tableau affiche zéro et « — ».
Les noms de fichiers et les effectifs des M et des annulations figurent dans
l’en-tête. Le X est affiché dans cet en-tête pour les profils qui l’activent
et son effectif est compris dans la zone centrale.

La section rappelle que les positions archivées déterminent les zones.
La géométrie exacte peut diverger du score calculé archivé au voisinage
immédiat d’une frontière. La progression reste le parcours d’accès aux
décisions finales et aux repositionnements.

Les lignes sont composées au défilement dans la liste des résultats. Les
provenances et les valeurs sont lisibles indépendamment de la couleur.
Voir la [recette D2g](../validation-desktop.md#recette-d2g).
