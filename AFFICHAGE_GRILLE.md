# Affichage de la grille : largeur fixe, hauteur de la grille, bascule x/y

Document de reprise. Rédigé à la fin d'une session dont le budget d'exécution était épuisé : rien
de ce qui est décrit ici n'est commencé, sauf ce qui est marqué **acquis**.

## 1. Ce qui est acquis, et ce qui ne va pas

**Commit NF `5b2e7ba6`** — « Grille : le canevas prend le rapport de la grille, plus 1:1 ».
Il remplace, dans `SimulatorViewController.layout()`, la ligne
`display.style.setProperty("aspect-ratio", "1 / 1")` par `"$cellsW / $cellsH"`.

Effet : une grille 100 × 10 s'affiche à plat, cases carrées, au lieu d'être étirée dans un carré.
C'était le symptôme signalé.

**Mais ce commit contient une régression par rapport à la contrainte exprimée ensuite par
l'utilisateur** : la largeur du canevas y dérive de la grille (`cssWidth = cellsW × fitCell`), donc
le canevas rétrécit en largeur quand la grille est étroite. L'utilisateur veut au contraire une
**largeur de canevas fixe** pour une taille de fenêtre donnée, même si la grille n'occupe qu'une
partie de cette largeur.

Ne pas revenir en arrière sur le fond (cases carrées, hauteur au rapport de la grille) : corriger
la largeur.

## 2. Règle cible

Pour une taille de fenêtre donnée :

- `cell = max(0.2, min(availableWidth / cellsW, availableHeight / cellsH))` — inchangé ;
- `cssWidth = availableWidth` **(et non `cellsW × cell`)** : largeur du canevas fixe ;
- `cssHeight = cellsH × cell` : seule la hauteur dépend de la grille ;
- la grille est **centrée horizontalement** dans le canevas : `offsetX` de repos =
  `(cssWidth − cellsW × cell) / 2`, et `offsetY` inchangé (la hauteur est déjà celle de la grille) ;
- avec la bascule x/y active : `cellsW` et `cellsH` sont **échangés** partout ci-dessus, et la
  lecture des cases est transposée (voir §4). La largeur du canevas ne change pas.

Retirer l'`aspect-ratio` posé par `5b2e7ba6`, ou le fixer à `cssWidth / cssHeight` pour rester
cohérent si le CSS impose une contrainte de hauteur : la hauteur est désormais écrite explicitement,
comme le fait déjà EB.

## 3. Pourquoi la bascule x/y suffit, et pourquoi le sélecteur de rapports n'est pas nécessaire

Une grille 10 × 100 transposée s'affiche comme un 100 × 10 : rectangle allongé, **cases carrées**,
aucune distorsion. Le rapport du canevas suit tout seul.

Les rapports **forcés** (par exemple 1:1 sur une grille 100 × 10, qui étire les cases) demanderaient
deux échelles distinctes en x et en y. Aujourd'hui il n'y en a qu'une : `cellScale`, utilisée pour
le rendu, la conversion écran → case, l'ancrage du zoom et le calcul de débordement. Tant que
`cellScale` est unique, un rapport forcé dessinerait juste mais casserait le pointage, le zoom et
le recadrage. **Décision : ne pas livrer les rapports forcés**, la bascule couvre le besoin.

Si un jour ils sont voulus : introduire `cellScaleX` / `cellScaleY` aux quatre endroits cités
ci-dessus, plus la conversion écran → case, avant tout ajout d'interface.

## 4. Bascule x/y — spécification

- **État** : `SimulationSettings.transpose: Boolean = false`, déclaré avec
  `@EncodeDefault(EncodeDefault.Mode.NEVER)` comme `saturationMin` (`core/.../model/model.kt`,
  autour de la ligne 1366), donc absent des fichiers tant qu'il est faux : rétrocompatibilité
  assurée, aucun modèle existant ne change.
