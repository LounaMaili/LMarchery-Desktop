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
- Ne pas modifier le dépôt Android depuis ce dépôt.

## Publication GitHub par défaut

Après chaque lot de développement exploitable et validé localement, publier par défaut, sauf consigne contraire applicable au lot. Aucune autorisation de push supplémentaire n’est requise.

1. Travailler sur une branche dédiée ou dans un worktree isolé.
2. Exécuter les tests et contrôles adaptés au changement et relever leurs résultats.
3. Examiner les fichiers destinés à GitHub. Exclure les secrets, sauvegardes utilisateur, médias privés, APK et preuves sensibles ou non nettoyées. Écarter les prototypes dangereux de la publication.
4. Créer des commits cohérents et pousser la branche sur GitHub.
5. Ouvrir une PR en brouillon vers la base appropriée ou mettre à jour la PR existante.
6. Vérifier la cible et le diff de la PR, puis consulter les contrôles CI du SHA publié. Annoncer un succès CI seulement après l’exécution effective sur GitHub.
7. Fournir le lien de la PR, le SHA exact et les résultats des validations locales et GitHub.

Un lot incomplet peut être publié en brouillon si la description précise ce qui fonctionne, ce qui reste à faire et les vérifications non effectuées.

Ne fusionner que sur autorisation explicite. Ne jamais activer l’auto-merge ni modifier les protections des branches. Si la publication est bloquée, conserver le travail local et expliquer le blocage.
