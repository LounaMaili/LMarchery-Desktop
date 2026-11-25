# Validation Desktop et reproductibilité

## Environnement isolé

Le build Desktop ne charge que les modules JVM `model`, `scoring`, `export` du
sous-module. Il ne lance aucune tâche Android et ne nécessite pas de SDK Android.
Utiliser un JDK 21 **complet**. Exemple Linux, depuis un checkout Desktop propre :

```sh
export JAVA_HOME=/chemin/vers/jdk-21
export GRADLE_USER_HOME=/tmp/lmarchery-desktop-gradle
git -c core.autocrlf=false -c core.eol=lf submodule update --init
./gradlew --no-daemon --dependency-verification=strict test createDistributable
```

Sur Windows : JDK 21 et `gradlew.bat`. Le pipeline utilise Ubuntu 24.04 et Windows
2022. Il compile une distribution avec runtime, sans publier de binaire ni de
release. Une compilation Windows ne qualifie pas le sélecteur, le rendu graphique
ou l'installation MSI : ces essais restent manuels.

## Dépendances et accès

Le dépôt Desktop est privé. Le sous-module LMarchery est public à la date de cette
consolidation ; son URL HTTPS est lisible anonymement, sans clé SSH ni PAT.
`GITHUB_TOKEN` sert au checkout Desktop, avec `contents: read` et sans persistance.
Le checkout force LF pour les fixtures JSON du cœur, même sur Windows : elles
sont des contrats octet par octet. Le pipeline conserve ces tests sans les adapter
aux fins de ligne de la machine. Aucun secret supplémentaire n'est requis. Si le cœur devient privé, son accès CI
devra être explicitement provisionné ; ne pas incorporer de jeton dans une URL.
Le build ne dépend d'aucun dépôt Maven privé. La lecture d'archives fonctionne
hors ligne ; le premier téléchargement des dépendances nécessite le réseau.

`gradle/lmarchery-core.ref`, le gitlink et le HEAD du sous-module doivent désigner
`0a1a5ccb2c7f788b3e07a546b86b816194441f25`. Les modifications des trois modules
épinglés font échouer la configuration Gradle. Les produits vont dans
`build/shared`, jamais dans le dépôt Android de travail.

Le wrapper 8.10.2 conserve le checksum de distribution et son JAR officiel
SHA-256 `2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046`.
`setup-gradle` valide les wrappers. Les actions CI sont fixées par SHA et leurs
versions lisibles sont indiquées en commentaire.

## Vérification des artefacts

`gradle/verification-metadata.xml` contrôle les SHA-256 des artefacts et métadonnées
Gradle, y compris les runtimes Compose Linux x64 et Windows x64. Les versions du
build restent explicites. Pour une mise à niveau volontaire :

```sh
./gradlew --write-verification-metadata sha256 test createDistributable resolveDesktopDependencies
```

Relire le diff, les versions, origines et licences : une empreinte générée à partir
d'un téléchargement n'est pas une preuve indépendante de son authenticité. Ne pas
régénérer automatiquement le fichier pour masquer un échec CI.

Les JAR désactivent les horodatages de fichiers et trient les entrées. La CI
reconstruit hors ligne les quatre JAR avec le même JDK et compare les SHA-256.
Cela vérifie leur stabilité sur chaque plateforme ; ce n'est pas une promesse
d'identité binaire entre OS ni de reproductibilité du runtime `jpackage`.

## Tests et recette

Inspecter les XML JUnit sous `build/test-results/test` et
`build/shared/{model,scoring,export}/test-results/test`, ainsi que les rapports HTML
adjacents. Les tests Desktop utilisent exclusivement des archives synthétiques.
Les suites du cœur partagé sont exécutées en entier. Le contrôle des liens
symboliques est spécifique Linux et est explicitement ignoré sous Windows.

La CI conserve ces rapports 14 jours, y compris en cas d'échec. Elle ne publie
aucune sauvegarde ni capture. Consulter le run du SHA de la PR avant d'annoncer un
succès GitHub ; un workflow écrit ou un build local réussi ne suffit pas.

