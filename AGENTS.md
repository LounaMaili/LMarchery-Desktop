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

Codex Desktop effectue les modifications locales, les tests, les commits et la publication. ChatGPT Web examine les branches, le code, les PR, les ADR et les résultats CI directement depuis GitHub. Publier régulièrement les incréments exploitables pour permettre cette revue au fil du travail.

1. Travailler sur une branche dédiée ou dans un worktree isolé. Préserver les branches parentes et les autres worktrees. Vérifier l’état du worktree et préserver toute modification locale existante.
2. Exécuter les tests et contrôles adaptés au changement et relever leurs résultats avant de publier.
3. Examiner les fichiers et résultats destinés à GitHub. Exclure les secrets, archives utilisateur, médias privés, APK, preuves sensibles ou non nettoyées et résultats de tests contenant des données personnelles. Écarter les prototypes dangereux de la publication.
4. Créer un commit et le pousser sur GitHub dès qu’un incrément cohérent, exploitable et suffisamment validé localement est prêt, même si le jalon D2 ou un autre chantier plus large reste en cours. Cette règle couvre aussi la documentation, les ADR, les tests et les changements d’architecture. Procéder sans demande supplémentaire de publication, sauf consigne contraire applicable au lot.
5. Mettre à jour la PR en brouillon du développement si elle existe déjà. Sinon, ouvrir une PR en brouillon vers la branche de base appropriée. Vérifier la cible et le diff de la PR.
6. Décrire la portée validée et signaler clairement tout lot incomplet dans la PR. Indiquer ce qui fonctionne, les limites, les fonctionnalités inachevées et les vérifications manquantes. Ne jamais présenter un lot incomplet comme validé dans son ensemble.
7. Après publication, consulter les contrôles de la CI GitHub pour le SHA publié. Fournir systématiquement le lien de la PR, la branche publiée, le SHA exact, les validations locales exécutées et le résultat CI réellement observé. Distinguer les tests JVM, les builds, les rendus automatisés, les recettes graphiques interactives et les essais sur matériel physique, en précisant les plateformes Linux ou Windows effectivement utilisées. Signaler les contrôles non exécutés ou encore en cours. N’annoncer un succès CI qu’après un run GitHub réussi sur le SHA concerné.

Une fusion ou un push forcé exige une instruction explicite. Ne jamais activer l’auto-merge ni modifier les protections des branches dans le cadre de cette publication. Toute intervention dans le dépôt Android exige une instruction explicite et distincte et s’effectue dans son propre dépôt.

Si la publication est impossible, conserver les travaux localement et indiquer précisément l’action bloquée et sa cause.
