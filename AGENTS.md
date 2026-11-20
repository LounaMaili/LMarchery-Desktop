# Instructions pour contributeurs — LMarchery Desktop

- Projet distinct de [LMarchery](https://github.com/LounaMaili/LMarchery), client Linux/Windows de consultation et d'analyse du tir à l'arc.
- Lire `docs/architecture.md` et `docs/roadmap.md` avant une PR.
- Priorité : **local-first, offline, aucune dépendance réseau pour ouvrir et analyser un fichier**.
- Ne pas coder un second moteur de score ; consommer un artefact versionné des modules `core:model`, `core:scoring` et `core:export` issus de LMarchery, en fixant les versions/hashes et avec vérification croisée.
- Respecter les versions d'archives JSON V1 à V4 et leurs décodeurs stricts. Refuser versions inconnues et documents corrompus ; ne pas interpréter les champs absents comme des valeurs inventées.
- Ne jamais modifier l'archive utilisateur durant la lecture ; ne pas publier de séances, photos, données personnelles ou secrets.
- Les données de test versionnées sont entièrement synthétiques.
- Propositions de score issues de photos/IA ≠ décisions finales : correction et acceptation humaines nécessaires.
- Le desktop n'est pas autorisé à bloquer les enregistrements de l'application Android ; futur live opt-in, authentifié, capable de rejouer sans doublon après une coupure.
- Avant toute dépendance ou plugin Compose : vérifier versions compatibles Kotlin/Gradle/JDK21, licences, tests Linux et possibilité Windows. Ne pas annoncer de tests non exécutés.
- Travailler en PR, sans fusion automatique ni mutation du dépôt Android.
