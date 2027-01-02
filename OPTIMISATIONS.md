# Optimisations de performance — NetBioDyn Forever

Compte rendu des optimisations du moteur : mesure, code touché, preuves de non-régression, bilan
et pistes suivantes. Chaque patch est appliqué à **Endless_Bloom** en même temps qu'à Forever,
les deux moteurs étant identiques.

| | NetBioDyn Forever | Endless_Bloom |
|---|---|---|
| 1. Table des voisins dans la diffusion | `9775b410` | `5b6efe64` |
| 2. Comptes de voisins en tableau dense | `3d04e85e` | `8f43d58f` |
| 3. Tables denses production / évaluateur de champ | `02c0b0a7` | `ab14500b` |
| 4. Position calculée sans allocation | `02c0b0a7` | `ab14500b` |

Point de départ : analyse au profileur JFR (JDK 21) sur les trois modèles de la galerie
(`Autopulse2`, `GoL_Engine`, `GoL_Modifiers`) et sonde de débit
(`core/src/jvmTest/.../PerformanceProbe.kt`).

---

## 1. Protocole de mesure, et ses limites

- **Sonde** : `PerformanceProbe`, inactive sauf `PERF_PROBE=true` ; échauffement 2 × 20 pas puis
  N pas chronométrés (`PERF_STEPS`). Elle imprime aussi une **empreinte** de l'état final
  (`agents.contentHashCode()` et la somme de chaque champ) : deux exécutions doivent la donner
  identique — c'est la preuve qu'une optimisation ne change pas la trajectoire.
- **Profileur** : `JAVA_TOOL_OPTIONS=-XX:StartFlightRecording=…,settings=profile`, puis
  `jfr print --json --events jdk.ExecutionSample` (autotemps = méthode au sommet de la pile) et
  `jdk.ObjectAllocationSample` (poids alloué par classe).
- **Limite, constatée à la dure** : sur cette machine partagée, deux exécutions du **même code**
  diffèrent de 10 à 25 %. Un lot « sans changement » a même montré −21 % sur un modèle que le
  patch ne touchait pas. Donc : les comparaisons entre lots successifs ne valent rien ; seules
  comptent (a) les mesures **alternées** dans la même fenêtre de temps et (b) le profileur, qui
  dit si une méthode ou une allocation a réellement disparu. Pour un gain attendu sous ~10 %, il
  faut un banc JMH (piste F).

```sh
PERF_PROBE=true PERF_STEPS=300 ./gradlew :core:jvmTest --tests "*PerformanceProbe*" --rerun-tasks
```

---

## 2. Optimisation 1 — la diffusion réutilise la table des voisins

### Problème

La boucle de champs de `processCell` recalculait, **par case, par champ et par pas**, ce qui ne
dépend que de la case :

```kotlin
for (allowed in field.allowedDirection) {
    if (!field.toric && crossesBorder(position, allowed, width, height)) continue
    val index = simulation.moveIndex(i, allowed)                 // 2 divisions + 2 modulos
    permeableSum += (grainAtIndex(index)?.fieldPermeable?.get(field.id) ?: 1f)   // 2 accès Map
}
```

Soit 640 000 appels à `moveIndex` par pas sur GoL_Engine (2 champs × 8 directions × 40 000
cases). Au profileur : **`moveIndex` 25,3 %** du temps.

### Solution

```kotlin
// une fois, à l'init
private val directionSlot = IntArray(Direction.entries.size) { CellContext.DIRECTIONS.indexOf(Direction.entries[it]) }
private val hasNonToricField = model.fields.any { !it.toric }
private val permeability = FloatArray(model.fields.size * entityStride) { 1f }   // entity × champ

// une fois par case
val neighbourBase = i * CellContext.DIRECTIONS.size
var borderMask = 0
if (hasNonToricField) for (k in DIRECTIONS.indices) { … crossesBorder … }

// dans les boucles
val k = directionSlot[allowed.ordinal]
if (!field.toric && borderMask and (1 shl k) != 0) continue
permeableSum += permeabilityAt(slot, neighbourIndex[neighbourBase + k])
```

`neighbourIndex` (construite à l'init) est enfin utilisée par la diffusion ; le masque des bords
n'est calculé que si un champ ne boucle pas ; la perméabilité passe en table dense (1 par
défaut, 1 pour une case vide). **Ordre des sommes inchangé.**

