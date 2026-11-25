# ADR 011 — Vues multiples et repères photographiques

Proposition D3c, dans le cadre des [associations privées D3](009-photos-calibration-manuelle-d3.md) et de la [calibration manuelle](010-calibration-photo-d3b.md).

## Vues et intégrité

Une volée peut avoir une principale après, une avant et plusieurs complémentaires. L’utilisateur choisit le rôle à l’import. L’ordre de la liste est persistant et indépendant du rôle. La galerie ouvre en priorité la principale et permet d’alterner deux vues avec les flèches. À 810 × 520, l’affichage successif garde la surface disponible pour la photo. Une vue dispose de son UUID d’association, d’une copie privée, d’un SHA-256 et de sa calibration. Importer deux fois les mêmes octets crée deux associations et deux copies séparées. L’archive, identifiée par ses octets, contient les identifiants sportifs de séance et de volée.

L’index v3 reprend le format v2 de chaque association, puis inscrit ses repères dans leur ordre. Les versions privées v1 et v2 restent lisibles. La première modification explicite prépare et vérifie une génération v3 sous verrou, publie le fichier par renommage atomique, puis le relit avant nettoyage. Les éditions comparent l’association complète à sa version ouverte. Une réorganisation vérifie l’ordre et les versions de toutes les vues de la volée. Le retrait confirmé s’applique à la vue choisie. Son diagnostic distingue retrait du lien, suppression physique et résidu à nettoyer.

Le quota provisoire reste 512 Mio par espace, originaux et générations compris. Quinze fichiers proches de 32 Mio consomment déjà environ 480 Mio. L’import vérifie l’espace de préparation et réserve la place pour réécrire les métadonnées. Une augmentation de la taille de l’index conserve cette réserve. Le quota déclenche un refus explicite. L’utilisateur choisit les vues à retirer. L’index reste borné à 2 Mio et 4 096 associations.

## Repères et superposition

Un repère contient un UUID, l’UUID de la vue, l’orientation EXIF de l’original, les coordonnées continues des centres de pixels, une note facultative de 160 unités UTF-16 maximum et, si elle existe, la paire UUID/révision de la calibration lors du placement. Chaque vue accepte jusqu’à 256 repères dans la limite globale de l’index. Le zoom, la rotation d’affichage et le redimensionnement conservent les coordonnées. Une nouvelle calibration ou son retrait laisse les observations à leur position initiale. L’éditeur signale les références antérieures, y compris après recréation d’une calibration de même numéro. Modifier le texte d’une note préserve sa référence de placement. La sauvegarde ou l’annulation porte sur la totalité du brouillon de repères.

Les ronds orange représentent des observations humaines. Les carrés verts représentent les coordonnées finales archivées des impacts actifs de la volée, accessibles sur demande après deux contrôles indépendants réussis. Les annulations sont exclues. Le profil est tracé en turquoise. Les coordonnées hors de la photographie restent hors champ. Des impacts coïncidents peuvent partager le même carré. Le compteur porte sur les entrées actives. Les observations photo restent locales et indépendantes des décisions sportives. Sur un cliché oblique partiel où le carré connu ne peut être identifié, l’utilisateur peut annoter les pixels et conserver un brouillon de perspective.

## Ressources et plateformes

La galerie charge les métadonnées et décode uniquement la vue sélectionnée. Changer de vue annule la demande précédente. Le lecteur et le redressement utilisent le répartiteur séquentiel de D3b. Les limites par fichier et les tailles d’aperçu, de région et de redressement restent celles de l’ADR 010.

Sous Windows, la resélection vérifiée demeure nécessaire sur le fournisseur courant. Une réouverture automatique demande un lot natif distinct vérifiant le confinement par descripteurs pendant toute la lecture, les points de réanalyse, jonctions, remplacements concurrents et volumes pris en charge. La CI, la recette du paquet avec une fenêtre réelle, l’installation MSI et la mesure mémoire sont quatre validations distinctes.
