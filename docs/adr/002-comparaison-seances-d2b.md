# ADR 002 — Comparer deux séances de la même archive

Statut proposé pour D2b.

## Décision

La comparaison part de deux séances distinctes du graphe accepté par le lecteur
V1 à V4. Les choix appartiennent à l’archive courante et sont réinitialisés lors
d’une nouvelle ouverture. Les deux séances restent consultables et chaque barre
de progression ouvre la volée et son blason. L’archive reste en lecture seule.

Une paire compare les groupes que le moteur JVM a construits à partir des
configurations effectivement enregistrées. La compatibilité suit l’égalité
structurelle de `EndConfiguration`, selon les critères suivants.

- Le `TargetType` complet correspond, avec son identité, ses valeurs et sa
  géométrie, ses zones et leurs couleurs, son diamètre et son anneau X.
- L’édition réglementaire correspond exactement. Deux valeurs absentes sont
  compatibles si le reste de la configuration correspond. L’interface affiche
  « non déclarée » et la comparaison reste descriptive.
- La distance, le mode et le nombre de flèches, le cadre salle ou extérieur et
  le mode de score correspondent.

Deux profils de même nom ou diamètre peuvent donc relever de groupes distincts.
Une séance mixte s’analyse paire par paire. Les configurations sans
correspondance restent identifiables. Si un seul groupe existe de chaque côté et
qu’ils diffèrent, `compareEndConfigurations` indique les champs en cause. Une
séance sans volée ne contribue à aucun groupe. Les configurations initiales sans
volée enregistrée ne constituent pas des observations.

## Indicateurs et progression

`ScoringBreakdown` fournit les valeurs exactes `Long`, les nombres de volées et
de flèches et les ratios. Le Desktop affiche le nombre de scores finaux égaux à
10 en parcourant les impacts actifs validés, comme dans le résumé D2a. Les
compteurs 9, X et M proviennent du cœur. X compte aussi dans sa valeur numérique.
Le moteur utilise les scores finaux et exclut les impacts annulés. Les totaux
restent descriptifs, avec le volume réellement pris en compte dans chaque séance.

| Indicateur validé | Dénominateur |
|---|---|
| Moyenne par flèche | Nombre de flèches actives des volées validées, M inclus |
| Moyenne par volée | Nombre de volées validées, y compris les vides |
| Pourcentage actif | Maximum des flèches actives des volées validées, somme des plafonds du cœur |
| Pourcentage capacité (FIXED) | Maximum sur les places déclarées des volées validées, somme des capacités du cœur |

En FREE, la capacité coïncide avec le maximum actif. En FIXED, les deux plafonds
sont affichés par séance. Une division sans dénominateur donne `—`. Les ratios de
session utilisent les sommes des scores et des plafonds du groupe pour chaque
séance. Les pourcentages d’une volée utilisent son propre maximum actif. Aucun
maximum planifié ni résultat réglementaire global n’est déduit.

Les deux pistes de progression partagent l’échelle 0–100 % et l’index de volée
archivé. Une volée absente, une volée vide et un résultat réellement à 0 % restent
distincts. Les volées provisoires figurent avec leur statut et couleur propres,
et leurs totaux apparaissent dans un bloc dédié. Les statistiques validées
portent uniquement sur les volées validées de la configuration choisie.
