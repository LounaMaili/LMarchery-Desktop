# Validation Desktop et reproductibilité

## Environnement isolé

Le build Desktop ne charge que les modules JVM `model`, `scoring`, `export` du
sous-module. Il ne lance aucune tâche Android et ne nécessite pas de SDK Android.
Utiliser un JDK 21 **complet**. Exemple Linux, depuis un checkout Desktop propre :

```sh
export JAVA_HOME=/chemin/vers/jdk-21
export GRADLE_USER_HOME=/tmp/lmarchery-desktop-gradle
git submodule update --init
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
Aucun secret supplémentaire n'est requis. Si le cœur devient privé, son accès CI
devra être explicitement provisionné ; ne pas incorporer de jeton dans une URL.
Le build ne dépend d'aucun dépôt Maven privé. La lecture d'archives fonctionne
hors ligne ; le premier téléchargement des dépendances nécessite le réseau.

`gradle/lmarchery-core.ref`, le gitlink et le HEAD du sous-module doivent désigner
`26e8f42d83ea5abe4476973f5613e8d7e401f191`. Les modifications des trois modules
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
synthétique, parcourir V1 à V4, vérifier erreurs et fermeture/réouverture. Les droits
de redistribution du cœur sans licence et les notices du paquet restent à
clarifier avant une distribution publique (voir [architecture](architecture.md)).
