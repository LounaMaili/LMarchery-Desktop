# Feuille de route — Desktop

| Jalon | Livrable | Critère de sortie |
|---|---|---|
| D0 — Architecture | Contraintes produit, interfaces, stratégie de partage du moteur, protocole futur | Documents relus ; aucune dépendance à Android runtime |
| D1 — Lecteur hors ligne | Projet Gradle Kotlin/JVM + UI Compose Desktop minimal, ouverture JSON V1/V2 | Import strict, refus document invalide, tests automatisés Linux |
| D2 — Analyse | Liste des séances, blasons, volées, scores et historiques, comparaisons | Identité des calculs vérifiée contre le moteur LMarchery |
| D3 — Photos | Import et affichage de photos associées, métadonnées et calibration manuelle | Images redressées et annotations humaines, aucun score inventé |
| D4 — Live local | Appairage Android↔Desktop, livraison fiable des changements validés | Android reste fluide hors ligne ; reconnexion/idempotence testées |
| D5 — Vision | Détection candidate et validation humaine, groupements/avant-après | Aucune proposition algorithmique ne modifie le score sans confirmation |

## Décisions à ne pas anticiper

Ne pas annoncer de support Windows sans paquet réellement testé. Ne pas introduire de connexion obligatoire, compte ou cloud. Ne pas écraser les archives importées. Ne pas réimplémenter le moteur de score en desktop. Ne pas promettre de reconnaissance de flèches avant campagne de mesures réelles.

Le format JSON V1/V2 actuel transporte profils et séances ; V2 ajoute les fiches arcs/flèches mais pas les médias. Les séances à distance/blason variables par volée demanderont une évolution du contrat et des migrations propres à LMarchery.
