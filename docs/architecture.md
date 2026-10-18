# Architecture initiale — LMarchery Desktop

**Statut : proposition, dépôt documentaire initial.** Aucun exécutable, moteur photo ou protocole live n'est encore livré.

## Objectif produit

Application Linux et Windows dédiée à la consultation, l'analyse et à terme à l'accompagnement d'un archer par un coach. Android conserve le rôle de saisie, de caméra et de stockage primaire pendant la séance. Le desktop peut rester fermé ou déconnecté : la saisie Android doit toujours continuer sans latence supplémentaire.

## Premier périmètre livrable : hors ligne

- Sélectionner un fichier de sauvegarde `.lmarchery.json` V1 ou V2 ; analyser et afficher séances, profils, volées, impacts, jugements manuels, traces de repositionnement, notes et matériel disponible.
- Afficher un blason à partir du profil exact stocké et des coordonnées normalisées ; jamais reconstruire le profil à partir d'un simple nom ou diamètre.
- Navigation séance → volée → blason, scores finaux et provenance des corrections, tableaux et comparaisons de groupements, sans inférer de « score officiel ».
- Lecture seule initialement, sans modification de l'archive source. Refuser les versions inconnues ou archives incomplètes, afficher les diagnostics. Ne jamais masquer les erreurs derrière une séance vide.
- Fichiers fictifs exclusivement dans les tests, jamais de sauvegarde personnelle dans Git.

## Couches candidates

1. `desktop-ui` : Compose Multiplatform Desktop, navigation, vues, choix des fichiers.
2. `desktop-app` : cas d'utilisation lecture/analyse et adaptateurs à l'environnement.
3. `desktop-core` : valeurs de présentation et statistiques spécifiques sans recalcul parallèle des règles de score.
4. `lmarchery-domain` : dépendances **versionnées** vers les modules Kotlin/JVM du dépôt Android, notamment `core:model`, `core:scoring` et `core:export` ; évaluer publication Maven locale/reproductible ou composite build contrôlé en dev.
5. Plus tard `desktop-sync` et `desktop-photo` restent optionnels, indépendants de la consultation hors ligne.

La compatibilité d'outillage Gradle/Kotlin/Compose et les licences des dépendances doivent être établies par un premier build réel avant de figer les versions. Éviter une copie permanente du code métier et un lien Git flottant à `main`.

## Contrat d'import

Utiliser le décodeur strict `ArchiveJsonCodec.decodeVersioned` pour la V1/V2. Les références de matériel manquantes sont opaques et acceptables. Le scoring et la représentation d'un impact doivent venir des modules partagés, jamais d'un nouveau moteur. Les versions futures de séance à profils variables demanderont une nouvelle version du contrat : ne pas déduire une distance/face par volée dans V1 ou V2.

Le premier import reste en mémoire après validation et n'écrit pas de base. Un stockage local ultérieur devra éviter les réimports destructifs, avec une politique claire de provenance, conflits et migrations.

## Photos et données associées

Photographies stockées en fichiers binaires distincts, identifiants d'association, checksum, résolution/mime validés, bornes taille/décodage ; jamais de chemin absolu privé incorporé dans une archive portable. Vues originales/cadrages/calibrations/propositions algorithmiques séparées des décisions humaines confirmées. Pas de reconnaissance promise avant essais.

## Connexion temps réel — phase ultérieure

Architecture candidate : **desktop hôte local de session**, Android client opt-in, découverte/appairage utilisateur, authentification mutuelle ou jetons courts à portée limitée, transport chiffré lorsqu'exposé au-delà d'un contexte local de confiance, révocation et contrôles de consentement du coach.

- Les événements envoyés sont durables, versionnés et identifiés ; accusés de réception/idempotence, reprise depuis curseur et retransmission après coupure.
- Les mises à jour en direct n'exécutent aucune écriture Android et n'attendent jamais le serveur pour valider une flèche.
- Les photos : miniature asynchrone puis image pleine taille à la demande, limite mémoire, backpressure. Aucun streaming vidéo requis pour le premier jalon.
- Les révisions concurrentes entre appareils nécessiteront un contrat dédié et ne seront pas résolues en choisissant le timestamp le plus récent.
- Éviter exposition publique, ports ouverts automatiquement, télémétrie ou cloud imposé.

## Critères de validation initiaux

Linux Fedora KDE + Windows, démarrage hors ligne, import V1 puis V2 sur fixtures synthétiques, rendu d'un profil classique/poulies, mêmes scores/décisions que le cœur, rejet des archives incompatibles, aucun fichier utilisateur réécrit. Tests de performance de l'import/rendu à ajouter avec volumes représentatifs. CI propre au dépôt à mettre en place lors de l'ajout du build.

Voir [roadmap.md](roadmap.md).
