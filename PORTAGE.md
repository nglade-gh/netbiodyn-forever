# Portage entre Endless Bloom et NetBioDyn Forever

Ce document existe pour une raison précise : quatre fichiers ont été oubliés lors de
portages successifs alors qu'ils compilaient des deux côtés, et chaque oubli a coûté
une tentative de portage ratée, une explication et une reprise. Lire ce fichier
**avant** de porter quoi que ce soit.

Les deux dépôts sont jumeaux : même noyau, même vue web, même format de fichier. La
seule différence de fonctionnalité est celle des **blocs d'exécution**, présents dans
Endless Bloom seulement.

## État au dernier audit

| | Endless Bloom | NetBioDyn Forever |
|---|---|---|
| Tests du noyau | 662 (669 après portage du langage) | 649 |
| Build web | vert | vert |

**Chantier du 17 décembre 2026 (harmonisation du langage) — NF livré, EB à porter.** Forever est
sur `main = ab57a005` (branche `language-harmonisation`), 649 tests verts : `AddAgent`/`EraseAgent`/
`AddSensor`/`EraseSensor` à forme explicite (`rect|circle|line|point|world`, raccourcis `r|c|l|p|w`) et
id du monde (0 implicite, forme courte pour `world` seule), `AddProduct(agent, dx, dy)` et
`AddProduct(agent, N)` selon les parois du comportement, `Within` supprimé au profit des commandes
capteur explicites, anciens noms refusés avec message de réécriture, modèles portés, aide/README/
help.html/MESURES.md/i18n à jour. Pour Endless Bloom : porter `actions.kt`, `simulator.kt` (en
préservant `executionBlocks`), tests (`SensorCommandsTest`, `ShapeActionsTest`, `ActionTest`,
`LanguageHarmonisationTest`), modèles Gallery/webroot, aide et docs ; remettre ce fichier identique
dans les deux dépôts et passer le build EB (attendu ~669 tests).

L'écart de 25 tests est dû aux tests propres aux blocs d'exécution d'Endless Bloom
(`ExecutionBlockTest.kt`, `ExecutionBlockRunTest.kt`, `DuplicateCopyTest.kt`,
`BlockLinkingTest.kt`). Aucun autre écart de test.

**Portage du 17 décembre 2026 (comportements engendrés)** : le déplacement et la demi-vie d'un agent
engendrent désormais des comportements explicites dans la liste (`[From proxy NomAgent (A,id)] Déplacement`
et `... Demi-vie`), liés au proxy par `grainProxy`, synchronisés dans les deux sens, supprimés avec le
proxy ou à la fermeture d'une probabilité nulle ; en EB ils sont instanciés dans le premier bloc
d'exécution. Une édition hors des paramètres du proxy demande confirmation, coupe le lien (le préfixe
est retiré) et remet le proxy à zéro. État : NF `6e1deb8e`, EB `4654344a3` ; tests 642 (NF) / 662 (EB)
verts ; les trajectoires de référence des trois modèles portant une demi-vie sont actualisées
(changement de sémantique voulu).

**Dernier portage (16 décembre 2026)** : les prédicats des conditions aux limites (par cible, formule
ou lignes graphiques, `validateBoundaryPredicate`, `hasGeometryPredicates`) sont passés de Forever
vers Endless Bloom. Au passage, EB a reçu le report des propriétés lors d'un déplacement vers une
case vide (`PropertyStore.copyCurrentToNext`, copie depuis la case de départ, nettoyage de la case
quittée) que Forever avait et pas lui : sans cela, un agent qui bouge en EB repart avec des
propriétés à 0.

**Portage du 16 décembre 2026** : la duplication (bouton Dupliquer sur chaque ligne :
comportements, modificateurs, mesures, géométries ; nom `Nom_1`, `Nom_2`, `Nom_1_1` sur une copie
de copie) est passée de Forever vers Endless Bloom, où seuls comportement et modificateur l'avaient.

**Portage du 16 décembre 2026** : la simplification des géométries (un masque et une
seule table de cibles par géométrie, migration de l'ancienne clé `boundaries`, recouvrement
entre géométries aux conditions différentes) est passée de Forever vers Endless Bloom.

