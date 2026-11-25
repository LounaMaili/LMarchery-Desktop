# Feuille de route — Desktop

| Jalon | Livrable | Critère de sortie |
|---|---|---|
| D0 — Architecture | Contraintes produit, interfaces, stratégie de partage du moteur, protocole futur | Documents relus ; aucune dépendance à Android runtime |
| D1 — Lecteur hors ligne | Compose Desktop, ouverture JSON V1 à V4 et résumé de séance | Import strict, fidélité des statistiques, diagnostic et lancement Fedora |
| D2 — Analyse | Blasons et groupements, historiques détaillés, progression et comparaisons compatibles | Identité des calculs vérifiée contre le moteur LMarchery |
| D3 — Photos | Association locale, calibration manuelle et réouverture des photos d’une volée | Photo redressée dans les conditions qualifiées, association retrouvée, décisions sportives préservées |
| D4 — Live local | Appairage Android↔Desktop, livraison fiable des changements validés | Android reste fluide hors ligne ; reconnexion/idempotence testées |
| D5 — Vision | Détection candidate et validation humaine, groupements/avant-après | Aucune proposition algorithmique ne modifie le score sans confirmation |

## Décisions à ne pas anticiper

Ne pas annoncer de support Windows sans paquet réellement testé. Ne pas introduire de connexion obligatoire, compte ou cloud. Ne pas écraser les archives importées. Ne pas réimplémenter le moteur de score en desktop. Ne pas promettre de reconnaissance de flèches avant campagne de mesures réelles.

Les formats V3 et V4 couvrent les configurations par volée et, en V4, les annulations. Les photos restent une phase indépendante. Voir la [matrice des sauvegardes](architecture.md#compatibilité-des-archives).

Le premier lot D2 affiche le blason exact, les impacts, les annulations, les
repositionnements et les décisions conservées. Il présente la progression des
volées et un histogramme des scores finaux validés, séparés par configuration exacte.
D2b compare deux séances de la même archive pour leurs configurations communes
et permet d’ouvrir les volées des deux séries. D2c étend ce parcours à deux
archives indépendantes. D2d consomme le moteur de groupement partagé pour
l’inspection d’une volée, la progression des mesures et la comparaison des
séries compatibles dans les deux parcours.
D2e ajoute la sélection historique par volée, séance, période et configuration.
D2f ajoute les mesures globales, les moyennes par volée, les heatmaps et les
répartitions directionnelles à partir des API partagées. D2g affiche la
répartition par zones géométriques à partir du moteur partagé. Les filtres météo et flèches
physiques dépendent de futurs contrats partagés.
Qualifier le paquet Windows et la recette graphique séparément de la CI.

Le [cadrage D3 proposé](adr/009-photos-calibration-manuelle-d3.md) séquence
D3a pour l’association et le stockage local, D3b pour la calibration et
le redressement, puis D3c pour les vues additionnelles et la qualification
Fedora/Windows. Le lecteur V1 à V8 reste le point d’entrée. Les données de lieux, de météo et d’orientation sont consultables depuis la séance. [ADR 012](adr/012-archives-v5-v8.md)
D3b couvre l’édition frontale et oblique, les contrôles indépendants, le détail
par région et la reprise de la calibration. [ADR 010](adr/010-calibration-photo-d3b.md)
D3c organise les vues de chaque volée dans l’index privé v3. Chaque vue possède ses propres repères, sa calibration et un affichage facultatif des impacts actifs archivés. [ADR 011](adr/011-vues-et-annotations-photo.md)


Voir [ADR 001 — Vues D2](adr/001-vues-analyse-d2.md),
[ADR 002 — Comparaison de séances](adr/002-comparaison-seances-d2b.md),
[ADR 003 — Proposition de groupements](adr/003-proposition-groupements-dispersion.md),
[ADR 004 — Comparaison d’archives](adr/004-comparaison-archives-d2c.md),
[ADR 005 — Intégration des groupements](adr/005-integration-groupements-d2d.md),
[ADR 006 — Explorateur statistique](adr/006-explorateur-statistique-d2e.md),
[ADR 007 — Statistiques globales et heatmaps](adr/007-statistiques-globales-heatmaps-d2f.md),
[ADR 008 — Répartition par zones](adr/008-presentation-zones-blason-d2g.md),
[ADR 009 — Photos et calibration manuelle](adr/009-photos-calibration-manuelle-d3.md)
et [validation Desktop](validation-desktop.md).