Recette graphique : générer `./gradlew writeDemoArchive`, ouvrir la sauvegarde
synthétique, parcourir V1 à V8, vérifier erreurs et fermeture/réouverture. Les droits
de redistribution du cœur sans licence et les notices du paquet restent à
clarifier avant une distribution publique (voir [architecture](architecture.md)).

## Recette du premier lot D2

`./gradlew test` exécute aussi les tests de projection, sélection, histogramme et
rendu Compose hors écran. Les natives de test sont extraites sous `build/test-skiko`
et les images synthétiques sont générées sous `build/reports/visual` (non versionnées).

Sur la sauvegarde de démonstration :

1. Vérifier la progression par configuration ; la volée vide a « — », pas 0 %.
2. Ouvrir la première volée et sélectionner la flèche #2 : position `(0.25, 0)`,
   trace depuis `(0.4, 0)`, score calculé 8 et décision finale 9.
3. Dans la seconde volée, afficher puis masquer la flèche annulée ; son score 10
   reste exclu du score actif 9 et sa preuve reste consultable.
4. Sélectionner les impacts superposés par clics successifs ou dans la liste.
5. Vérifier la lisibilité au minimum de fenêtre, le défilement horizontal des
   flèches/volées, le clavier et les profils personnalisés sans couleurs connues.

Les tests hors écran vérifient la projection/rendu et le clic. Les essais manuels
du paquet Windows, du sélecteur et de l'accessibilité système restent distincts.

### Recette Fedora avec volume et historique

Créer les distributions et les deux archives synthétiques, puis ouvrir le paquet
avec la seconde archive ou la choisir depuis le sélecteur de fichiers.

```sh
./gradlew test createDistributable writeDemoArchive
build/compose/binaries/main/app/LMarcheryDesktop/bin/LMarcheryDesktop build/demo/d2-recette.lmarchery.json
```

- **Séance mixte.** La première configuration affiche 19/30 (63,3 %), avec un
  10, un 9 et un M. Dans la volée classique, la flèche #2 présente le 8
  géométrique, le 9 final et le déplacement depuis `(0.4, 0)`. La seconde
  configuration présente 90,0 % pour la volée #2 et `—` pour #3. Dans la
  volée #2, afficher et masquer l’annulation puis sélectionner sa preuve. La
  croix disparaît avec le filtre et le score actif reste de 9 points.
- **Profil personnalisé.** Dans la première volée de la séance de 72 volées,
  vérifier le rayon intérieur de 0,6 (vert) et le bord de rayon 1 (bleu). Les
  flèches #1 et #2 se superposent à `(0.2, -0.2)` et les clics successifs les
  alternent. La flèche #2 conserve deux repositionnements, le score final 42
  de la décision manuelle invalidée et le score géométrique précédent de 3.
  Élargir la vue pour révéler le M à `(1.65, -0.1)`.
- **Navigation et fenêtre.** Dans la progression des 72 volées, tester
  **Suivantes**, **Précédentes**, **Fin** et **Début**. Ouvrir #72 depuis la
  progression et relever l’état provisoire sans flèche. Tester à la taille
  habituelle et au minimum de fenêtre (810 × 520). Vérifier que les cercles
  restent concentriques et que l’inspection reste accessible par défilement.
- **Lecture seule.** Comparer les empreintes SHA-256 des deux fichiers avant
  et après la recette. Conserver les archives et captures hors de Git.

Cette recette porte sur la vraie fenêtre Fedora et le paquet local. Les tests de
rendu Compose hors écran couvrent aussi les positions et couleurs, ainsi que la
navigation à la dernière volée. La recette Windows/MSI et les essais sur matériel
physique se qualifient séparément.


## Recette D2b

Ouvrir `build/demo/d2-recette.lmarchery.json` généré par `writeDemoArchive`, puis
entrer dans **Comparer deux séances**.

1. Sélectionner **Séance mixte · salle et extérieur** (A) et **Recette ·
   comparaison classique à 18 m** (B). Vérifier l’unique configuration classique
   commune et la configuration poulies signalée hors comparaison.
