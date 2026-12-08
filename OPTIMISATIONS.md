# Optimisations de performance — NetBioDyn Forever

Compte rendu des deux optimisations du moteur : mesure, code touché, preuves de non-régression,
et ce qui reste à faire. Le même patch a été appliqué à **Endless_Bloom**, qui partage le moteur.

| | NetBioDyn Forever | Endless_Bloom |
|---|---|---|
| Optimisation 1 — table des voisins | `9775b410` | `5b6efe64` |
| Optimisation 2 — comptes de voisins denses | `3d04e85e` | `8f43d58f` |

Point de départ : analyse au profileur JFR (JDK 21) sur les trois modèles de la galerie, plus une
sonde de débit (`core/src/jvmTest/.../PerformanceProbe.kt`).

---

## 1. Protocole de mesure

- **Sonde** : `PerformanceProbe`, inactive sauf `PERF_PROBE=true` ; échauffement 2 × 20 pas,
  puis N pas chronométrés. `PERF_STEPS` fixe N. Elle imprime aussi une **empreinte** de l'état
  final (`agents.contentHashCode()` et la somme de chaque champ) : deux exécutions doivent la
  donner identique.
- **Profileur** : `JAVA_TOOL_OPTIONS=-XX:StartFlightRecording=…,settings=profile`, puis
  `jfr print --json --events jdk.ExecutionSample` ; on compte la méthode au sommet de chaque
  pile (autotemps).
- **Bruit** : la machine est partagée, l'écart entre deux exécutions identiques atteint ±10 %
  (voire 25 % sur un modèle court). Les chiffres retenus sont donc des **minima de 3
  exécutions**, et seules les comparaisons faites dans le même protocole sont valables.

Commandes :

```sh
PERF_PROBE=true PERF_STEPS=300 ./gradlew :core:jvmTest --tests "*PerformanceProbe*" --rerun-tasks
```

---

## 2. Optimisation 1 — la boucle de diffusion réutilise la table des voisins

### Problème

La boucle de champs de `processCell` recalculait, **par case, par champ et par pas**, ce qui ne
dépend que de la case :

```kotlin
for (allowed in field.allowedDirection) {
    if (!field.toric && crossesBorder(position, allowed, width, height)) continue
    val index = simulation.moveIndex(i, allowed)                 // 2 divisions + 2 modulos
    permeableSum += (grainAtIndex(index)?.fieldPermeable?.get(field.id) ?: 1f)   // 2 accès Map
}
for (opposite in field.oppositeDirections) { … même chose … }
```

Soit 640 000 appels à `moveIndex` par pas sur GoL_Engine (2 champs × 8 directions × 40 000
cases). Au profileur : **`moveIndex` 25,3 %** du temps, plus une part des `HashMap`.

### Solution

```kotlin
// une fois, à l'init du simulateur
private val directionSlot = IntArray(Direction.entries.size) { CellContext.DIRECTIONS.indexOf(Direction.entries[it]) }
private val hasNonToricField = model.fields.any { !it.toric }
private val permeability = FloatArray(model.fields.size * grainStride) { 1f }   // grain × champ

// une fois par case
val neighbourBase = i * CellContext.DIRECTIONS.size
var borderMask = 0
if (hasNonToricField) for (k in CellContext.DIRECTIONS.indices) { … crossesBorder … }

// dans les boucles
val k = directionSlot[allowed.ordinal]
if (!field.toric && borderMask and (1 shl k) != 0) continue
permeableSum += permeabilityAt(slot, neighbourIndex[neighbourBase + k])
```

