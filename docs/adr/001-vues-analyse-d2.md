# ADR 001 — Vues de consultation D2

Statut : accepté pour le premier lot D2.

## Contexte

D1 conserve le graphe métier accepté par le lecteur strict V1 à V4. D2 doit rendre
les impacts, décisions et statistiques visibles sans écrire une archive ni
introduire de moteur de score Desktop.

## Décisions

- Le blason utilise les zones, rayons, couleurs et anneau X du `TargetType` exact
  de la volée. Aucune géométrie de profil n'est déduite de son nom. Les couleurs
  hexadécimales valides sont prioritaires ; les noms usuels ont une palette de
  secours et les couleurs inconnues un gris neutre.
- La projection conserve le centre `(0, 0)` et le rayon extérieur `1`. L'axe x va
  vers la droite, y vers le bas, conformément à `TargetGeometry` du cœur source
  épinglé côté Android. Le rayon en pixels dépend de la plus petite dimension ;
  un rectangle ne déforme pas les cercles. Le calcul de score reste dans le cœur.
- Le cadrage initial couvre ±1,2 rayon, avec une vue élargie à ±2. Les coordonnées
  hors cadre restent accessibles dans la liste et sont signalées. Aucun impact
  n'est déplacé au bord pour le rendre visible. Les segments de trace ne sont
  tracés que si leurs deux extrémités sont dans le cadre ; leurs valeurs exactes
  restent consultables, y compris pour les points extrêmes finis.
- Une flèche est sélectionnable dans la liste ou sur le blason. Des clics répétés
  parcourent les impacts proches/superposés. Les annulés ont une croix et un libellé
  et peuvent être masqués. Leur décision et leurs preuves ne sont jamais retirées
  du graphe métier.
- Les traces montrent la position précédente, la nouvelle, la date, le motif et
  la décision précédente conservée. Une décision manuelle invalidée est indiquée.
  L'archive ne contient pas un journal exhaustif des corrections successives :
  l'écran annonce la portée réelle de cet historique sans inventer d'événements.
- Chaque graphique concerne une configuration **exacte** (profil complet, édition,
  distance, mode/nombre de flèches, salle/extérieur, mode de score). En séance
  mixte, le choix de configuration est explicite. Les volées restent ordonnées par
  leur index enregistré ; les trous et les statuts ne sont pas renumérotés.
- Les barres de progression utilisent `percentageOfRecordedArrows` du cœur :
  score final actif / maximum des flèches actives de cette volée. Il ne s'agit ni
  de la capacité FIXED ni du maximum planifié. Une volée sans flèche active a un
  pourcentage absent, pas zéro. Provisoires et validées sont distinguées.
- L'histogramme ne compte que les impacts actifs des volées validées de la
  configuration choisie. Une flèche X est comptée une seule fois à son score
  numérique ; les annulations ne participent pas aux totaux.

## Conséquences et validation

Pas de nouvelle dépendance, pas de modification du sous-module et pas de réseau
à l'exécution. Les transformations de coordonnées et la sélection sont testées
indépendamment de Compose. Les résultats sont vérifiés contre les objets et totaux
produits par le cœur partagé, y compris correction, X, M et annulation.

Des tests `ImageComposeScene` rendent les composants hors écran avec les natives
Skiko déjà utilisées par l'application. Ils vérifient les couleurs/géométries et
la sélection par clic, et produisent des images synthétiques sous
`build/reports/visual` pour relecture locale. Ce contrôle ne remplace pas la recette
Fedora/Windows du paquet, du sélecteur système et des interactions clavier.

Les comparaisons entre séances, mesures de groupement et statistiques de dispersion
restent un lot ultérieur ; aucune équivalence réglementaire entre configurations
n'est affirmée par ce premier affichage D2.
