# Trace de données — document de travail

**Statut** : conception, rien n'est implémenté.
**Objet** : enregistrer des données d'observation exploitables **après coup** par un outil
d'analyse (R, Python/pandas, Julia), sur un modèle Centyllion.
**Ce que ce document n'est pas** : un format de rejeu, une sauvegarde de simulation, un
enregistrement d'images. Le rejeu pas-à-pas n'est pas l'objectif et ne doit pas contraindre le
format.

---

## 1. Objectif

Une trace doit répondre, seule et sans l'application, à trois questions :

- **Q1** — que portait chaque agent à chaque pas : type, âge, toutes ses propriétés ?
- **Q2** — quels agents sont apparus, ont changé de type, ont disparu, et de qui descendent-ils ?
- **Q3** — dans quelles conditions la simulation a-t-elle tourné : modèle exact, graine, plan de
  mise à jour, version, cadence, portée ?

Q1 et Q2 sont les questions de l'analyse. Q3 est ce qui rend deux traces comparables et une
figure publiable : sans la graine, le plan de mise à jour et l'empreinte du modèle, une trace
n'est pas interprétable, même si elle est complète.

## 2. Non-objectifs

- pas de rejeu déterministe de l'exécution ;
- pas de sauvegarde/restauration de l'état de la simulation ;
- pas de capture d'image (l'onglet **Records** le fait : PNG/JPEG, résolution, pixels par case) ;
- pas de remplacement des exports existants (`agents.csv`, `fields.csv`, `properties.csv`) : ce
  sont des **agrégats** pour les courbes, la trace est une **observation individuelle**. Les deux
  vivent côte à côte et ne doivent pas fusionner.

## 3. Définitions à figer (le plus important pour l'analyse)

- **pas** — numéro du pas **terminé**. Une ligne `pas = s` décrit l'état **à la fin** du pas `s`,
  une fois tous les comportements appliqués, mises à jour parallèles comprises.
- **état d'un agent** — type de grain, âge, et toutes les propriétés déclarées par ce type.
- **agent** — suppose une identité (§5). Sans identité, on ne trace que des **cases**.
- **case vide** — jamais enregistrée comme agent. Option `inclure_vides` pour les analyses
  d'occupation (une ligne par case vide et par pas, uniquement si demandée).
- **propriété absente** — l'agent ne déclare pas la propriété. Ce n'est pas « valeur nulle » :
  ligne absente en format long, cellule vide en format large, `null` en JSONL. L'analyse doit
  pouvoir distinguer les deux.
- **instant d'écriture** — après la clôture du pas. En mise à jour parallèle, l'état lu est
  l'état consolidé du pas, pas l'ordre d'écriture interne.

## 4. Décisions à prendre

| # | Décision | Recommandation |
|---|---|---|
| D1 | identité des agents : aucune / lignée | **lignée** (`id` + `parent`), sans quoi Q2 est sans réponse |
| D2 | format canonique : long / large / JSONL | **long** ; large en option pour les petits modèles |
| D3 | cadence : chaque pas / tous les *k* pas / seulement les changements | **chaque pas** par défaut, *k* réglable |
| D4 | portée : tous / épinglés / sélection | **tous** par défaut ; épinglage pour les suivis fins |
| D5 | champs : exclus / agrégats par pas / par case | **exclus** par défaut, agrégats facultatifs |
| D6 | un fichier ou une série | **un CSV + un JSON de métadonnées** ; découpe seulement au-delà du plafond (§9) |
| D7 | `age` : colonne ou propriété | **colonne**, et pas de ligne `propriete = age` (évite le doublon) |
| D8 | réel : point ou virgule | **point** dans le fichier (portable) ; le séparateur CSV reste un réglage |

## 5. Identité et généalogie (si D1 = lignée)

- `agent` — entier unique dans la trace, stable du début à la fin ;
- `parent` — identifiant de l'agent d'origine : `-1` pour la grille initiale et pour un agent créé
  par une méta-action, l'identifiant du parent pour une division, l'agent qui exécute l'action
  pour un `Add` de comportement ;