2. Vérifier A à 19 pts, 1 volée et 3 flèches, avec 63,3 % sur 30 pts actifs.
   Vérifier B à 18 pts, 2 volées et 2 flèches, avec 90,0 % sur 20 pts actifs et
   30,0 % sur la capacité de 60 pts. La moyenne de B est de 9,00 pts par flèche
   et par volée. A compte un 10, un 9, un X et un M.
3. Dans la progression, cliquer la volée #1 de A et contrôler son blason, puis
   revenir à la comparaison. B présente aussi #2 validée et #3 provisoire vide.
   Les emplacements A correspondants sont absents de la configuration commune.
4. Remplacer B par la séance au profil personnalisé. Le diagnostic doit afficher
   l’absence de configuration commune et les configurations disponibles de
   chaque côté. Vérifier la lisibilité au minimum de fenêtre de 810 × 520.
5. Contrôler les empreintes des fichiers après la recette. La qualification du
   paquet Windows/MSI, ainsi que les essais sur matériel physique, restent à part.

## Recette D2c

Générer les archives synthétiques avec `./gradlew writeDemoArchive`. Ouvrir
`build/demo/d2-recette.lmarchery.json` dans A et choisir
`build/demo/d2c-archive-b.lmarchery.json` avec **Ouvrir l’archive B…**.

1. Comparer **Séance mixte · salle et extérieur** dans A et **Recette B · autre
   contenu, même UUID** dans B. Vérifier les noms, le diagnostic d’UUID commun,
   et le groupe classique à 19/30 points actifs pour A et 18/20 pour B. La
   configuration poulies ne figure que dans A.
2. La volée #1 des deux côtés possède le même UUID. Ouvrir la barre A puis
   revenir à la comparaison. Ouvrir la barre B et vérifier qu’elle affiche sa
   propre volée (18 pts et deux flèches). Dans A, la seconde flèche a une
   correction manuelle. Dans B, la seconde flèche vaut 8 sans cette correction.
3. Choisir **Changer l’archive B…** et annuler le sélecteur. Réessayer avec un
   fichier JSON invalide et vérifier le diagnostic, la conservation des deux
   archives et la même paire affichée. Masquer le diagnostic.
4. Choisir un troisième fichier synthétique valide pour B (par exemple
   `build/demo/d1-synthetique.lmarchery.json`). Seul B doit changer. Vérifier le
   sélecteur des séances dans le fichier choisi et la comparaison dans A via
   **Comparer dans l’archive affichée**.
5. Vérifier les empreintes avant et après l’essai. Les tests JVM couvrent aussi
   les associations entre formats V1 à V4 et les fichiers de même nom. Les
   essais physiques et la recette interactive Windows/MSI restent séparés.

## Recette D2d

Utiliser les mêmes archives synthétiques qu’en D2c et relever leurs empreintes
avant et après la consultation.

1. Dans la séance mixte A, ouvrir la volée classique #1. Vérifier le losange,
   le décalage et le cercle facultatif. Sélectionner les impacts sur le blason,
   puis contrôler la trace et la décision finale de la flèche #2 dans le détail.
2. Vérifier trois impacts retenus et un M inclus. Activer le filtre M. Vérifier
   deux impacts retenus et un M exclu, puis lire le diamètre de 5 cm ou 50 mm.
   Les scores et les impacts affichés pour inspection restent consultables.
3. La volée poulies #2 conserve sa flèche annulée en historique et un seul
   impact retenu. Vérifier le centrage disponible et « — » pour la dispersion.
   Pour #3, vérifier un effectif nul et « — » pour toutes les mesures.
4. Sur la séance personnalisée, choisir le statut provisoire pour retrouver
   la volée vide #72. Dans les volées validées, parcourir le rayon moyen et le
   diamètre. Pour #1 sans M, les deux impacts coïncidents donnent un diamètre nul.
5. En comparaison, vérifier le filtre et l’unité communs et ouvrir chaque carte
   de la volée #1 depuis sa séance d’origine. Vérifier le retour à la paire.
   Répéter dans une archive puis entre A et B, où les UUID de la volée #1 sont
   identiques et les valeurs diffèrent.

## Recette D2e

Générer les deux archives synthétiques de D2c et relever leurs empreintes.

