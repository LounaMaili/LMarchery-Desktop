# LMarchery Desktop

Client Linux et Windows de consultation des séances de [LMarchery](https://github.com/LounaMaili/LMarchery).
Le lot D1 ouvre les sauvegardes JSON V1 à V4 et présente les scores, les volées et les statistiques d’une séance hors ligne.

## Construire et lancer

Installer Git et un JDK 21 complet, puis sélectionner ce JDK avec `JAVA_HOME`.
Le premier build télécharge les dépendances. Le sous-module requiert un accès Git au dépôt LMarchery.

```sh
git submodule update --init
./gradlew test
./gradlew run
```

Dans la fenêtre, choisir **Ouvrir une sauvegarde…**, puis sélectionner une séance et une volée.
Le fichier reste en lecture seule et le contenu validé est consulté en mémoire jusqu’à l’ouverture d’un autre fichier ou la fermeture de la fenêtre.

Pour une démonstration sans donnée personnelle, `./gradlew writeDemoArchive` génère
`build/demo/d1-synthetique.lmarchery.json`. Ouvrir le fichier dans la fenêtre ou le transmettre
avec `./gradlew run --args="build/demo/d1-synthetique.lmarchery.json"`.

`./gradlew createDistributable` prépare un exécutable avec son runtime sous
`build/compose/binaries/main/app/LMarcheryDesktop/`. L’exécutable prend aussi le chemin d’une archive en argument.
Sous Windows, les mêmes tâches utilisent `gradlew.bat`. La cible MSI est prévue et doit être qualifiée sur Windows.

- [Architecture et compatibilité des archives](docs/architecture.md)
- [Feuille de route](docs/roadmap.md)
- [Étude du résumé statistique Android](docs/statistiques-android.md)