**Portage du 15 décembre 2026** : Endless Bloom a reçu `Within(S)`/`AsAgent`,
le renommage anglais Sensor, la section Sensors en mode normal, le motif `[\s\S]`
des appels d'action et tout le chantier `GEOMETRY.md` (noyau, modificateurs,
éditeur, superposition, aide). Les deux dépôts sont sur `main` ; EB ajoute `E`
(code 2) aux `ActivationTarget`, d'où `S` = 4 et `G` = 5 contre 3 et 4 dans Forever.

**Portage du 16 décembre 2026 (loupe de grille)** : ajout de la loupe +/- de la fenêtre de
tracé (indépendante du zoom molette, clic droit pour dézoomer, facteur 1,2 par clic, minimum 0,2),
avec suivi de l'échelle et du panoramique pour conserver les mêmes cases affichées ; Édition et
Journal remontent/redescendent. Aide contextuelle (infobulles FR/EN) et sections README §4.15 /
help.html §15 dans les deux dépôts. Traductions françaises des nouveaux textes de tutoriels
ajoutées. État : NF `48acfde0`, EB `335571d49` ; tests 632 / 652 verts.

**Portage du 16 décembre 2026 (tutoriels)** : tutoriels interactifs à une action réelle par
étape (premier contact, sélection/édition, stencil, nouveau tutoriel Mesures et géométries
d'après `MASS_geom2.nbd2`), galerie enrichie de `MASS_geom2.nbd2` et `nematics.netbiodyn` avec
vignettes et mots-clés, README §4.14 et help.html §14. Endless Bloom conserve son libellé
d'explorateur (blocs d'exécution, On/Off switch) et l'ordre de son menu de tutoriels. Tests
inchangés : 632 (NF) / 652 (EB).

**Portage du 16 décembre 2026** : les exports de données personnalisés (`Export`, colonnes
typées, prédicat global, CSV, `Set(X, id, ON|OFF)`, `IsActive(X, id)`, `WriteExport(id)`,
explorateur sous les courbes et éditeur) sont passés de Forever vers Endless Bloom.
`ActivationTarget` EB ajoute `X` au code 6 (après `E` = 2, `S` = 4, `G` = 5) ; `ExportTest`
(14 tests) et le test `Set(X)` d'`ActivationTargetsTest` sont portés. Les blocs d'exécution,
l'ordre `refreshExplorerSections` et les fichiers propres à EB sont conservés.

## Fichiers propres à Endless Bloom — à ne jamais copier dans Forever

- `core/src/commonTest/kotlin/com/centyllion/model/ExecutionBlockTest.kt`
- `core/src/commonTest/kotlin/com/centyllion/model/ExecutionBlockRunTest.kt`
- `core/src/commonTest/kotlin/com/centyllion/model/DuplicateCopyTest.kt`
- `core/src/jvmTest/kotlin/com/centyllion/model/BlockLinkingTest.kt`
- `web/src/jsMain/kotlin/com/centyllion/client/controller/model/BehaviourReaction.kt`
- `web/src/jsMain/kotlin/com/centyllion/client/controller/model/ExecutionBlockDisplayController.kt`
- `web/src/jsMain/kotlin/com/centyllion/client/controller/model/ExecutionBlockEditController.kt`
- `web/src/jsMain/kotlin/com/centyllion/client/controller/model/FormulaHelp.kt`
- `web/src/jsMain/kotlin/com/centyllion/client/controller/model/executionBlocks.kt`
- `tools/version_deployment.py`

Les blocs d'exécution touchent aussi l'interface, dans `ShowPage.kt` et le contrôleur
de modèle. Copier ces fichiers en bloc dans Forever casse la compilation : Forever
n'a pas les classes correspondantes.

## Divergences légitimes — à conserver, à ne pas « aligner »

**`web/src/jsMain/kotlin/com/centyllion/client/page/ShowPage.kt`** — environ 96 lignes
d'écart, mais presque uniquement de l'**ordre de déclaration** et le nom de la
distribution (`distributionName` : « Endless Bloom » / « NetBioDyn Forever »). Les deux
fichiers portent le même contenu.