- **conservation** : un `Move` conserve l'identité et le parent ; une transformation de type
  conserve les deux ; une division crée deux nouveaux agents dont le parent est l'agent divisé ;
- **représentation** : propriété réservée `_lignee` (préfixe `_`, jamais proposé au modélisateur).
  Option « écrire la lignée dans le modèle » pour les analyses qui doivent relire le `.nbd2`
  avec les identifiants ; par défaut elle reste hors du modèle et n'existe que dans la trace ;
- **coût** : un entier par case occupée (10 Ko pour 2500 cases), un second pour `parent`.

## 6. Format long (canonique) — `trace.csv`

Colonnes, dans cet ordre, en-tête fixe :

```
pas  agent  parent  x  y  grain  age  propriete  type  valeur
```

- `type` — nom sérialisé du modèle : `uint`, `int`, `double`, `bool`, `string`, `vector2`,
  `vector3` (stable, c'est celui du `.nbd2`) ;
- `valeur` — texte normalisé : entiers sans décimale, réels avec un point, booléens `true`/`false`,
  textes entre guillemets si nécessaire (guillemet interne doublé), vecteurs `x;y` ou `x;y;z` ;
- une ligne par (agent, propriété) ;
- pas de ligne pour `age` : c'est la colonne dédiée (D7) ;
- UTF-8 sans BOM, fin de ligne `\n`, séparateur réglable (tabulation par défaut, comme l'existant).

Justification du choix : une ligne = une observation, ce qui est le contrat de tout outil d'analyse.
Les propriétés hétérogènes (texte, vecteur) n'obligent à aucun cas particulier, et un filtre
`propriete == "mot"` suffit à isoler une série.

## 7. Format large (option) — `trace_large.csv`

```
pas  agent  parent  x  y  grain  age  <propriétés…>
```

Union des propriétés de tous les grains, ordre alphabétique, cellule vide quand l'agent ne la
déclare pas. Réservé aux modèles d'au plus une dizaine de propriétés et une cinquantaine de
grains : au-delà, la table devient illisible et le fichier énorme.

## 8. Métadonnées — `trace.json`

Tout ce qui rend la trace interprétable, dans un fichier séparé (jamais un en-tête commenté dans
le CSV, qui casse `read.csv`) :

- **modèle** : nom, description, **empreinte sha256 du `.nbd2`**, liste des grains, liste des
  propriétés par grain avec leur type ;
- **exécution** : graine, plan de mise à jour (parallèle/séquentiel), `minFieldLevel`, version de
  l'application (`version.json`), date et heure de début, nombre de pas, cadence, portée ;
- **trace** : format, colonnes, séparateur, nombre de lignes, lignes par pas (min/max/somme),
  **empreinte sha256 du CSV** ;
- **environnement** : navigateur et plateforme — utile pour expliquer un écart de performance,
  jamais pour l'analyse elle-même ;
- aucun chemin absolu, aucun secret, aucun identifiant de machine.

## 9. Volume — budget et stratégies

Estimation : `lignes ≈ pas × agents_moyens × propriétés_moyennes`.

Repère : 100 pas, 2500 agents, 3 propriétés → **750 000 lignes**, environ 60 Mo en CSV brut,
quelques mégaoctets compressés.

Garde-fous :

- n'écrire que les **cases occupées** ;
- cadence *k* réglable ;
- choix des **propriétés à tracer** (une liste, pas « toutes » obligatoirement) ;
- compression `.zip` ou `.csv.gz` à l'export — c'est le fichier compressé qu'on dépose ;
- au-delà de ~200 Mo, découper par tranches de pas (`trace_000001-000100.csv`) et le déclarer
  dans `trace.json` ;
- écriture **par lots** dans un `Blob`, jamais une chaîne concaténée ; sans worker, rendre la main
  entre deux lots pour ne pas geler l'interface.

## 10. Interface minimale

- une bascule **« enregistrer la trace »** dans la barre de lecture, avec un voyant discret
  (nombre de lignes écrites) ;
- une section **Trace** dans l'onglet Records existant : format, cadence, propriétés, portée,
  compression ;
- **épinglage** : clic sur une case → « suivre cet agent » ; panneau des agents épinglés, avec
  retrait ; le survol identifie déjà type et propriétés, il suffit de réutiliser la sélection ;
- export à la demande, pendant ou après la course.

## 11. Contrôles de qualité avant export

- une seule ligne par (pas, agent, propriété) ;
- tout agent présent au pas `s` est présent au pas `s+1`, ou a une ligne de fin ;
- `parent` connu dans la trace, ou `-1` ;
- somme des agents par pas cohérente avec `currentAgents` ;
- un test automatique : le compteur binaire du P-system, tracé sur 24 pas, filtré sur
  `propriete = mot`, doit donner `1, 10, 11, 100, 101, 110, 111, 1000` aux fins d'incrément.

## 12. Cas d'usage : P-systems

Une vue **dérivée**, compacte, est bien plus utile que la trace complète :

```
pas  membrane  parent  effectif  mot  regle
```

- `mot` — la propriété de type chaîne qui porte le multiensemble ;
- `regle` — le nom du comportement réellement appliqué (le moteur le connaît au moment du tir) ;
- avec la lignée, une division de membrane crée deux lignes : c'est exactement la sémantique du
  P-system, et la généalogie des membranes devient lisible ;
- analyses typiques : une règle ne tire qu'une fois par pas, longueur du mot au cours du temps,
  nombre de générations de membranes, comparaison de deux stratégies de réécriture.

C'est la vue à privilégier pour un P-system : la trace individuelle de 2500 cases n'apporte rien
quand un seul agent porte l'information.

## 13. Plan par étapes et critères d'acceptation

1. **Lignée** (noyau) — identifiants stables, conservés par `Move` et transformation, créés par
   `Add` et division. *Acceptation* : deux agents qui se croisent ne s'échangent pas leurs
   identifiants.
2. **Trace long format**, portée « tous », cadence 1, sans épinglage. *Acceptation* : P-system,
   24 pas, filtre `propriete = mot` → `1, 10, 11, 100…`.
3. **Métadonnées et intégrité**. *Acceptation* : un script R relit le JSON, reconstruit le
   tableau, vérifie l'empreinte du CSV et retrouve la graine et la version.
4. **Épinglage** d'un agent et d'une sélection. *Acceptation* : l'agent épinglé survit à un
   déplacement et à une transformation sans perdre son identifiant.
5. **Vue P-system** dérivée plus un tutoriel sur le compteur binaire.

## 14. Questions ouvertes

- **Âge** : colonne (proposé) ou propriété comme les autres ? La colonne évite le doublon mais
  oblige un cas particulier dans les analyses qui bouclent sur les propriétés.
- **Champs** : des agrégats par pas (min/moy/max) suffisent-ils, ou faut-il la valeur par case
  pour les analyses spatiales (ondes, gradients) ? Le volume est sans commune mesure.
- **Lignée** : la garder hors du `.nbd2` (proposé) ou l'y écrire pour que le modèle relu porte les
  identifiants ?
- **Cadence par défaut** : chaque pas (fidélité, proposé) ou tous les deux pas (volume) ?
- **Réels** : point (proposé) ou virgule pour un tableur français ? Le séparateur est déjà un
  réglage ; le séparateur décimal en est un autre.
- **Trace agrégée par grain** : compte, âge moyen, somme des propriétés — les exports actuels
  font déjà les sommes ; faut-il une table agrégée *dans* la trace, ou la laisser se calculer
  dans R/pandas ?

## 15. Ce qui existe déjà et ne doit pas être dupliqué

- `properties.csv` — sommes des propriétés par pas (courbe et export) ;
- `agents.csv` — comptes par type de grain et par pas (une colonne par grain) ;
  `fields.csv` — valeurs de champs par pas ;
- onglet **Records** — format d'image, résolution, pixels par case, séparateur CSV ;
- capture PNG/JPEG par pas, dossier de travail, écriture dans le navigateur ;
- les propriétés de type **chaîne** et leurs encodages (longueur, nombre de tête, empreintes
  normalisée et entière) : c'est ce qui rend une trace de P-system lisible, et ce qui permet de
  tracer une propriété de texte dans les courbes.
