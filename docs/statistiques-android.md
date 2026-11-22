# Proposition Android — Résumé de la séance consultée

Étude sur [LMarchery Android à 26e8f42](https://github.com/LounaMaili/LMarchery/tree/26e8f42d83ea5abe4476973f5613e8d7e401f191).

## Ce qui existe déjà

| Parcours | Code métier et présentation actuels |
|---|---|
| Historique homogène | `SessionHistoryCard` affiche le score et le nombre de volées validées depuis `presentSessionScore`. `SessionScorePanel` présente les moyennes, les maxima du profil, 9, X et M via `summarizeSessionScore`. Son maximum de référence peut couvrir les volées prévues ou incluses dans l’archive. |
| Historique configurable | `SessionHistoryCard` affiche les sommes validée et provisoire. `ConfiguredSessionSummary` détaille les groupes exacts avec `presentConfiguredScore` et `summarizeConfiguredSession`. Les maxima de capacité et des flèches présentes y sont distincts. |
| Volée configurable | `ConfiguredEndCard` utilise `configuredEndScoringContext` et `calculateConfiguredEndScore` avec la capture effective. Il conserve le statut, les annulations et les traces. `EndScoreCard` utilise la présentation historique correspondante. |

Sources Android · [SessionScorePanels](https://github.com/LounaMaili/LMarchery/blob/26e8f42d83ea5abe4476973f5613e8d7e401f191/app/src/main/java/com/lmarchery/feature/sessions/SessionScorePanels.kt) · [ConfiguredSessionPanels](https://github.com/LounaMaili/LMarchery/blob/26e8f42d83ea5abe4476973f5613e8d7e401f191/app/src/main/java/com/lmarchery/feature/sessions/ConfiguredSessionPanels.kt) · [ADR 034](https://github.com/LounaMaili/LMarchery/blob/26e8f42d83ea5abe4476973f5613e8d7e401f191/docs/adr/034-scoring-par-volee-statistiques-mixtes.md)

## Interface proposée

Ajouter une action secondaire **Bilan de la séance** au menu d’une séance ou à sa fiche de consultation. Une feuille ou section accessible affiche une seule carte.

```text
Score validé                 48
3 volées · 6 flèches actives
Moyenne par flèche          8,0
10 : 2       X : 1       M : 1
Provisoire                   9
```

Pour une séance homogène, afficher éventuellement « 48 / 60 · flèches actives des volées validées » avec le maximum de cette portée issu du moteur partagé. En historique, réutiliser `presentSessionScore` pour les indicateurs validés. Donner un libellé plus précis au dénominateur calculé par l’adaptateur, sans reprendre le maximum de référence historique comme taux de réussite. En configurable, utiliser `presentConfiguredScore` et sa ventilation par statut. Si les configurations diffèrent, conserver le total descriptif et permettre d’ouvrir les résultats par configuration déjà disponibles. Une volée vide et une donnée indisponible gardent leur état explicite.

Une représentation brève des volées validées peut être étudiée après test d’utilité sur écran étroit. Les comparaisons historiques, les groupements et les tableaux détaillés restent des évolutions Desktop.