1. Dans l’explorateur, sélectionner uniquement la première volée de la séance
   mixte dans A et la séance entière de comparaison classique. Analyser
   les volées validées de configuration classique à 18 m. Les cartes doivent
   suivre la date de séance puis l’index de volée.
2. Sélectionner le diamètre et ouvrir la première carte. Sans les M, vérifier
   5 cm pour deux impacts dans le groupement, et 19 sur 30 points pour trois
   flèches actives. La volée à un impact garde « — » pour le diamètre.
3. Ouvrir la volée d’origine puis revenir à l’explorateur. Le dernier résultat
   et la mesure affichée restent accessibles.
4. Ouvrir l’archive B et sélectionner les volées #1 de la séance mixte A et
   de la séance au même UUID B. Vérifier le recoupement divergent, les deux
   provenances et l’effectif de chaque archive. Filtrer sur le 27 octobre 2026
   pour retenir uniquement la séance B de ce jour.
5. Contrôler les empreintes des deux fichiers après la recette. Les tests JVM
   vérifient également les quatre versions, les recoupements identiques et les
   cas où les formats laissent l’identité indéterminée.

## Recette D2f

Utiliser les deux archives synthétiques de D2c et relever leurs empreintes.

1. Cocher la première volée de la séance mixte A et celle de la séance au
   même UUID B. Après **Analyser**, vérifier le recoupement divergent dans
   **Volées**. Ouvrir **Heatmaps** et vérifier les deux provenances ainsi
   que la portée classique validée. A a trois impacts retenus, dont un hors blason. B
   en a deux, tous dans le blason.
2. Basculer entre impacts, heatmap et superposition. Vérifier la légende
   commune, la palette et la lecture d’une cellule, y compris au clavier.
   Une cellule avec un impact représente environ 33,33 % dans A et 50 %
   dans B. Vérifier les grilles 8, 16, 32 et 64 et la note sur la densité
   des cellules de bord.
3. Dans **Statistiques**, vérifier les répartitions par axe et secteur, les totaux intérieur et
   extérieur, les unités et les deux blocs de mesures. Revenir à la
   sélection pour exclure les M, puis analyser. A passe à deux impacts
   retenus, tous à l’intérieur. Sélectionner plusieurs volées compatibles
   pour distinguer diamètre global et moyenne des diamètres.
4. Vérifier une portée avec une seule archive, puis une volée sans impact.
   À 810 × 520, les cartes A et B d’une portée commune se parcourent
   verticalement. Sélectionner une cellule différente par carte et vérifier leur
   conservation dans les deux sens du redimensionnement. Une autre résolution
   ou série part de sa propre sélection. Revenir à **Volées** et ouvrir la volée d’origine
   de chaque archive.
5. Vérifier les empreintes après consultation. Distinguer le rendu Compose
   automatisé, la recette Fedora et la CI Linux/Windows. La recette
   interactive Windows et le paquet MSI restent différés.

## Recette D2g

Générer les archives synthétiques avec `./gradlew writeDemoArchive`. Relever
les empreintes de `build/demo/d2-recette.lmarchery.json` et de
`build/demo/d2c-archive-b.lmarchery.json` avant et après la recette.

1. Sélectionner la volée #1 de la séance mixte A, puis la volée #1 de la
   séance au même UUID dans B. Vérifier le diagnostic de recoupement
   dans **Volées**, puis ouvrir **Zones**. Vérifier l’échelle commune
   et les deux provenances.
2. En zone 8, vérifier un impact de chaque côté, soit 33,333 % dans A et
   50 % dans B. **Hors blason** affiche un impact dans A et zéro dans B.
   Le X de A et de B figure dans leur zone centrale. En excluant les M
   puis en relançant l’analyse, A passe à deux impacts et le hors blason à zéro.
3. Analyser la volée poulies #2 de A, puis la #3 vide. Pour la #2, vérifier
   le rayon du 10 à 0,05, l’annulation, l’impact en zone 9 et l’absence de X.
   Pour la #3, vérifier les comptages nuls et les pourcentages « — ».
   Le profil personnalisé de la recette présente uniquement les zones 42 et 3.
