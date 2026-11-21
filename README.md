# LMarchery Desktop

Client Linux et Windows de consultation des séances de [LMarchery](https://github.com/LounaMaili/LMarchery).
Le lot D1 ouvre les sauvegardes JSON V1 à V4 et présente les scores, les volées et les statistiques d’une séance hors ligne.

## Construire et lancer

Installer Git et un JDK 21 complet, puis sélectionner ce JDK avec `JAVA_HOME`.
Le premier build télécharge les dépendances. Le sous-module public est téléchargé en HTTPS, sans clé SSH.

```sh
git submodule update --init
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
3. Choisir une séance, puis une volée. Le fichier est consulté en lecture seule. L’archive validée reste en mémoire jusqu’à l’ouverture d’un autre fichier ou la fermeture de la fenêtre.

Les archives personnelles restent hors du dépôt Git. Les tests versionnés utilisent uniquement des données synthétiques.

- [Validation Desktop, CI et dépendances](docs/validation-desktop.md)
- [Architecture et compatibilité des archives](docs/architecture.md)
- [Feuille de route](docs/roadmap.md)
- [Étude du résumé statistique Android](docs/statistiques-android.md)
