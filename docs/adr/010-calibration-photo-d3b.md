# ADR 010 — Calibration d’une photographie de volée

**Proposé pour D3b.** Cette décision applique le cadrage de l’[ADR 009](009-photos-calibration-manuelle-d3.md) au lecteur Desktop V1 à V4.

## Repères et contrôle

**De face.** Le centre et un point identifié à droite sur le bord extérieur fixent la translation, l’orientation de l’axe +x et l’échelle de la similitude. Le rayon normalisé vaut 1. L’axe +y pointe vers le bas. L’éditeur affiche le diamètre nominal lu dans le profil exact de cette volée.

**Perspective.** Le premier parcours accepte un carré matérialisé dans le plan, centré sur le blason, aligné sur ses axes et de côté égal à son diamètre. L’opérateur identifie explicitement ses quatre coins, dans l’ordre haut gauche, haut droit, bas droit et bas gauche. Leurs coordonnées dans le plan sont respectivement (−1, −1), (+1, −1), (+1, +1) et (−1, +1). Ces positions exigent des marques identifiables sur la photographie. Une ellipse seule ne fournit pas ces correspondances. En l’absence de ce carré on peut conserver le brouillon.

Le calcul en double précision normalise les pixels par centrage et distance quadratique moyenne. Il résout le système à huit inconnues par pivot partiel. Il contrôle la convexité, le sens, le conditionnement et les reprojections dans les deux sens. Le rayon frontal minimal est de 8 pixels source. Pour le carré, chaque côté doit mesurer au moins 8 pixels et chaque produit vectoriel de deux côtés consécutifs doit atteindre 0,015 après normalisation. Les pivots de module inférieur à 10⁻⁷ sont refusés. Le dénominateur homogène reste de même signe sur le carré et son minimum doit dépasser 10⁻⁵ de son maximum. Les mesures portent sur les centres de pixels de l’original orienté.

| État | Signification |
|---|---|
| DRAFT · Brouillon | Repères incomplets ou carré encore à identifier. Un ajustement dégénéré bloque l’enregistrement de cette édition. |
| UNCERTAIN · Calibration incertaine | La projection fournit un aperçu. Un contrôle manque ou son écart dépasse la tolérance. |
| CHECKED · Contrôles réussis | Deux marques indépendantes, en haut et à gauche du bord extérieur, se reprojettent chacune à 0,02 rayon ou moins de leur position de référence. |

Les deux contrôles restent exclus de l’ajustement. Ils se placent sur des marques physiques identifiées. On peut masquer la superposition pour les placer. Le seuil de 2 % est une convention de contrôle de placement. L’oracle de calcul utilise une caméra synthétique indépendante et vérifie une erreur inférieure à 10⁻⁶ rayon sur des points connus. Les résultats sur mire ne quantifient pas l’exactitude d’un opérateur, la distorsion optique ou un blason hors plan.

## Affichage et détail local

L’EXIF JPEG est appliqué une fois, réflexions comprises. Seule l’orientation IFD0 est extraite. Les repères enregistrés utilisent le centre du premier pixel (0, 0) de l’original orienté par EXIF. Les quarts de tour manuels sont un réglage d’affichage enregistré. Une rotation conserve les repères de construction et demande de replacer les contrôles. Zoom, translation et redimensionnement de la fenêtre utilisent la transformation inverse pour enregistrer le point à la résolution d’origine.

L’aperçu D3a conserve son grand côté maximal de 1 600 pixels. Le détail utilise une région Image I/O et un pas entier produisant au plus 1 024 × 1 024 échantillons. La région, la position exacte du premier échantillon orienté et son pas accompagnent les pixels. Ils permettent de replacer une région miroir même si sa largeur n’est pas divisible par le pas. Le redressement demande la région qui couvre le carré, puis échantillonne l’image au plus proche voisin au centre des 512 × 512 pixels de sortie. Le fond reste visible là où la photo manque. Les anneaux et l’éventuel X suivent le profil archivé de la volée.

Un lecteur, une conversion ou un redressement lourd s’exécute à la fois, hors du fil graphique. Une temporisation de 140 ms regroupe les gestes rapprochés. L’éditeur conserve l’aperçu, le détail courant et un seul redressé de 512 × 512 pixels (1 Mio de pixels RGBA). Revenir au même redressé réaffiche ce résultat. Une nouvelle source, une modification des repères ou la fermeture de l’éditeur libère cette référence. L’annulation interrompt le travail aux points de contrôle et écarte un résultat devenu obsolète. Le lecteur natif peut terminer son appel en cours. Une région borne les pixels de sortie. Le coût de parcours du flux et les allocations internes dépendent du lecteur. Les plafonds D3a demeurent 32 Mio, 12 000 pixels par axe, 48 MP pour JPEG séquentiel et PNG admis, 6 MP pour JPEG progressif. [Paramètres de région et d’échantillonnage Java 21](https://docs.oracle.com/en/java/javase/21/docs/api/java.desktop/javax/imageio/IIOParam.html)

## Génération privée et reprise

L’index binaire v2 conserve les associations D3a. La lecture d’un index v1 laisse ses octets intacts. La première écriture explicite construit une génération v2 à côté de la précédente. Sous le verrou de l’espace, Desktop force le fichier temporaire, le relit et le compare à l’état attendu, le publie par renommage atomique, puis vérifie la génération publiée avant nettoyage. Une révision concurrente, un quota atteint ou une interruption avant publication préserve la génération active.

La calibration contient son UUID et sa révision, l’UUID d’association, le SHA-256 de la photo, l’orientation EXIF, la méthode, les quarts de tour, les repères et les contrôles. Son association désigne les dimensions originales et les identifiants archive, séance et volée. L’état de qualité est vérifié par recalcul à chaque lecture d’index. La récupération d’octets identiques conserve la calibration. **Retirer la calibration** publie une génération sans cette calibration et garde la copie photographique.

Le lecteur régional conserve un descripteur pour la durée de l’éditeur. La lecture automatique utilise le confinement D3a. Sur un support qui ne permet pas cette ouverture, notamment le fournisseur Windows qualifié, l’utilisateur sélectionne explicitement l’original pour la lecture régionale. L’empreinte est vérifiée à l’ouverture puis avant et après le décodage sur le même descripteur. Le chemin sélectionné reste éphémère. Les repères photo restent dans cet espace privé.
