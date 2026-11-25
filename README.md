# LMarchery Desktop

Client Linux et Windows de consultation des séances de [LMarchery](https://github.com/LounaMaili/LMarchery).
Le lecteur ouvre les sauvegardes JSON V1 à V8 et présente les scores et statistiques hors ligne. Le premier lot D2 ajoute les blasons, les traces et la progression par configuration exacte.

## Construire et lancer

Installer Git et un JDK 21 complet, puis sélectionner ce JDK avec `JAVA_HOME`.
Le premier build télécharge les dépendances. Le sous-module public est téléchargé en HTTPS, sans clé SSH.

```sh
git -c core.autocrlf=false -c core.eol=lf submodule update --init
./gradlew test
./gradlew run
```

Pour une démonstration sans donnée personnelle, `./gradlew writeDemoArchive` génère
`build/demo/d1-synthetique.lmarchery.json`. Ouvrir le fichier dans la fenêtre ou le transmettre
avec `./gradlew run --args="build/demo/d1-synthetique.lmarchery.json"`.

`./gradlew createDistributable` prépare un exécutable avec son runtime sous
`build/compose/binaries/main/app/LMarcheryDesktop/`. L’exécutable prend aussi le chemin d’une archive en argument.
Sous Windows, les mêmes tâches utilisent `gradlew.bat`. La cible MSI est prévue et doit être qualifiée sur Windows.

## Importer une sauvegarde Android

1. Dans LMarchery Android, ouvrir **Sauvegardes** et choisir une option d’export JSON. Android ouvre son sélecteur système pour choisir le dossier ou le fournisseur de documents et le nom du fichier. L’export n’a donc pas d’emplacement fixe.
2. Rendre le fichier `.lmarchery.json` choisi accessible sur l’ordinateur. Dans LMarchery Desktop, cliquer sur **Ouvrir une sauvegarde…** et sélectionner ce fichier dans le sélecteur.
3. Choisir une séance, puis une volée. Le graphique de progression permet aussi de rejoindre son blason. Sélectionner une flèche dans la liste ou sur le blason pour consulter ses coordonnées, sa décision, ses repositionnements et son éventuelle annulation. Le fichier est consulté en lecture seule. L’archive validée reste en mémoire jusqu’à l’ouverture réussie d’un autre fichier dans le même emplacement ou la fermeture de la fenêtre.

Les archives personnelles restent hors du dépôt Git. Les tests versionnés utilisent uniquement des données synthétiques.

- [Validation Desktop, CI et dépendances](docs/validation-desktop.md)
- [Architecture et compatibilité des archives](docs/architecture.md)
- [Feuille de route](docs/roadmap.md)
- [Étude du résumé statistique Android](docs/statistiques-android.md)

## Lieux et météo

Pour une archive V5 à V8, sélectionner une séance puis **Lieux et météo…**. **Lieu adopté** montre son instantané et **Favoris** le catalogue du document. **Relevés** apparaît à partir de V6 et **Estimations** à partir de V7. En V8, une orientation confirmée conserve la mesure d’origine. Les coordonnées géographiques restent dans le fichier ouvert et la consultation fonctionne hors ligne. [Matrice de compatibilité](docs/architecture.md#compatibilité-des-archives)

## Photos et repères d’une volée

Ouvrir une volée, cliquer sur **Photo de la volée…**, puis sur **Ajouter…**. Choisir la photo principale après la volée, la vue avant ou une vue complémentaire. Les flèches passent d’une vue à l’autre. Le menu de la vue permet aussi de changer son rang.
Desktop affiche un aperçu et conserve une copie privée du JPEG ou PNG original.
Une sauvegarde sportive déplacée ou copiée à l’identique retrouve la même association.
Un réexport dont les octets diffèrent ouvre un instantané distinct.

**Retrouver la photo…** vérifie les octets du fichier choisi avant de restaurer
la copie. **Retirer l’association** demande confirmation et retire la copie locale.
L’archive et la photo choisies restent en lecture seule. Sous Windows, l’association
persiste et l’aperçu à la réouverture demande une resélection vérifiée.
Voir les [formats admis et les contrôles D3a](docs/validation-desktop.md#recette-d3a).

**Annoter / consulter** ouvre l’original orienté. Un clic place le repère sélectionné ou le déplace. Choisir **Nouveau** pour ajouter un autre repère. La note est facultative. **Enregistrer** conserve le lot de modifications. Une calibration contrôlée permet d’afficher les impacts actifs de la volée sur les deux vues. Les cercles orange sont les repères humains, les carrés verts les impacts archivés et les anneaux turquoise le profil. [Associations et repères D3c](docs/adr/011-vues-et-annotations-photo.md)

## Calibrer une photo

Dans **Photo de la volée…**, choisir **Calibrer le blason**. Pour une vue de face,
placer le centre puis le bord droit sur l’axe du blason. Le menu **Repère** permet
de corriger un point déjà placé. Contrôler l’alignement sur les marques du haut
et de gauche. Pour une photo oblique avec un carré de référence matérialisé,
choisir **Méthode · Perspective** et identifier ses quatre coins.

Les boutons de zoom et le glissement donnent accès aux détails de l’original.
Quand la photo a le focus, les flèches déplacent le viseur, Maj affine le pas et
Entrée place le repère au centre de la vue. **Vue redressée** affiche le résultat.
**Enregistrer** conserve la calibration pour cette photo et cette volée.
**Annuler** rend la dernière version enregistrée. **Retirer la calibration…**
conserve la photographie. [Repères et qualité de la calibration](docs/adr/010-calibration-photo-d3b.md)

## Analyse graphique D2

La progression distingue les volées validées et provisoires. En séance mixte,
choisir une configuration : les barres utilisent le maximum des flèches actives
de chaque volée et l'histogramme compte les scores finaux actifs validés.

Le blason propose un filtre des annulations et une vue élargie pour les impacts
extérieurs. Un impact hors cadre garde sa position exacte dans la liste.
Les clics répétés sur des flèches superposées permettent de les sélectionner à tour
de rôle. La consultation ne modifie ni coordonnées ni scores.

Le détail du contrat et des limites est dans l'[ADR D2](docs/adr/001-vues-analyse-d2.md).

### Centrage et dispersion

Le losange vert indique le centre moyen des impacts retenus. Le trait depuis
le centre du blason montre le décalage. **Tracer le rayon moyen** ajoute un
cercle pointillé. Les impacts, corrections et annulations restent consultables
depuis le blason et la liste de flèches.

Dans **Mesures du groupement**, le bouton **M actifs inclus** bascule le filtre
sur les décisions finales M. Les annulations sont toujours écartées des calculs.
Le menu **Unités** permet de lire les valeurs en rayons de blason, cm ou mm.
Les valeurs physiques se rapportent au blason nominal. Le panneau garde les
valeurs hors cadre. Le symbole « — » indique une mesure indisponible, comme
la dispersion d’une volée à une seule flèche.

Dans **Progression des groupements**, choisir la série par configuration et
statut, puis la mesure. Chaque carte indique l’effectif et ouvre la volée.
Voir [ADR 005](docs/adr/005-integration-groupements-d2d.md).

## Comparer des séances

Ouvrir une archive puis choisir **Comparer deux séances** dans la liste de gauche
si elle contient au moins deux séances. Pour comparer deux fichiers, utiliser
**Ouvrir l’archive B…**, puis **Comparer deux séances**. Chaque carte indique son
archive et les boutons **Changer** choisissent les deux séances. Le bouton
**Comparer dans l’archive affichée** revient au mode d’une seule archive si elle
contient au moins deux séances. L’écran affiche les groupes qui partagent une configuration
exacte, les volumes, les scores validés, les moyennes et les pourcentages avec
leurs plafonds. Une barre de progression ouvre la volée d’origine.

**Comparaison des groupements** aligne les volées par index pour chaque
configuration et statut communs. Les deux séances partagent l’unité, le
filtre M et l’échelle de la mesure affichée. Pour ouvrir la volée d’origine,
cliquer sur la carte A ou B, puis utiliser **Revenir à la comparaison**.

Les autres configurations restent identifiables sur chaque séance. Voir le
[contrat de comparaison](docs/adr/002-comparaison-seances-d2b.md) et la
[recette entre deux archives synthétiques](docs/validation-desktop.md#recette-d2c).

## Explorer les statistiques

Ouvrir **Explorer les statistiques** dans la colonne des séances. Filtrer
par date de séance (AAAA-MM-JJ), configuration et statut. Une date vide
laisse la borne ouverte. Le filtre identifie les configurations homonymes
par des variantes. **Profil et édition** donne l’identifiant archivé.
Cocher une séance complète, ouvrir **Choisir les
volées** pour une sélection précise ou sélectionner toutes les séances
affichées. Le résumé donne les effectifs par archive avant de cliquer
sur **Analyser**.

Les résultats gardent la configuration et le statut de chaque série, et
présentent les archives séparément. Choisir une mesure de centrage ou de
dispersion et cliquer sur une carte pour consulter son effectif, son score
actif et ses mesures. **Ouvrir la volée d’origine** donne accès au blason et à
l’historique. **Revenir à l’explorateur** retrouve le calcul courant.

Le filtre M concerne les groupements. Les cartes indiquent les mesures absentes
par « — ». **Provenance et recoupements** signale les identifiants communs,
les contenus divergents et les cas indéterminés lorsque deux archives sont
analysées. Voir [ADR 006](docs/adr/006-explorateur-statistique-d2e.md).

### Statistiques globales et heatmap

Après **Analyser**, choisir la configuration et le statut. L’onglet
**Statistiques** présente les mesures du nuage global, les moyennes par
volée, leurs effectifs et les répartitions directionnelles. L’onglet
**Volées** permet de retrouver la progression et d’ouvrir les volées d’origine.

Dans **Heatmaps**, choisir les impacts, les cellules ou les deux. La carte propose des grilles de
8 à 64 cellules par axe et trois métriques : comptage, pourcentage par archive
et densité par rayon de blason carré. Pour deux portées compatibles, la même
légende s’applique aux deux cartes. La sélection d’une cellule est conservée
au redimensionnement, séparément pour chaque archive, série et grille du résultat.
Voir [ADR 007](docs/adr/007-statistiques-globales-heatmaps-d2f.md).

### Répartition par zones du blason

Dans l’onglet **Zones**, l’histogramme et le tableau affichent les
anneaux du profil exact, dans l’ordre du centre au bord, et le hors blason.
Les archives compatibles partagent l’échelle des effectifs et chaque
pourcentage conserve son propre dénominateur. Le X géométrique, s’il existe,
est compris dans la zone centrale. Voir l’[ADR 008](docs/adr/008-presentation-zones-blason-d2g.md).
