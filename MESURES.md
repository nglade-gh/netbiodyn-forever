# Mesures et capteurs — document de travail

**Statut** : noyau et **éditeur de mesure** livrés sur la branche `mesure` de NetBioDyn_Forever et
d'Endless_Bloom (création, formes, propriétés, aperçu, diagnostic, aide) ; pas encore de courbes ni de
capteurs de population. Rien n'est allé sur `main` : le concept n'est pas validé.
**Objet** : introduire un troisième type d'élément de modèle, la **mesure**, qui observe des
**capteurs** et récolte des données pour l'analyse — suivi d'agents individuels ou de collections.
**Documents liés** : `TRACE_DONNEES.md` (format des données exportées), `PROJECT_DOCUMENTATION.md`
(format `.nbd2`).

---

## 1. Vocabulaire

**Décision : « mesure » est l'élément de modèle, « capteur » est ce qu'elle observe.** Le mot
« mesure » désigne donc la règle, jamais la cible ; l'interface, l'aide, le `.nbd2` et les
messages d'erreur suivent cette règle sans exception.

- **mesure** — élément de modèle, au même niveau qu'un comportement ou un modificateur. Elle
  possède un identifiant, un nom, un ou plusieurs **capteurs**, des **propriétés de mesure** et,
  si besoin, une **cadence**.
- **capteur** — ce que la mesure observe : une population d'agents sur grille propre, une ou
  plusieurs zones géométriques, ou l'union des deux.
- **propriété de mesure** — valeur calculée par une opération sur le capteur (compte, somme,
  moyenne…) ; ce n'est pas une propriété d'agent, elle n'est stockée sur aucun agent.
- **règle de capteur** — comportement appliqué aux agents d'une population de capteurs ; même
  langage que les comportements d'agents, grille différente.
- **prédicat de mesure** — condition portant sur la valeur d'une propriété de mesure.

Trois sortes d'éléments, désormais :

| Élément | Portée | Déclenchement | Écrit sur |
|---|---|---|---|
| comportement | une case, son voisinage | à chaque pas, par agent | agents, champs |
| modificateur | la simulation entière | période ou condition globale | agents, champs, activation |
| **mesure** | un capteur | cadence propre | **aucun agent** : elle lit et accumule |

Une mesure ne modifie pas la simulation. C'est ce qui la distingue des deux autres : elle observe,
elle n'agit pas. Si une mesure devait agir, ce serait une méta-action d'un modificateur.

**Aucune finalité n'est présupposée.** Les systèmes à membranes, les automates cellulaires, les
systèmes multi-agents, l'écologie, l'épidémiologie posent des questions différentes mais
demandent les mêmes primitives : *où*, *quoi*, *comment résumer*, *quand*. La mesure est définie
par ces quatre axes, indépendamment du modèle qui l'utilise.

| Axe | Ce qu'il décide | Exemples |
|---|---|---|
| **où** — portée | la surface observée | une case, une liste de cases, un rectangle, un cercle, une population d'agents sur grille propre, un capteur mobile |
| **quoi** — objet | ce qu'on lit | présence et type, effectif, âge, une propriété d'agent (nombre, texte, vecteur, booléen), la valeur d'un champ |
| **comment** — réduction | le résumé calculé | compte, somme, moyenne, écart-type, min, max, densité, centroïde, distribution, flux à travers une frontière |
| **quand** — temps | l'échantillonnage | chaque pas, tous les *k* pas, sur événement, fenêtre glissante, cumul |

Composer trois choix sur chaque axe suffit à couvrir l'immense majorité des questions
quantitatives. Ce qui n'est pas une composition de ces axes — la périodicité d'un automate, un
temps de première visite — relève de l'analyse après coup, pas du moteur.

## 2. Les trois formes de capteur

**a) Population sur grille propre.** La mesure possède sa propre grille (dimensions, parois) et
ses propres types d'agents, hétérogènes : des agents capteurs avec leurs propriétés, leurs âges et
leurs règles d'évolution. Ils ne collisionnent ni avec les agents du modèle, ni avec ceux d'une
autre mesure : une grille courante par mesure.