Conséquence pratique : **ne jamais copier `ShowPage.kt` d'un dépôt à l'autre.** Une
copie introduit les blocs d'exécution dans Forever et supprime son nom. Les ajouts à
ce fichier se font par patch ciblé, en localisant la déclaration réelle des deux côtés.

## Les pièges déjà rencontrés

Ces fichiers ne ressemblaient pas à des écarts : ils compilaient, ou leur absence ne
se voyait qu'à l'exécution d'une fonctionnalité précise.

- `core/.../model/validation.kt` — chemin de diagnostic des modificateurs. Son absence
  dans Forever faisait échouer un test de diagnostic sans rapport apparent.
- `web/.../client/utils.kt` — `decodeModelAndSimulation`. Sans lui, la galerie de
  Forever ne pouvait pas décoder un modèle importé depuis le disque.
- `web/.../controller/model/GrainDisplayController.kt`,
  `FieldDisplayController.kt`, `ModelController.kt` — les interrupteurs « Show ? ».
  Forever affichait encore des cases à cocher, et le défaut de recochage après
  `Show`/`Hide` subsistait pour la même raison.
- `core/.../model/tools.kt` — `EditTool` vit dans le **noyau**, pas côté web. Chercher
  `tools.kt` sous `web/src` mène à un fichier absent et à une erreur « unresolved
  reference » trompeuse.
- `core/src/commonTest/.../gallery/GalleryDiskTest.kt` — test présent d'un seul côté
  alors que le code testé existait des deux.

## Porter par diff, pas par copie

La méthode qui a échoué quatre fois : partir de la liste des fichiers qu'un sous-agent
dit avoir touchés, et les copier. Elle échoue parce qu'un fichier copié peut manquer
une déclaration ajoutée ailleurs, et parce que `ShowPage.kt` n'est jamais copiable.

La méthode qui a fonctionné : lire `git diff <commit~1> <commit>` côté source, et
appliquer les **hunks** un par un sur le fichier cible, à l'emplacement de ses propres
déclarations. Ensuite comparer `git diff --stat` de la cible à celui du commit source :
les mêmes fichiers, les mêmes volumes. Une différence signale un hunk oublié, avant
même de compiler.

## Procédure de portage

1. **Comparer avant de copier.** Lister les fichiers qui diffèrent et ceux qui
   n'existent que d'un côté, avec le nombre de lignes. Ne jamais partir de la liste
   des fichiers « que le sous-agent dit avoir touchés ».
2. **Classer chaque écart** : identique / propre à EB / divergence légitime / dérive.
   Une dérive se corrige, une divergence légitime se conserve.
3. **Copier les fichiers de code**, jamais ceux de la liste « propres à EB » ni
   `ShowPage.kt`.
4. **Patcher à la main les fichiers divergents**, en lisant les déclarations réelles
   des deux côtés plutôt qu'en devinant leur emplacement.
5. **Compiler et tester les deux dépôts** avant de commiter ; si Forever échoue,
   annuler ses modifications plutôt que le laisser cassé.
6. **Commiter séparément**, avec le portage explicite dans le message.

## Vérification

```bash
./gradlew --offline :core:jvmTest
./gradlew --offline :web:jsBrowserProductionWebpack :web:syncJs
```

Puis, pour l'audit lui-même :

```bash
# fichiers présents seulement dans un dépôt
git ls-files 'core/*' 'web/*' | while read f; do [ -f ../NetBioDyn_Forever/$f ] || echo $f; done

# écarts, du plus gros au plus petit
for f in $(git ls-files 'core/src/*' 'web/src/*'); do
  [ -f ../NetBioDyn_Forever/$f ] && { d=$(diff "$f" ../NetBioDyn_Forever/$f | grep -c '^[<>]'); [ "$d" -gt 0 ] && echo "$d $f"; }
done | sort -rn
```

Un écart non expliqué par l'une des catégories ci-dessus est un défaut, pas une
curiosité : c'est ainsi que les quatre fichiers oubliés ont été retrouvés.
