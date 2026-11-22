# ADR 004 — Comparer deux archives indépendantes

Statut proposé pour D2c.

## Chargement et durée de vie

Le Desktop conserve au plus deux archives acceptées, dans les emplacements A et
B. Chaque fichier est ouvert en lecture seule, avec le lecteur strict V1 à V4
et la limite habituelle de 16 Mio par fichier. L’archive précédente reste en
mémoire pendant la lecture et la validation du fichier choisi. Un succès met à
jour l’emplacement visé en mémoire. Une annulation conserve l’état courant.
Un rejet ajoute un diagnostic pour l’emplacement sans perdre les archives, les
sélections ou la comparaison affichée. Les graphes et les catalogues sont
indépendants et il n’existe aucune opération de fusion ou d’écriture.

Le lecteur refuse le même chemin dans les deux emplacements. Il vérifie aussi
si deux chemins accessibles désignent le même fichier. Des fichiers distincts
peuvent avoir le même nom ou contenir les mêmes données. Les chemins servent à
l’ouverture et à distinguer les noms identiques dans l’interface. Une archive
acceptée peut rester consultée si son fichier est déplacé ou supprimé.

## Identité, contenu et navigation

Une séance est rattachée à l’instantané accepté de son archive. Son UUID n’est
utilisé comme identifiant qu’à l’intérieur de cet instantané. Dans une même
archive, la sélection exige deux UUID de séance différents. Entre deux archives,
le même UUID est autorisé et signalé. Dans ce cas, l’application compare le
contenu de séance reconstruit par le lecteur, incluant ses volées, profils,
décisions, traces et références archivées. L’égalité concerne la séance, avec
ses références d’équipement, dont chaque catalogue conserve la définition.
Pour une séance historique représentée de deux manières différentes par les
formats, l’interface indique l’écart de représentation. Elle n’en déduit aucune
équivalence ou révision à retenir.

Le choix de la séance A ou B est limité à son archive et l’ouverture d’une
volée utilise la provenance du côté sélectionné. Même si les deux séances et
leurs volées ont des UUID identiques, le bon graphe et le bon catalogue sont
affichés. Le bouton de retour reprend la paire sélectionnée. Après un changement
réussi de fichier, le nouveau contenu fournit le choix initial de son
emplacement. L’autre archive et ses choix restent disponibles.

## Agrégats et coût

La comparaison projette les agrégats existants selon l’égalité de configuration
complète et les mêmes dénominateurs que l’[ADR 002](002-comparaison-seances-d2b.md).
Aucune correspondance de profil n’est déduite du seul UUID. Les groupes non
compatibles restent identifiables et exclus de la comparaison chiffrée. Les
statuts et les annulations sont traités comme dans le cœur JVM. L’application
n’effectue aucune conversion de format pour établir la comparaison.

Le fichier est lu une fois lors d’une ouverture réussie et la comparaison
travaille ensuite sur les graphes en mémoire. Chaque instantané met en cache
les analyses des deux séances consultées le plus récemment. Le cache ne partage
aucune entrée entre archives et disparaît avec l’instantané. La lecture et les
calculs sont exécutés hors du fil d’affichage. Une erreur ou l’annulation du
sélecteur ne déclenche aucune nouvelle lecture des archives actives.