4. À 810 × 520, vérifier la lisibilité des barres, des comptes et des
   pourcentages A/B. Revenir à la progression et ouvrir la volée A pour
   vérifier que la flèche corrigée présente toujours son score final 9.

## Recette D3a

Avec une archive synthétique générée par `writeDemoArchive`, ouvrir une volée
et choisir **Photo de la volée…**. Ajouter un JPEG ou PNG synthétique, vérifier
son aperçu, fermer l’application puis ouvrir une copie à l’identique de
l’archive depuis un autre dossier. Revenir à la même volée. Ouvrir ensuite
une archive dont les UUID de séance et de volée sont identiques et dont le
contenu diffère. Elle doit avoir une association indépendante.

Dans un espace photo de test isolé, déplacer la copie privée hors du stockage.
Vérifier le diagnostic, le refus d’un fichier différent et la restauration
par **Retrouver la photo…** avec l’original. Confirmer le retrait et vérifier
les SHA-256 des sources. Répéter à la taille minimale de fenêtre de 810 × 520.

Le retrait publie d’abord l’index sans l’association. Le dialogue indique
ensuite si la copie locale a été supprimée, était déjà absente ou reste
à supprimer. Les fichiers résiduels sont détectés à la réouverture de la vue
photo. **Réessayer le nettoyage** vérifie l’index actif sous verrou et ne
touche qu’aux fichiers gérés devenus inutilisés. Les copies encore associées
et les originaux sélectionnés restent intacts. Le test JVM simule un refus
de suppression et vérifie le diagnostic après réouverture, puis le nettoyage.

Sous Linux, un dossier privé sur un système de fichiers offrant
`SecureDirectoryStream` permet la réouverture automatique de l’aperçu.
Sur les autres supports, dont Windows avec le fournisseur Java standard,
la réouverture de l’aperçu exige une resélection explicite avec vérification
de l’empreinte. Cette réserve est distincte de la recette Windows et de
l’installation MSI.

Pour qualifier ultérieurement la réouverture sous Windows, évaluer un fournisseur
JVM qui expose `SecureDirectoryStream` sur les volumes locaux ou une ouverture
native relative à un descripteur de répertoire déjà vérifié. Dans le second cas,
vérifier sur le descripteur obtenu le type de fichier, les points de réanalyse et
l’identité du volume. Utiliser le même descripteur pour vérifier l’empreinte et
décoder. Le contrat des drapeaux de refus de réanalyse doit être confirmé pour
les versions Windows et les systèmes de fichiers visés.
[SecureDirectoryStream](https://docs.oracle.com/en/java/javase/21/docs/api/java.base/java/nio/file/SecureDirectoryStream.html) ·
[Ouverture relative Windows](https://learn.microsoft.com/en-us/windows/win32/api/winternl/nf-winternl-ntcreatefile) ·
[Attributs d’ouverture](https://learn.microsoft.com/en-us/windows-hardware/drivers/ddi/wudfwdm/ns-wudfwdm-_object_attributes) ·
[Inspection du descripteur](https://learn.microsoft.com/en-us/windows/desktop/api/winbase/nf-winbase-getfileinformationbyhandleex)

La qualification devra couvrir le remplacement concurrent du dossier, les
liens et jonctions, les lecteurs réseau mappés, les volumes locaux distincts
et les noms Unicode. Le refus sécurisé et la resélection restent le parcours
Windows pendant cette qualification.

Le lecteur admet les JPEG gris/RVB à 8 bits et les PNG fixes de profondeur
jusqu’à 8 bits. Les plafonds provisoires sont de 32 Mio, 48 MP et 12 000 pixels
par côté. Le JPEG progressif est limité à 6 MP pour borner les allocations
du décodeur. Les PNG contenant des métadonnées compressées sont refusés.
L’aperçu réduit est généré à la demande, jusqu’à 1 600 pixels sur le côté long,
dans l’orientation encodée. Le décodeur peut aussi produire une vignette de
256 pixels, qui reste en mémoire. L’espace local est limité à 512 Mio.
La qualification des résolutions admises s’effectue par paliers, avec des
mesures séparées pour les originaux et leurs dérivés.