- `neighbourIndex` existait déjà (construite une fois à l'init) : elle n'était pas utilisée par
  la diffusion.
- Le masque des bords n'est calculé que si un champ ne boucle pas.
- La perméabilité passe d'un `Map<Int, Float>` consulté par voisin à une table dense, 1 par
  défaut ; une case vide répond 1.

**Ordre des sommes inchangé** : mêmes opérations dans le même ordre, mêmes valeurs.

### Gain

| modèle | avant | après |
|---|---|---|
| GoL_Engine (2 champs, 40 000 cases) | 20,4 ms/pas | 15,3 ms/pas (−25 %) |
| Autopulse2 (1 champ, 10 000 cases) | 14,0 ms/pas | 12,7 ms/pas (−10 %) |
| GoL_Modifiers (aucun champ) | 3,7 ms/pas | 3,9 ms/pas (inchangé) |

Au profileur, `moveIndex` tombe de **25,3 % à 0,2 %**.

---

## 3. Optimisation 2 — les comptes de voisins passent en tableau dense

### Problème

`CellContext.counts` était un `HashMap<Int, Int>` vidé, rempli puis relu **pour chaque case et
chaque pas** :

```kotlin
cell.counts.clear()
for (k in DIRECTIONS.indices) {
    val id = currentAgents[index]
    if (id >= 0) cell.counts[id] = (cell.counts[id] ?: 0) + 1 else empty += 1
}
cell.counts[COUNT_ALL_AGENTS] = occupiedCount
cell.counts[COUNT_EMPTY_CELLS] = empty
```

Huit `get`/`put` avec clé **et** valeur encadrées (`Integer`), un nœud alloué par type présent,
un `clear` de table. Au profileur : `Integer.equals` 13,3 %, `putVal` 3,7 %, `HashIterator` 2,8 %,
`getNode` 2,6 %, `clear` ~1 %, et 13,9 % du poids des allocations (`HashMap$Node`).

### Solution

`NeighbourCounts` : un `IntArray` dense indexé par identifiant de grain.

```kotlin
class NeighbourCounts(initialSize: Int = DEFAULT_SIZE) {
    private var values = IntArray(maxOf(initialSize, OFFSET))

    fun clear() { values.fill(0) }
    operator fun get(id: Int): Int = if (id + OFFSET in values.indices) values[id + OFFSET] else 0
    operator fun set(id: Int, value: Int) { /* agrandit au besoin */ }
    fun add(id: Int, amount: Int = 1) { /* agrandit au besoin */ }
    fun forEachPresent(limit: Int, action: (id: Int, count: Int) -> Unit) { /* types 0..limit-1 */ }
    companion object { const val OFFSET = 2; const val DEFAULT_SIZE = 8 }
}
fun countsOf(vararg pairs: Pair<Int, Int>): NeighbourCounts   // tests et tutoriels
```

Points qui demandaient attention :

- **les deux sentinelles** : `-1` (tous les agents) et `-2` (cases vides) sont stockées dans la
  même table, décalées de `OFFSET = 2`. `count(-1)` et `count(-2)` — écrites par les modèles
  quand un prédicat graphique est converti en formule (`EmptyCellsCountTest`) — répondent comme
  avant ;
- **identifiant inconnu** : `get` rend 0 hors bornes, comme `map[id] ?: 0` ; `count(999)` reste 0
  au lieu de lever une exception que le `runCatching` transformerait en formule fausse ;
- **un tableau par contexte de thread** : `CellContext` vit dans un `ThreadContext` (un par bloc
  en mode parallèle), donc aucun partage entre threads ;
- **`agentCounts` change de type** dans l'évaluateur (API publique) : le masque de voisinage
  parcourt les types `0..N-1` au lieu des entrées de la Map, le tutoriel web et
  `NeighbourSetTest` passent par `countsOf(...)` ;
- **capacité initiale de 8** : agrandir coûte une copie, et la plupart des modèles tiennent dedans.

### Gain (minima de 3 × 300 pas, optimisation 1 déjà en place)

| modèle | sans opt. 2 | avec opt. 2 |
|---|---|---|
| Autopulse2 | 9,40 ms/pas | **7,58 ms/pas** (−19 %) |
| GoL_Engine | 13,57 ms/pas | **12,53 ms/pas** (−8 %) |
| GoL_Modifiers | 3,67 ms/pas | **3,49 ms/pas** (−5 %) |

Au profileur : `Integer.equals` **13,3 % → 3,6 %**, `HashMap.putVal` sort du palmarès,
`HashMap$HashIterator` 2,8 % → 2,4 %.

---

## 4. Profil avant / après (autotemps, trois modèles)

| méthode | avant | après opt. 1 | après opt. 2 |
|---|---|---|---|
| `Simulator.processCell` | 30,7 % | 46,1 % | 55,8 % |
| `Simulation.moveIndex` | 25,3 % | 0,2 % | 0,2 % |
| `Integer.equals` | 9,5 % | 13,3 % | 3,6 % |
| `HashMap` (putVal/getNode/HashIterator/clear) | ~13 % | ~10 % | ~5 % |
| évaluation de formules (`evaluate`) | 5,9 % | 8,1 % | 6,1 % |
| `Behaviour.applicable` | 3,9 % | 3,4 % | 3,4 % |
| `Simulator.permeabilityAt` | — | 3,2 % | 6,1 % |
| `NeighbourCounts.add` | — | — | 2,6 % |

`processCell` grossit parce que le travail s'y inline : c'est le même travail, moins cher.

---

## 5. Ce qui ne change pas

- **Les modèles** : `CellContext` et `NeighbourCounts` ne sont pas sérialisés ; le format
  `.nbd2`, la galerie, les modèles enregistrés et la sortie NISMA sont inchangés.
- **Les usages** : `count(id)`, `count(-1)`, `count(-2)`, `count({0,1})`, `countEmpty()`,
  `onAgent(id)` donnent les mêmes valeurs ; l'interface n'est pas touchée.
- **Les trajectoires** : aucune somme flottante réordonnée, aucun tirage déplacé. Empreintes
  identiques avant/après chaque optimisation :

```
150 pas   Autopulse2 agents=-2061849680 champs=[938.324585]
          GoL_Engine agents=-810571634  champs=[0.000000,2.251893]
          GoL_Modifiers agents=969068095 champs=[]
300 pas   Autopulse2 agents=1830075643 champs=[1211.827026]
          GoL_Engine agents=1920451630 champs=[0.000000,2.251923]
          GoL_Modifiers agents=-283088213 champs=[]
```

- **Tests** : 429 tests NF, 468 tests EB, 0 échec. Les chemins sensibles sont couverts :
  `EmptyCellsCountTest` (`count(-1)`, `count(-2)`), `NeighbourSetTest` (masque de types),
  `SimulationTest:392` (champ non torique), `ReactionTrajectoryTest` et
  `ParallelUpdateVerificationTest` (trajectoires).

---

## 6. Ce qui reste (pistes non faites)

D'après le dernier profil :

1. **Évaluateur primitif** — `IntegerValue` et les évaluations de formules pèsent encore ~6-8 % du
   CPU et l'essentiel des allocations : un chemin `evalBoolean`/`evalFloat` sans `Value` pour
   `Behaviour.applicable` supprimerait le boxing.
2. **Vue des voisins sans allocation** — `neighboursFor` construit huit `Pair`, huit `Agent` et
   huit `FloatArray` par comportement retenu, alors que `CellContext` porte déjà ces données.
3. **Collecteur et résolution de conflits** — `all.keys.sorted()` par pas et les `HashSet` de
   `resolveConflicts` (2,4 % d'itérateurs de Map) : un tableau indexé par case garderait le même
   ordre déterministe sans tri.
4. **`toPosition` par case** — une `Position` allouée par case et par pas, alors que la doc de la
   méthode dit elle-même « for printing, it's slow ».
5. **Élagage des cellules vides** — GoL_Engine évalue `count(0)==3` sur 39 000 cellules vides par
   pas ; un minimum d'agents requis par comportement permettrait de sauter les cases sans voisin
   occupé.
6. **Pool de threads** — `executorFor` et `splitIntoBlocks` à chaque pas, attente sur les
   `Future` (`AQS$ConditionNode` 3,3 % avant optimisation).

---

## 7. Portage vers Endless_Bloom

Les deux patchs y sont déjà appliqués (commits `5b6efe64`, `8f43d58f`). Si le portage devait être
refait ailleurs, les points à vérifier sont :

- `core/.../model/simulator.kt` : déclarations `directionSlot` / `hasNonToricField` /
  `permeability` / `permeabilityAt`, masque de bord dans `processCell`, deux boucles de champ,
  écriture des comptes (`cell.counts.add`, sentinelles), et `applyActions` (comptes locaux) ;
- `core/.../model/model.kt` : classe `NeighbourCounts`, `countsOf`, types de `counts` et
  `visibleCounts`, corps de `hideNeighboursBehind` ;
- `core/.../model/evaluator.kt` : type de `agentCounts`, masque `neighbourTypesMask`, trois
  lectures (`count`, `onAgent`, `countOfSet`) ;
- `web/.../tutorial/formulas.kt` : imports et `countsOf(...)` ;
- tests : `NeighbourSetTest` (conversion via `countsOf`) ;
- vérification : `PERF_PROBE=true` (sonde présente dans NF seulement — la recopier si besoin),
  empreintes identiques, puis les suites complètes.