- **Interface** : un `Switch` Bulma dans la barre d'outils de la vue simulation, à côté du plein
  écran et de recadrer. Libellé court (« x ↔ y ») et état visible.
- **Rendu** : le tampon est rempli transposé — la case `(x, y)` va au pixel `(y, x)` d'un tampon
  `cellsH × cellsW`. Tout l'aval (dessin mis à l'échelle du canevas) reste inchangé.
- **Pointage** : la conversion écran → case transpose le résultat
  (`SimulatorViewController.kt`, lignes ~675-676 : `floor((unitX − offsetX) / cellScale)`).
  Le zoom ancré sous le curseur (lignes ~791-795) fonctionne alors sans changement, puisqu'il
  raisonne en coordonnées de case.
- **Modèle intact** : formules, comportements, mesures, export voient toujours `(x, y)` dans
  l'orientation d'origine. La transposition est **purement visuelle**. À écrire dans l'aide, sinon
  on croira que la grille a tourné.
- **Courbes** : ne pas les réajuster. `ModelController.resizeCharts()` se cale sur
  `chartsFrame.root.clientHeight` et sort tôt quand `gridPixelHeight < 120`. La seule chose qui
  doit remonter, c'est la **zone d'édition** sous la grille.

## 5. Pièges connus

- **`gridPixelHeight`** (`SimulatorViewController.kt`, ~141) vaut `display.clientHeight` : il sert
  de repli à `resizeCharts`. Avec une grille plate il vaut la hauteur réelle de la grille, pas
  celle du canevas. Vérifier qu'aucune autre mise en page ne s'y accroche.
- **`clampOffset()`** (~318) calcule le débordement à partir de `cellScale` : avec une largeur de
  canevas supérieure à la largeur de la grille, il ne doit pas recentrer la grille à chaque
  redimensionnement. Le décalage de repos (centrage) doit être appliqué **avant** le clamp, et le
  clamp ne doit rogner que du côté où la grille dépasse réellement (zoom > 1).
- **Recadrage** : le rectangle de recadrage et la zone de sélection utilisent les mêmes
  coordonnées que le pointage ; tester les deux avec la bascule active.
- **Alignement au pixel** : garder des cases de taille entière quand c'est possible ; le canevas
  peut avoir une largeur non multiple de `cellsW`, c'est le centrage qui absorbe le reste.
- **Ne pas oublier EB** : `Endless_Bloom/.../SimulatorViewController.kt` écrit déjà
  `display.style.height = "${cssHeight}px"` sans `aspect-ratio` (~234-256) ; il lui manque la
  largeur fixe, le centrage et la bascule. Les deux applications doivent se comporter à l'identique.

## 6. Plan de vérification

1. Grille 100 × 10 : largeur du canevas = largeur de la fenêtre, hauteur au dixième, cases
   carrées, grille centrée ou calée à gauche (choix à confirmer), zone d'édition remontée.
2. Grille 10 × 100 : canevas large, grille étroite centrée ; bascule x/y → grille à plat occupant
   la largeur, hauteur au dixième.
3. Cliquer une case connue dans les deux orientations : la case sélectionnée est bien celle
   cliquée (témoin : le panneau d'inspection affiche ses propriétés).
4. Zoom 200 % puis molette ancrée sous le curseur, dans les deux orientations.
5. Recadrage, puis bascule : le rectangle reste cohérent.
6. Pas de comportement (lancer 10 pas) : les agents se déplacent comme avant, la bascule ne change
   que l'image.
7. Recharger le modèle : la bascule est conservée, et un modèle qui ne la mentionne pas s'ouvre
   normalement.

## 7. Aide et documentation à mettre à jour

- `web/webroot/help.html`, section d'affichage (§2.2) : largeur fixe, hauteur au rapport de la
  grille, bascule purement visuelle.
- `core/.../i18n/french.kt` : libellés de la bascule.
- Ce document, une fois le travail fait : le remplacer par la règle effective, ou le supprimer.
