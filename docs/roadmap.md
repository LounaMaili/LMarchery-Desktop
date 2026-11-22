# Feuille de route — Desktop

| Jalon | Livrable | Critère de sortie |
|---|---|---|
| D0 — Architecture | Contraintes produit, interfaces, stratégie de partage du moteur, protocole futur | Documents relus ; aucune dépendance à Android runtime |
| D1 — Lecteur hors ligne | Compose Desktop, ouverture JSON V1 à V4 et résumé de séance | Import strict, fidélité des statistiques, diagnostic et lancement Fedora |
| D2 — Analyse | Blasons et groupements, historiques détaillés, progression et comparaisons compatibles | Identité des calculs vérifiée contre le moteur LMarchery |
| D3 — Photos | Import et affichage de photos associées, métadonnées et calibration manuelle | Images redressées et annotations humaines, aucun score inventé |
| D4 — Live local | Appairage Android↔Desktop, livraison fiable des changements validés | Android reste fluide hors ligne ; reconnexion/idempotence testées |
| D5 — Vision | Détection candidate et validation humaine, groupements/avant-après | Aucune proposition algorithmique ne modifie le score sans confirmation |

## Décisions à ne pas anticiper

Ne pas annoncer de support Windows sans paquet réellement testé. Ne pas introduire de connexion obligatoire, compte ou cloud. Ne pas écraser les archives importées. Ne pas réimplémenter le moteur de score en desktop. Ne pas promettre de reconnaissance de flèches avant campagne de mesures réelles.

Les formats V3 et V4 couvrent les configurations par volée et, en V4, les annulations. Les photos restent une phase indépendante. Voir la [matrice des sauvegardes](architecture.md#compatibilité-des-archives).

Pour D2, commencer par l’affichage du blason de la volée et ses traces. Ajouter ensuite la progression d’une séance, puis les comparaisons entre configurations exactes. Qualifier le paquet Windows séparément.