### Effet

`moveIndex` : 25,3 % → **0,2 %**. Débit (150 pas, même protocole) : GoL_Engine 20,4 → 15,3 ms/pas
(−25 %), Autopulse2 14,0 → 12,7 (−10 %), GoL_Modifiers inchangé (aucun champ).

---

## 3. Optimisation 2 — les comptes de voisins passent en tableau dense

### Problème

`cell.counts` et `cell.visibleCounts` étaient des `HashMap<Int, Int>` vidés, remplis puis relus
**pour chaque case et chaque pas** : huit `get`/`put` avec clé et valeur encadrées (`Integer`),
un nœud alloué par type présent. Au profileur : `Integer.equals` 13,3 %, `putVal` 3,7 %,
`HashIterator` 2,8 %, `getNode` 2,6 %, et 13,9 % du poids des allocations (`HashMap$Node`).

### Solution

`model.kt` — `NeighbourCounts` : un `IntArray` dense indexé par identifiant d'agent.

```kotlin
class NeighbourCounts(initialSize: Int = DEFAULT_SIZE) {
    private var values = IntArray(maxOf(initialSize, OFFSET))
    fun clear() { values.fill(0) }
    operator fun get(id: Int): Int = if (id + OFFSET in values.indices) values[id + OFFSET] else 0
    operator fun set(id: Int, value: Int)      // agrandit au besoin
    fun add(id: Int, amount: Int = 1)          // agrandit au besoin
    fun forEachPresent(limit: Int, action: (Int, Int) -> Unit)   // types 0..limit-1
    companion object { const val OFFSET = 2; const val DEFAULT_SIZE = 8 }
}
fun countsOf(vararg pairs: Pair<Int, Int>): NeighbourCounts   // tests et tutoriels
```

Pièges tenus :

- **sentinelles** : `-1` (tous les agents) et `-2` (cases vides) décalées de `OFFSET = 2` dans le
  même tableau — `count(-1)` et `count(-2)`, écrites par les modèles quand un prédicat graphique
  est converti en formule (`EmptyCellsCountTest`), répondent comme avant ;
- **identifiant inconnu** : `get` rend 0 hors bornes, comme `map[id] ?: 0` ;
- **un tableau par contexte de thread** (`CellContext` vit dans un `ThreadContext`) ;
- **API** : `agentCounts` change de type dans l'évaluateur ; le masque de voisinage parcourt les
  types au lieu des entrées de la Map ; le tutoriel web et `NeighbourSetTest` passent par
  `countsOf(...)`.

### Effet

`Integer.equals` : 13,3 % → **3,6 %**, `HashMap.putVal` sort du palmarès. Débit (minima de
3 × 300 pas, mesuré en alternance avec/sans le patch) : Autopulse2 9,40 → **7,58** ms/pas,
GoL_Engine 13,57 → **12,53**, GoL_Modifiers 3,67 → **3,49**.

---

## 4. Optimisation 3 — tables denses dans la boucle de champs

### Problème

Deux accès `Map` restaient **par case et par champ** :

```kotlin
(entity?.fieldProductions?.get(field.id) ?: 0f) + …
val evaluated = context.evaluators[field.id]?.evaluateField(diffused) ?: diffused
```

160 000 consultations par pas sur GoL_Engine. Au profileur : `HashMap.getNode` 5,8 %.

### Solution

```kotlin
// production d'une entité pour un champ : table dense, 0 par défaut, remplie à l'init
private val entityFieldProduction = FloatArray(model.fields.size * entityStride)

// évaluateur de champ par slot — DANS ThreadContext, pas au niveau du simulateur
private inner class ThreadContext(…) {
    val fieldEvaluators: Array<FieldEvaluator?> =
        Array(model.fields.size) { evaluators[model.fields[it].id] }
}
```

**Piège, qui a coûté une régression** : `ensureThreadContexts` crée des évaluateurs **par
thread** (`createFieldEvaluators(createEvaluator(this))`), parce qu'un `FormulaFieldEvaluator`
porte de l'état (x, y, comptes de voisins). Une table construite une fois au niveau du
simulateur faisait donc travailler tous les threads sur les évaluateurs du thread principal :
la trajectoire de `modele_complique_zombies.netbiodyn` changeait (`ReactionTrajectoryTest`). La
table doit vivre dans `ThreadContext`. Le test de trajectoire est ce qui l'a révélé.