**b) Zones géométriques.** Un ensemble de formes — rectangles, cercles, et toute forme ajoutée plus
tard — dont l'union définit la surface observée. Aucun agent n'y est créé : la zone lit les agents
du modèle qui s'y trouvent.

**c) Union des deux.** L'ensemble des formes **et** des agents capteurs libres, posés sur la
grille principale. Ces agents marquent une position qu'on veut observer (une sonde mobile) ; il
faut alors trancher leur statut : ils occupent une case, donc ils gênent — voir §11.

Le capteur est donc une **surface de lecture**, pas un objet unique : c'est l'union des zones et
des populations qui définit le domaine d'observation.

## 3. Propriétés de mesure — les opérations

Une propriété de mesure est définie par une opération et un domaine. Familles proposées :

- **comptages** — `count(grain)`, `countType({grains})`, `population` (effectif du capteur),
  `empty` (cases libres de la zone), `area` (surface en cases) ;
- **agrégats sur une propriété d'agent** — `sum("masse")`, `mean("masse")`, `min`, `max`,
  `variance` ; l'âge est une propriété comme les autres pour ces opérations ;
- **agrégats spatiaux** — `density(grain)` (compte / surface), `coverage(grain)` (fraction de
  cases occupées), `centroid(grain)` (position moyenne, deux composantes) ;
- **suivi temporel** — `first("masse")`, `last("masse")`, `delta("masse")` (variation depuis
  l'échantillon précédent), `cumulative("masse")` (somme depuis la remise à zéro) ;
- **champs** — `fieldMean(id)`, `fieldMax(id)`, `fieldMin(id)`, `fieldSum(id)`,
  `fieldAt(id, case)`, et le **flux** net d'un champ à travers la frontière du capteur, entrant et
  sortant : une grandeur utile à tout modèle qui couple agents et diffusion, pas seulement aux
  membranes ;
- **distributions** — `histogram("masse", n)` : les effectifs par classe, pas seulement les
  moments ; une moyenne cache deux populations, un histogramme les montre ;
- **croisements** — entre deux capteurs : `fluxBetween(0, 1, grain)`, `distance(0, 1)`,
  `contact(0, 1)` — ce qui traverse, ce qui sépare, ce qui touche ;
- **suivi individuel** — `of(agentId, "masse")` : la propriété d'un agent désigné, voir §7.

Chaque propriété porte son **type** (`int`, `double`, vecteur), sa **cadence** et une éventuelle
**fenêtre** (moyenne sur les `n` derniers pas). Une propriété de mesure est en lecture seule : une
formule ne peut pas l'écrire, seule une action de mesure le peut (§7).

## 4. Prédicats de mesure

Comme les autres familles, ils s'écrivent là où ils ont un sens — et le tableau d'autorisation
(§12) doit gagner deux colonnes : *prédicat de comportement* et *règle de capteur*.

- `measure(0, "proies") >= 10` — valeur d'une propriété de mesure, par identifiant ;
- `measure("Bordure", "densite") > 0.3` — par nom, pour un modèle lisible ;
- `inSensor(0)` — la case courante appartient au capteur 0 (prédicat spatial, utilisable dans un
  comportement d'agent : « appliquer cette règle seulement dans la zone ») ;
- `sensorCount(0, 1)` — nombre d'agents de type 1 dans le capteur 0, sans passer par une
  propriété déclarée ;
- `sensorAge(0, 2)` — âge d'un agent capteur désigné ;
- `tracked(0)` — un suivi est actif sur la mesure 0.

Les prédicats de mesure sont **lisibles partout** : comportement, condition de modificateur,
règle de capteur, et condition d'une autre mesure (pour un capteur conditionnel). Ils ne peuvent
pas écrire : écrire une mesure demande une action de mesure.

Point de sémantique à trancher : un prédicat compare toujours au **dernier échantillon** (§8), donc
à l'état du pas précédent. C'est cohérent (une mesure ne peut pas dépendre de l'état qu'elle est en
train de mesurer) mais doit être dit explicitement dans l'aide, sinon la première analyse sera
fausse d'un pas.

## 5. Accès depuis les comportements d'agents

Un comportement d'agent peut lire une mesure de deux façons :

- par un **prédicat de mesure** dans sa condition, ce qui suffit à moduler son application ;
- par une **lecture de valeur** dans ses actions, pour l'écrire dans une propriété d'agent
  (`set("densite_vue", 0, 0, measure(0, "densite"))`).

C'est le cas d'usage central : « un agent qui se divise quand la densité locale dépasse un seuil »,
« un agent qui change de comportement en entrant dans une zone ». Ces deux formes passent par le
même accès en lecture, et n'exigent aucune modification du moteur de comportements : seule la
table des fonctions disponibles change.

## 6. Règles d'évolution des capteurs

Les agents d'une population de capteurs sont des agents complets : types hétérogènes, propriétés,
âge, règles. Ces règles sont les mêmes que celles des comportements (transformation, division,
mort, déplacement, actions sur propriétés), appliquées **sur la grille du capteur**.

Ce qui change :

- les règles d'un capteur ne voient que **sa** grille (pas de `measure` récursive sur elle-même,
  pas d'accès aux agents du modèle) ;
- une règle de capteur peut lire les mesures du modèle — c'est ainsi qu'un capteur se déplace vers
  une zone dense, ou se divise quand la valeur mesurée change ;
- les agents capteurs n'apparaissent jamais dans `agents.csv`, ni sur la grille principale.

## 7. Actions de mesure — le suivi

Les actions de mesure sont les seules écritures autorisées sur une mesure. Ensemble minimal
proposé :

- `TrackCell(measure, x, y)` — suit une **case** : on enregistre à chaque pas l'occupant de cette
  case, quel qu'il soit ;
- `TrackCells(measure, {(x,y), …})` — suit une **liste de cases** ;
- `TrackRegion(measure, forme)` — suit une **région** (rectangle, cercle, union de formes) : toutes
  ses cases, à chaque pas ;
- `TrackHere(measure)` — suit la case courante d'un agent (sonde mobile, capteur libre) ;
- `Untrack(measure)` — arrête le suivi de la mesure ;
- `TrackSensor(measure)` — suit la population du capteur (naissance, mort, déplacement, propriétés) ;
- `ResetMeasure(measure)` — remet à zéro les accumulateurs et l'historique ;
- `Accumulate(measure, "propriete", expression)` — ajoute une valeur à une propriété cumulative,
  pour les grandeurs qui ne se recalculent pas (flux, comptages d'événements) ;
- `Snapshot(measure)` — force un échantillon hors cadence, par exemple juste avant une remise à
  zéro.

## 7bis. Deux modes de suivi, et le mode positionnel par défaut

**Décision** : le suivi est **positionnel**. On n'enregistre pas des agents, on enregistre des
**lieux** — une case, une liste de cases, une région — et, à chaque pas, l'occupant de chaque case
du lieu, avec toutes ses propriétés.

Ce que cela évite : aucune identité d'agent n'est nécessaire, donc aucune lignée à introduire dans
le noyau, aucun identifiant à maintenir à travers déplacements, transformations et divisions.

Ce que cela donne :

- robuste — un agent qui meurt, se transforme ou est remplacé ne casse aucune série ;
- indifférent au type de modèle — une région d'automate cellulaire, une zone de système
  multi-agents, une maille d'écologie se suivent de la même façon ; une région qui se scinde en
  deux se lit comme deux cibles ;
- réversible — les coordonnées figurent dans la trace, l'analyse peut reconstruire des trajectoires
  par recoupement spatio-temporel.

Ce que cela coûte, et qu'il faudra écrire dans l'aide et dans la documentation du format :

- une série décrit un **lieu**, pas un individu : un agent qui sort de la cible disparaît de la
  série, un autre qui entre y apparaît ;
- deux agents qui échangent leurs places sont indiscernables d'un pas à l'autre ;
- une division dans la cible donne deux occupants : lisible, mais sans lien de parenté ;
- reconstruire une trajectoire individuelle est une **heuristique** (continuité spatiale), à
  documenter comme telle et à ne pas vendre comme un suivi d'agent.

Un mode **individuel** reste possible plus tard, sans casser le mode positionnel : il ajouterait
une colonne `agent` (vide ou `-1` en mode positionnel) et exigerait la lignée de
`TRACE_DONNEES.md` §5. Il n'est pas au programme.

## 8. Ordre d'évaluation dans le pas

Le point le plus délicat, et celui qui décidera de la validité des analyses.

**Décision : échantillonnage en fin de pas**, un pas de retard assumé et documenté.

1. les comportements d'agents s'appliquent sur l'état du pas (parallèle ou séquentiel, selon le
   plan du modèle) ;
2. les règles d'évolution des populations de capteurs s'appliquent sur leur propre grille ;
3. les mesures **échantillonnent** l'état consolidé : comptages, agrégats, zones. L'échantillon
   est estampillé du numéro du pas terminé ;
4. les comportements du pas suivant lisent cet échantillon.

Conséquences à assumer et à documenter :

- une mesure a toujours **un pas de retard** sur l'état qu'elle décrit — c'est le prix de
  l'absence de récursion, et c'est cohérent avec ce que fait un capteur réel ;
- la cadence `k` conserve la date de l'échantillon : un prédicat compare au dernier échantillon
  disponible, pas forcément au pas courant ;
- en mise à jour parallèle, l'échantillon lit l'état consolidé, jamais le tampon interne.

## 9. Échantillonnage, historique, volume

Un échantillon coûte `nombre de propriétés de mesure` valeurs par pas — quelques dizaines
d'octets, sans commune mesure avec la trace individuelle. On peut donc échantillonner à chaque pas
par défaut, et garder un historique borné (fenêtre glissante de `N` pas) pour l'affichage et les
fenêtres mobiles.

Le volume devient un sujet seulement quand une mesure **suit des agents** : là, chaque agent suivi
produit une ligne par pas, et c'est la trace de `TRACE_DONNEES.md`. La règle proposée : la mesure
accumule en mémoire une fenêtre bornée, l'export écrit tout ou la fenêtre.

## 10. Modèle de données `.nbd2` — proposition

Nouvelle clé facultative à la racine du modèle, à côté de `grains`, `behaviours`, `fields` :

```
"measures": [
  { "id": 0, "name": "Bordure", "kind": "zone", "cadence": 1,
    "shapes": [ { "type": "rect", "x1": 0, "y1": 0, "x2": 9, "y2": 9 },
                { "type": "circle", "x": 20, "y": 20, "radius": 5 } ],
    "properties": [
      { "name": "proies",       "operation": "count", "grain": 0 },
      { "name": "masse_totale", "operation": "sum",   "property": "masse" },
      { "name": "densite",      "operation": "density", "grain": 0 }
    ] },
  { "id": 1, "name": "Sonde", "kind": "population", "cadence": 1,
    "grid": { "width": 20, "height": 20, "walls": "toric" },
    "grains": [ { "name": "Capteur", "sensor": true, "properties": [ … ] } ],
    "rules":  [ { "name": "dérive", "mainReactiveId": 0, "mainProductId": 0, … } ],
    "properties": [ { "name": "effectif", "operation": "population" } ] }
]
```

Compatibilité : un fichier sans `measures` se charge exactement comme aujourd'hui. Les mesures ne
touchent ni `grains`, ni `simulation.agents`, ni la taille de la grille principale.

## 11. Grilles propres et agents capteurs libres

- une grille par mesure de type population : mémoire `largeur × hauteur × 4 octets` pour les
  agents, plus les propriétés — 20 × 20 coûte 1,6 Ko, une grille 200 × 200 coûte 160 Ko : à
  documenter dans l'éditeur ;
- parois de la grille du capteur : les mêmes modes que la grille principale (torique, fermée),
  réglables par mesure ;
### Agents capteurs libres — décision

**Ce sont de vrais agents**, portant en plus un indicateur `sensor` sur leur type de grain. Ils
occupent une case, ont un type, des propriétés, un âge, et peuvent être déplacés, transformés ou
tués par un comportement : ce sont des agents ordinaires, à une différence près, l'indicateur.

Ce que l'indicateur change :

- le type est **proposé comme cible de suivi** (`TrackHere`, ou « les capteurs libres de type X »
  dans la portée d'une mesure) ;
- l'**éditeur le marque** visiblement, et le réserve aux mesures : on ne le confond pas avec un
  agent du modèle ;
- il est **inerte par défaut** — voir ci-dessous.

### Inerte par défaut, et l'indicateur `physical` à venir

Un capteur est une sonde : par défaut il n'agit pas sur la simulation. Concrètement, un grain
`sensor: true` **n'a pas** de productions ni d'influences de champ, pas de probabilité de
mouvement spontané, et ne modifie pas les parois. Il peut en revanche être déplacé, transformé ou
détruit par un comportement — c'est ainsi qu'on fait une sonde mobile ou une sonde consommable.

Plus tard, un indicateur **`physical`** pourra dire qu'un capteur est aussi un objet physique : il
produit et subit les champs, il se déplace selon sa probabilité, il collisionne. Le couple donne
trois états utiles : capteur pur (marqueur inerte), capteur physique (sonde qui est aussi un
objet), agent ordinaire (`physical` implicite, hors capteurs).

### La conséquence à surveiller : les comptages

Puisqu'un capteur libre est un agent réel, il **compte** comme les autres : `count(type)`,
`hasAnyOf`, `hasOnly`, `hasAllOf`, `hasExactly` le voient. C'est cohérent, mais c'est un piège
silencieux : un marqueur posé dans un voisinage peut faire échouer un `hasOnly({0,1})` sans que
l'auteur du modèle y pense.

Trois issues, à trancher : (a) on assume et on le documente, en recommandant aux modèles de
déclarer les types capteurs dans leurs `hasOnly` ; (b) les prédicats d'ensemble ignorent les
capteurs, sauf s'ils sont nommés ; (c) l'éditeur avertit quand un modèle mêle capteurs et
prédicats d'ensemble sur la même grille. La proposition est **(b) + (c)** : un capteur est un
observateur, il ne devrait pas changer le résultat d'une condition qui ne le nomme pas.

## 12. Autorisations — où chaque chose s'écrit

Le tableau §4.6 de l'aide gagne deux colonnes : *prédicat de mesure* et *règle de capteur*.

| Famille | Comportement | Modificateur | Règle de capteur | Propriété de mesure |
|---|---|---|---|---|
| opérateurs, maths, textes, booléens | oui | oui | oui | oui |
| `count`, `onAgent`, `has*`, `field`, `x`, `y`, `get`, `age` | oui | non | oui (grille du capteur) | non |
| `agent(x, y)`, `ageAt`, `step`, `Is*`, `GetBoundary*` | oui | oui | oui | oui |
| `measure(id, "prop")`, `inSensor(id)`, `sensorCount` | oui | oui | oui | **non** (pas de récursion) |
| actions de mesure (`Track`, `ResetMeasure`, `Accumulate`) | non | oui | oui | non |

Les mesures n'écrivent jamais sur les agents du modèle : une action de mesure qui tenterait un
`set` sur un agent serait refusée à la validation, avec un message explicite.

## 13. Interface

- page **Modèle**, section « Mesures » entre Comportements et Modificateurs (au-dessus des
  modificateurs ; en EB, entre Comportements et Blocs) ;
- **éditeur de mesure** : identité (nom, cadence), choix du type de capteur, formes (liste de
  rectangles et de cercles, avec un aperçu), grille et types d'agents pour une population,
  table des propriétés de mesure (nom, opération, argument, type, fenêtre) ;
- **superposition sur la grille de simulation** : les zones du capteur sélectionné apparaissent en
  contour, les agents capteurs libres avec une pastille ; désactivable ;
- **onglet de courbes « Mesures »** à côté d'Agents, Fields, Properties : une série par propriété
  de mesure, plus l'export `measures.csv` ;
- **panneau de suivi** : agents suivis, avec retrait, et un compteur de lignes collectées ;
- aide : section dédiée, plus les aides contextuelles des trois nouveaux contextes (prédicat de
  mesure, règle de capteur, propriété de mesure).

## 14. Validation et messages

Erreurs à produire, chacune avec sa ligne et son remède :

- capteur de type population sans grille, ou grille vide ;
- forme dégénérée (rectangle d'aire nulle, cercle de rayon nul) ;
- opération inconnue, ou argument manquant (`sum` sans nom de propriété) ;
- propriété d'agent citée qu'aucun grain du capteur ne déclare ;
- `measure(id)` d'une mesure inexistante, ou mesure citée par elle-même (récursion) ;
- action de mesure dans un contexte qui n'en accepte pas ;
- suivi demandé sans lignée disponible (si la lignée reste optionnelle).

## 15. Performance

- zone : un masque de cases par mesure, recalculé seulement quand les formes changent ; les
  comptages se font en un parcours des cases du masque ;
- population : un parcours de la grille du capteur, O(n) ;
- agrégats : incrémentaux quand c'est possible (somme et compte), recalculés pour `variance`,
  `min`, `max` ;
- plusieurs mesures sur la même grille : elles se partagent le parcours si leurs cadences
  coïncident — optimisation à garder pour plus tard, à ne pas inscrire dans la conception.

## 16. Lien avec la trace

Les mesures sont le **mécanisme de collecte** ; `TRACE_DONNEES.md` est le **format de sortie**. Une
mesure qui suit une case ou une région produit les lignes de `trace.csv`, avec une colonne de plus :
la **cible** de suivi (un identifiant, dont la définition — liste de cases ou forme — est écrite
dans `trace.json`). Une ligne par (pas, cible, case). Ses propriétés agrégées produisent
`measures.csv`. Le suivi n'a donc pas à être réinventé dans l'export : il est déclaré comme une
mesure, et l'export vide le tampon.

Corollaire du mode positionnel : `trace.csv` n'a pas besoin de colonne `agent`/`parent`. La ligne
porte `pas, cible, x, y, grain, age, propriete, type, valeur` — l'identité de l'agent n'y est
jamais écrite, seulement ce qui occupait la case.

## 17. NISMA

Le langage devra décrire les mesures (niveau naturel) et les recopier (niveau mécanique). Le
compilateur ne les évalue pas — il recopie les expressions, comme pour les formules. À prévoir une
fois la structure stabilisée, pas avant.

## 18. Plan par étapes

1. **Lignée** (noyau) — préalable au suivi ; voir `TRACE_DONNEES.md` §13.
2. **Mesure de type zone**, propriétés `count`, `sum`, `mean`, échantillonnage en fin de pas,
   accès en lecture depuis un comportement (`measure(0, "proies")`), sans interface : modèle écrit
   à la main, deux tests (zone correcte, décalage d'un pas assumé). — *fait*
3. **Prédicats de mesure** et tableau d'autorisation ; aide contextuelle.
4. **Éditeur de mesure** et superposition des zones. — *fait pour l'éditeur* (formes, propriétés,
   cadence, aperçu) ; la superposition sur la grille de simulation reste à faire.
5. **Population de capteurs** : grille propre, types hétérogènes, règles d'évolution.
6. **Actions de mesure** et suivi : `Track`, `ResetMeasure`, `Accumulate`, export `measures.csv`.
7. **Onglet de courbes Mesures**, et deux modèles de démonstration de natures différentes : un
   automate cellulaire (densité et période d'un motif) et un système à membranes (le mot d'une
   région) — pour vérifier que rien dans la mesure ne dépend d'une famille de modèles.
   — *l'onglet est fait* (une série par propriété, export `measures.csv`) ; les deux modèles de
   démonstration restent à écrire.

## 19. Questions ouvertes

- **Lignée** : *tranché* — pas de lignée. Le suivi est positionnel (cases et régions), ce qui
  supprime la dépendance. Reste ouvert : veut-on, plus tard, un mode individuel optionnel ?
- **Décalage d'un pas** : *tranché* — échantillonnage en fin de pas, un pas de retard documenté.
- **Agents capteurs libres** : *tranché* — de vrais agents avec un indicateur `sensor`, inertes
  par défaut, et un indicateur `physical` viendra plus tard pour ceux qui doivent aussi être des
  objets. Reste ouvert : les comptages et les prédicats d'ensemble les voient-ils (§11) ?
- **Une mesure peut-elle en lire une autre** ? Utile (une mesure conditionnelle), dangereux
  (récursion). Proposition : lecture autorisée, écriture et auto-référence interdites.
- **Cadence** : par pas, par `k` pas, ou sur événement (`when measure(0,"x") change`) ?
- **Propriétés de mesure dans les courbes** : une série par propriété, ou une série par mesure et
  un sélecteur ?
- **Fenêtre** : besoin réel d'une moyenne glissante côté moteur, ou laissée à l'analyse ?
- **Distributions** : `histogram` fait-il partie du moteur (une propriété de mesure de type
  vecteur) ou de l'analyse ? Le coût mémoire est faible, mais la sortie n'entre pas dans une
  courbe à une seule série.
- **Flux entre capteurs** : `fluxBetween` demande deux capteurs et une orientation ; est-ce une
  propriété d'une mesure, ou une mesure à deux capteurs ?
- **Nommage** : *tranché* — « mesure » pour l'élément, « capteur » pour la cible.

## 20. Capteur-masque et commandes dans les modificateurs — décisions du 15 décembre 2026

**Principe.** Une mesure (EN : *Sensor*) est un **éditeur de masque calculé à la conception** : une
liste ordonnée de formes géométriques en mode Add ou Sub (point, ligne, stencil, rectangle, disque).
Un rectangle ou un disque porte un drapeau `fill` (absent = plein, `false` = contour ou anneau, même
définition que `rectangleRows`/`circleRows`) ; l'éditeur de géométrie l'expose, celui des mesures
crée toujours des formes pleines.
Elle ne contient aucune action et ne s'exécute pas. Son masque est un ensemble de cases TRUE/1 — les
*capteurs élémentaires* — les autres valant FALSE/0. « Capteurs élémentaires » n'est pas un objet du
modèle : c'est le nom des cases vraies du masque. La clé JSON reste `measures` ; le nom affiché
passe à `Sensor` en anglais.

**Deux états du masque.**
- *design* : repli ordonné des formes (`acc = fold(shapes) { acc ± forme }`), calculé une fois par
  instance de `Measure` (paresseux, mis en cache), lu par l'aperçu, la validation et les tests.
  `Measure.contains()` et `cells()` ne décrivent que le design.
- *exécution* : `IntArray` des indices des cases captées, porté par le `Simulator` (une entrée par
  identifiant de mesure), initialisé depuis le design au démarrage et **restauré par
  `Simulator.reset()`** (rewind). `Measure.value` lit ce masque. L'échantillonnage devient O(n)
  au lieu de O(largeur × hauteur × formes) par propriété.

Un modificateur qui dessine dans un masque le fait **dans le noyau, pendant sa phase d'exécution** :
la commande n'est pas mise en file pour la vue. L'échantillon de fin de pas voit donc la
modification du même pas.

**Ordre d'exécution.** Les modificateurs sont déjà évalués avant les comportements du pas, dans les
deux applications : NF, `applyModifiers()` en tête de `oneStep`, avant `oneStepInternal()` ; EB, les
modificateurs des blocs exécutés, dans l'ordre des blocs, avant les passes de comportements. Aucun
mode n'est requis : c'est le comportement constant, pas une option expert.

**Activation.** `Measure` gagne `enabled` (valeur initiale dans le `.nbd2`, comme pour les
comportements et les modificateurs), copiée dans l'état d'exécution, pilotée par
`Set(S, id, ON|OFF)` et lue par `IsActive(S, id)`. `enabled = false` **arrête l'échantillonnage, pas
l'édition** : le masque reste modifiable par les modificateurs. Cas d'usage : une première phase
construit une forme, la mesure éteinte enregistre ce dessin dans son masque — la simulation sert de
stencil —, puis on l'allume pour la suite. Pendant l'extinction, `measure(id, prop)` rend le dernier
échantillon (0 s'il n'y en a jamais eu).

**Commandes.** Dans un modificateur, le monde des agents s'écrit avec `AddAgent` / `EraseAgent` ;
le monde des capteurs avec `AddSensor` / `EraseSensor`. Chaque forme prend l'id du monde (0, implicite,
et facultatif pour la seule forme `world`) ; la forme `world` désigne tout le monde si `fill` est vrai,
son contour sinon. Les verbes et leurs arguments sont les mêmes dans les deux mondes : le nom du verbe
dit seulement de quel type est l'identifiant (grain contre mesure) :

| Commande | monde agents | monde capteurs |
|---|---|---|
| rectangle | `AddAgent(rect, id, grain, N, x1, y1, x2, y2[, fill])` | `AddSensor(rect, id, sensor, N, x1, y1, x2, y2[, fill])` |
| cercle | `AddAgent(circle, id, grain, N, x, y, r[, fill])` | `AddSensor(circle, id, sensor, N, x, y, r[, fill])` |
| ligne | `AddAgent(line, id, grain, N, x1, y1, x2, y2)` | `AddSensor(line, id, sensor, N, x1, y1, x2, y2)` |
| point | `AddAgent(point, id, grain, x, y)` | `AddSensor(point, id, sensor, x, y)` |
| monde | `AddAgent(world, [id,] grain, N[, fill])` | `AddSensor(world, [id,] sensor, N[, fill])` |
| effacement | `EraseAgent(rect|circle|line|point, id, [grain,] …)` | `EraseSensor(rect|circle|line|point, id, [sensor,] …)` |
| effacement monde | `EraseAgent(world, [id,] grain[, fill])` | `EraseSensor(world, [id,] sensor[, fill])` |
| presse-papiers | `Select/Copy/Cut/EraseSelection/FlushSelection/Unselect/Paste/PasteAndFlush` | `SelectSensor/CopySensor/CutSensor/EraseSelectionSensor/FlushSelectionSensor/UnselectSensor/PasteSensor/PasteAndFlushSensor` |
| conversion | `AsAgent(type, Paste(x, y, overwrite))` | — |

La portée `Within(S, { … })` a été supprimée : les commandes capteur sont explicites et sans
ambiguïté. `N` est un tirage sans remise, avec le générateur du simulateur (reproductible depuis la
graine), de `min(N, candidats)` cases ; `N = 0` ne fait rien ; `fill` faux restreint la forme à son
bord (ou son anneau). Le candidat est une case **vide** pour les agents, une case du masque encore
**FALSE** pour un capteur. Les méta-formes (`AddAgent`, `EraseAgent`, `AddSensor`, `EraseSensor`)
travaillent en coordonnées absolues et **ne replient jamais** : une cellule hors grille est perdue.

Un seul presse-papiers : `Copy` / `CopySensor` partagent le même presse-papiers et la conversion se fait au collage
(agents → capteurs par `PasteSensor` : cases TRUE ; capteurs → agents par `AsAgent(grain, Paste(x, y, overwrite))`).
Conséquence à écrire dans l'aide : coller un presse-papiers d'agents dans un capteur perd le type
d'agent, c'est le but.

**Interface.**
- la section **Mesures** de l'explorateur passe entre *Comportements* et *Modificateurs* (NF) —
  entre *Comportements* et *Blocs* en EB, qui n'a pas de section Modificateurs distincte ; simple
  présentation, aucun effet sur l'exécution ;
- **superposition** : liste déroulante dans la barre de la vue Simulation, à côté de « Propriété » —
  « Aucun » puis les mesures ; le masque **courant** (état d'exécution, donc après les éditions des
  modificateurs, pas le design) est teinté en transparence sur la grille ; l'aperçu de l'éditeur
  continue de montrer le design ;
- **éditeur** : formes point, ligne, stencil, rectangle, disque ; mode Add/Sub par forme ; boutons
  ↑/↓ ; champs nommés `x, y, w, h, r`.

**Étapes de ce chantier.**
- a. formes point/ligne/stencil, Add/Sub, ordre, champs nommés, masque de design mis en cache ;
- b. masque d'exécution dans le simulateur (initialisation, rewind, lecture) et superposition par
  liste déroulante ;
- c. `enabled`, `Set(S, …)`, `IsActive(S, …)`, renommage anglais `Sensor` ;
- d. sélection et presse-papiers partagés dans le noyau, la vue branchée dessus ;
- e. commandes capteur explicites (`AddSensor`/`EraseSensor`, `PasteSensor`…), `AsAgent(…)`, table d'autorisation, aide et `help.html`
- f. harmonisation du langage : `AddAgent`/`EraseAgent`/`AddSensor`/`EraseSensor` à formes et id du monde, `AddProduct`, suppression de `Within` et des anciens noms.