### Effet

`HashMap.getNode` sort du profil (5,8 % → sous le seuil d'affichage). Empreintes identiques,
429 tests NF / 468 tests EB.

---

## 5. Optimisation 4 — la position d'une case n'est plus allouée par pas

### Problème

`processCell` appelait `simulation.toPosition(i)` pour **chaque** case et chaque pas : deux
divisions et un objet `Position` (4,7 à 6,5 % du poids des allocations), alors que la doc de la
méthode dit elle-même « only to be used for printing, it's slow ».

### Solution

```kotlin
// coordonnées sur place : une seule division sur une grille plate (depth == 1)
val z = if (simulation.depth > 1) i / simulation.levelSize else 0
val rest = i - z * simulation.levelSize
val y = rest / simulation.width
val x = rest - y * simulation.width
cell.position = null                     // invalidé pour cette case
```

`CellContext.cellPosition()` construit la `Position` **à la demande** — seuls les modèles à mur
fermé (ou à conditions de bord sur un produit) la lisent. `Position` reste un `data class`
immuable : aucune mutation d'objet partagé.

### Effet

`Position` sort des allocations (6,5 % → absent du profil). Empreintes identiques, mêmes suites.

---

## 6. Profil, avant et après (autotemps, trois modèles)

| méthode | avant | après 1 | après 2 | après 3+4 |
|---|---|---|---|---|
| `Simulator.processCell` | 30,7 % | 46,1 % | 55,8 % | 51,0 % |
| `Simulation.moveIndex` | 25,3 % | 0,2 % | 0,2 % | — |
| `Integer.equals` | 9,5 % | 13,3 % | 3,6 % | — |
| `HashMap` (`putVal`/`getNode`/`HashIterator`) | ~13 % | ~10 % | ~6 % | `getNode` absent ; `HashIterator` 5,1 % |
| évaluation de formules (`evaluate` ×2) | 5,9 % | 8,1 % | 6,1 % | 8,0 % |
| `Behaviour.applicable` | 3,9 % | 3,4 % | 7,5 % | 5,9 % |
| `Simulator.permeabilityAt` | — | 3,2 % | 3,4 % | 4,0 % |
| `IntegerValue.box` | — | — | 1,3 % | 2,7 % |

Allocations après 3+4 : `IntegerValue` 28,0 %, `Object[]` 15,4 %, `ArrayList` 12,9 %, itérateur
de `LinkedHashMap` 12,5 %, `ArrayList$Itr` 4,9 %, `BooleanValue` 4,2 %, `Agent` 3,8 %.
`Position` et `HashMap$Node` ont disparu.

`processCell` grossit parce que le travail s'y inline : c'est le même travail, moins cher.

### Bilan chiffré

| étape | Autopulse2 | GoL_Engine | GoL_Modifiers |
|---|---|---|---|
| avant tout (150 pas) | 14,0 ms/pas | 20,4 ms/pas | 3,7 ms/pas |
| après 1 (150 pas) | 12,7 | 15,3 | 3,9 |
| après 2 (300 pas, min. de 3, en alternance) | 9,40 → **7,58** | 13,57 → **12,53** | 3,67 → **3,49** |
| après 3+4 (300 pas) | 8,06 | 14,55 | 3,25 |

Les deux dernières lignes ne sont **pas** comparables entre elles : la machine a dérivé pendant la
séance (tous les modèles ralentissent au fil des heures, y compris sans changement de code). Ce
qui est établi pour 3 et 4, c'est la disparition de `HashMap.getNode` et de `Position` du profil,
pas un gain de paroi mesurable.

---

## 7. Ce qui ne change pas

- **Les modèles** : `CellContext`, `NeighbourCounts` et `Position` sont des objets d'exécution,
  jamais sérialisés ; le format `.nbd2`, la galerie, les modèles enregistrés et la sortie NISMA
  sont inchangés.
- **Les usages** : `count(id)`, `count(-1)`, `count(-2)`, `count({0,1})`, `countEmpty()`,
  `onAgent(id)` donnent les mêmes valeurs ; l'interface n'est pas touchée.
- **Les trajectoires** : aucune somme flottante réordonnée, aucun tirage déplacé. Empreintes
  identiques après chaque étape :

```
150 pas   Autopulse2 agents=-2061849680 champs=[938.324585]
          GoL_Engine agents=-810571634  champs=[0.000000,2.251893]
          GoL_Modifiers agents=969068095 champs=[]
300 pas   Autopulse2 agents=1830075643 champs=[1211.827026]
          GoL_Engine agents=1920451630 champs=[0.000000,2.251923]
          GoL_Modifiers agents=-283088213 champs=[]
```

- **Tests** : 429 tests NF, 468 tests EB, 0 échec ; `ReactionTrajectoryTest` (modèles de
  référence), `EmptyCellsCountTest` (`count(-1)`/`count(-2)`), `NeighbourSetTest` (masque),
  `SimulationTest:392` (champ non torique), `ParallelUpdateVerificationTest`.

---

## 8. Pistes suivantes

D'après le dernier profil (après 3+4) :

| piste | gain attendu | effort | risque |
|---|---|---|---|
| **A. Évaluateur primitif** — `evalBoolean`/`evalFloat` sans `Value` pour `Behaviour.applicable` et les formules de champ. `IntegerValue` = 28 % des allocations, `evaluate` 8 % du CPU, `applicable` 5,9 % | 8 à 12 % | moyen-élevé | moyen |
| **B. Vue des voisins sans allocation** — `neighboursFor` construit huit `Pair`, huit `Agent` et huit `FloatArray` par comportement retenu (`Object[]` 15,4 %, `ArrayList` 12,9 %, `Agent` 3,8 %) | 4 à 6 % | moyen | moyen |
| **C. Collecteur sans `LinkedHashMap`** — `all.keys.sorted()` par pas, `HashSet`/`LinkedHashSet` de `resolveConflicts`, itérateur de `LinkedHashMap` 12,5 % des allocations + 5,1 % du CPU | 3 à 5 % | moyen | moyen (déterminisme) |
| **D. Élagage des cellules vides** — GoL_Engine évalue `count(0)==3` sur ~39 000 cellules vides par pas ; un minimum d'agents requis par comportement permettrait de les sauter | 5 à 10 % sur grille creuse | élevé | élevé |
| **E. Pool de threads** — `executorFor`/`splitIntoBlocks` à chaque pas, attente sur les `Future` ; à conditionner à une mesure séquentiel/parallèle au seuil de 10 000 cases | 2 à 4 % | faible-moyen | faible |
| **F. Banc JMH** — instrument indispensable pour mesurer des gains < 10 % sur cette machine | — | moyen | nul |

Ordre conseillé : **F** d'abord si l'on veut chiffrer quoi que ce soit de fin, sinon **A**, puis
**B** et **C** ; **D** seulement si les grilles creuses sont un cas d'usage réel ; **E** après
une mesure séquentiel/parallèle.

---

## 9. Portage vers Endless_Bloom

Les quatre patchs y sont déjà (commits `5b6efe64`, `8f43d58f`, `ab14500b`). Si le portage devait
être refait ailleurs, vérifier :

- `core/.../model/simulator.kt` : `directionSlot`, `hasNonToricField`, `permeability`,
  `entityFieldProduction`, `permeabilityAt`, `fieldEvaluators` **dans `ThreadContext`**, masque de
  bord, deux boucles de champ, écriture des comptes, coordonnées sur place, `applyActions` ;
- `core/.../model/model.kt` : `NeighbourCounts` + `countsOf`, types de `counts` et
  `visibleCounts`, corps de `hideNeighboursBehind`, `CellContext.position` nullable +
  `cellPosition()` ;
- `core/.../model/evaluator.kt` : type de `agentCounts`, masque `neighbourTypesMask`, trois
  lectures (`count`, `onAgent`, `countOfSet`) ;
- `web/.../tutorial/formulas.kt` : imports et `countsOf(...)` ;
- tests : `NeighbourSetTest` (conversion via `countsOf`) ;
- vérification : `PERF_PROBE=true` (sonde présente dans NF seulement — la recopier si besoin),
  empreintes identiques à 150 et 300 pas, puis les suites complètes.
