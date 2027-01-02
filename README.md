# Centyllion

> **Contribution** : la branche `main` est protégée. Un collaborateur extérieur
> ou une IA extérieure peut créer une branche, la pousser et ouvrir une pull
> request vers `main`, mais ne peut pas pousser ni fusionner directement sur
> `main` (idem pour `master` de NISMA) : voir
> [`NOTICE-CONTRIBUTION.md`](NOTICE-CONTRIBUTION.md).

Environnement de modélisation et de simulation multi-agents (projet NetBioDyn) — agents, comportements, champs, avec génération spontanée, comptage de voisins et expressions de condition.

Ce dépôt est une **extension** du projet `centyllion-app` (ajout de la génération spontanée, des compteurs de voisins et des expressions de condition).

---

## 1. Prérequis

| Composant | Version | Usage |
|---|---|---|
| JDK | 21+ | compilation JVM, application desktop |
| Gradle | 8.11 (wrapper inclus) | build |
| Node.js | 18+ (26 testé) | build web (Kotlin/JS) |
| Kotlin | 2.1.0 | langage |

> **Note** : le module `db` (serveur REST Ktor) est **optionnel** et commenté par défaut dans `settings.gradle.kts`. Pour l'utiliser, il faut un **JDK complet** (avec `javac`) :
> ```bash
> sudo apt-get install -y openjdk-21-jdk-headless
> # puis décommenter include("db") dans settings.gradle.kts
> ```

Pour l'exécution **desktop dans un conteneur headless** :
- `xvfb` (serveur X virtuel)
- `libxtst6` (librairie X11 pour Java AWT)

Pour les **tests JS** (désactivés par défaut, nécessitent un navigateur) :
```bash
./gradlew :core:jsBrowserTest -PenableJsTests=true   # nécessite Chrome/Chromium
```

---

## 2. Installation

```bash
# Cloner / copier le projet
cd CentyllionExtend

# Compiler tout
./gradlew build
```

> **Note** : le build nécessite le dépôt GitHub (`maven.pkg.github.com/centyllion/...`) pour `bulma-kotlin`. Les credentials `grpUser`/`grpToken` doivent être définis (fichier `local.properties` ou variables de projet).

---

## 3. Exécution

### 3.1 Version bureau — supprimée

La version de bureau (module `compose`) a été retirée du dépôt : elle n'est plus
maintenue et seuls les fichiers de la version web sont conservés. Le bouton Aide de
la version web sert `web/webroot/help.html`, qui vit désormais dans le dépôt web.

### 3.2 Site web statique

```bash
# Compiler le bundle de production
./gradlew :web:jsBrowserProductionWebpack :web:syncJs

# Servir les fichiers statiques
python3 serve.py                      # recommandé : en-têtes no-cache, galerie locale
# → http://localhost:8081
```

Ou tout-en-un : `./launch.sh` (build puis déploiement ; `--launch` ajoute Chromium, `--deploy`
relance sans reconstruire, `--stop`/`--status`/`--logs`, `--nisma-url URL` surcharge
`/nisma.json` pour tester PAUL statique/service sans modifier le fichier suivi, `--no-php`,
`--port`).

- Bundle : `web/webroot/js/centyllion/centyllion.js`
- Servable par n'importe quel serveur statique (nginx, Apache, etc.)
- Variante HTTPS (certificat auto-signé, généré dans `web/certs/`, ignoré par git) :
  `python3 serve_https.py 8081`

#### Sauvegarde de fichiers et recommandation de navigateur

**Projet NetBioDyn / PAUL** : dans **Chrome, Chromium ou Edge** (page sécurisée),
**« Nouveau »**, **« Charger »** (menu unique : **Fichier modèle…** ou **Dossier de projet…**)
et **« Enregistrer sous »** travaillent sur un **dossier de projet** :

- **Nouveau** (`New` en anglais) remplace « Nouveau Modèle » et crée un modèle vide.
- **Charger** remplace les deux anciens boutons « Ouvrir un projet » et « Import/Charger » :
  *Fichier modèle…* ouvre un `.nbd2`, *Dossier de projet…* choisit un dossier (n'importe où sur
  le disque), lit le `.nbd2` déclaré dans le `.paul` (ou le premier `.nbd2`), l'ouvre et adopte
  le dossier comme dossier de travail ; le descripteur `<Nom>.paul` est créé s'il manque.
- **Enregistrer sous** demande un nom de projet puis crée le **sous-dossier `<Nom>/`** avec
  `<Nom>/<Nom>.nbd2`, `<Nom>/<Nom>.paul` (XML PAUL : `id`, `title`, `script`, `<files>` avec le
  modèle et le `.ni` s'il existe), `captures/` et `exports/`. Si le **home** (dossier de travail
  défini par l'icône maison) est accessible, le projet y est créé **directement** sans second
  choix de dossier ; sinon le sélecteur de dossier parent s'ouvre **avant** la saisie du nom
  (l'API File System Access exige l'activation du clic). Le dossier du projet devient le dossier
  de travail ; le journal et une notification indiquent `Parent/Nom`, car le navigateur ne
  révèle pas le chemin absolu. Les captures (`<projet>/captures/<modèle>/…`), le journal
  (`<projet>/journal/…`) et les exports CSV (`<projet>/exports/…`) restent ainsi **dans le
  dossier du projet**.

En repli (API File System Access indisponible) :

1. **Pont local** (`save_bridge.py`) — ouvre l'explorateur de dossiers de l'OS pour choisir le
   dossier parent ; fonctionne **dans tous les navigateurs, Firefox compris**, à condition que
   l'application soit chargée en **HTTP** et que l'assistant tourne sur la machine du navigateur ;
   le pont crée lui aussi le sous-dossier `<Nom>/` avec `<Nom>.nbd2`, `<Nom>.paul`, `captures/`
   et `exports/`, et renvoie le chemin absolu enregistré (affiché dans la notification).
2. **Téléchargement** simple (le fichier atterrit dans le dossier de téléchargements, sans
   explorateur : aucun `.paul` ni dossier de projet n'est alors créé).

**Assistant local** (optionnel) :

```bash
python3 save_bridge.py            # écoute sur 127.0.0.1:8090 (port par défaut)
```

- Nécessite Python 3 avec tkinter (standard sous Windows et macOS ;
  `sudo apt install python3-tk` sous Debian/Ubuntu).
- Chaque enregistrement est confirmé par la boîte de dialogue ; le serveur
  n'écoute que sur `127.0.0.1` (inaccessible depuis le réseau).

**Recommandation** : utilisez **Chrome, Chromium ou Edge** si possible — sur
`http://localhost:8081` l'explorateur natif fonctionne sans aucun assistant.
Sous Firefox, ou en accédant à l'application via l'IP de la machine, lancez le
pont local (`python3 save_bridge.py`) pour conserver un véritable explorateur
de fichiers.

#### Captures (`Capture()`) et dossier de travail

La méta-action `Capture()` demande une image de la vue de simulation ; le fichier
s'appelle `NOM_MODELE__PAS.jpg` (ex. `GoL_Modifiers__12.jpg`). Le **format** (JPEG
qualité 0,95 par défaut, ou PNG sans perte), la **qualité** et la **résolution** de
cette image se règlent dans l'onglet **Enregistrements** des paramètres (§4.5bis et
aide §9.6) ; en mode « taille de la grille », l'image fait `largeur × N` par
`hauteur × N` pixels (N = 1 à 8, défaut 4), quelle que soit la fenêtre, et le
fichier porte l'extension `.png` quand le format est PNG.
Le **bouton maison** de la rangée du bouton « Informations sur le modèle »
— icône `fa-home` pleine, infobulle et `aria-label` portant l'état (« Dossier de
travail — Défini », « Dossier de travail — Non défini », « Dossier de travail —
Permission à renouveler ») — laisse choisir un dossier du disque, redonner la
permission ou oublier le dossier ; le sélecteur s'ouvre dans le dossier de travail
courant. Les images vont alors dans `captures/NOM_MODELE/NOM_MODELE__PAS.jpg`
(`MonDossier/captures/GoL_Modifiers/GoL_Modifiers__12.jpg`), les deux niveaux étant
créés au besoin. Le bouton est **vert plein** (`ElementColor.Success`) dans tous les
cas ; il est seulement **atténué** quand la permission doit être renouvelée.

Le dossier est mémorisé **à part de tout le reste** : son `handle` vit dans sa
propre base IndexedDB (`centyllion-home` v1, magasin `handles`, clé `home`), qui ne
partage rien avec la galerie (`centyllion-gallery`) ni avec les handles du dialogue
d'enregistrement (`centyllion-files`) ; `localStorage` ne garde que deux chaînes
(nom affiché, mode de repli). L'ancienne clé `workFolder` de `centyllion-files` n'est
ni lue ni migrée, seulement supprimée si elle existe. **Aucune image ne transite par
le stockage du navigateur** (IndexedDB, `localStorage`, `sessionStorage`, Cache
Storage) : la capture est un `Blob` en mémoire, écrit dans le dossier ou téléchargé.

| Navigateur | Dossier de travail | Captures |
|---|---|---|
| Chrome, Chromium, Edge — HTTPS ou `localhost` | oui | écrites dans `captures/` puis le sous-dossier du modèle |
| Chrome, Chromium, Edge — HTTP sur une IP | non (hors contexte sécurisé) | téléchargées |
| Firefox, Safari | non | téléchargées |

Sans dossier, sans permission ou en cas d'échec d'écriture, l'image est
téléchargée et le **journal** (§4.5ter) dit toujours laquelle des deux voies a été
suivie : aucune capture ne bascule silencieusement en téléchargement, et rien n'est
réservé à Chrome ou à Edge. Détails : aide intégrée §9.

> **⚠ Mise en garde — Opera** : les graphiques de la page Simulation peuvent
> s'afficher avec un artefact de double dessin (labels d'axes et courbes
> reproduits avec un léger décalage). Cet artefact est propre au compositeur
> d'Opera (le code et le DOM sont corrects ; Chromium et Firefox ne le
> présentent pas). Utilisez Chrome/Chromium, Edge ou Firefox pour un affichage
> fiable des graphiques.

### 3.3 Serveur de développement web

```bash
./gradlew :web:jsBrowserDevelopmentRun
# → http://localhost:8080
```

### 3.4 Archive de déploiement

`tools/version_deployment.py` construit l'archive d'une version et sait faire la
différence entre les deux dépôts voisins (`Endless_Bloom` et
`NetBioDyn_Forever`) :

```bash
python3 tools/version_deployment.py              # menu : quelle version déployer ?
python3 tools/version_deployment.py bloom        # Endless Bloom  (branche main)
python3 tools/version_deployment.py forever      # NetBioDyn Forever (branche NetBioDyn_Forever)
python3 tools/version_deployment.py all --label 2.0.1
```

Le bundle est **toujours reconstruit** à partir des sources avant l'archivage :
seules les sources sont versionnées, une archive ne contient donc jamais un
bundle périmé.

L'archive (`<version>/dist/<nom>-<version>-web.zip`) contient le contenu de
`web/webroot` **à la racine**, sans `certs/` ni `test_*.json` ni les configurations
d'instance `nisma.json` / `bugreport.json` (une mise à jour n'écrase donc pas la
configuration déjà en place) : elle se dézippe directement dans le répertoire servi par le
serveur web. Le script affiche la
branche et le SHA archivés, la taille, le nombre de fichiers et le `sha256`.

Le script ne contient aucun chemin absolu : tout est déduit de son emplacement.
`forever` utilise le dépôt voisin `../NetBioDyn_Forever` ; s'il est ailleurs,
`--forever-path /chemin/vers/NetBioDyn_Forever`.

La construction réclame les identifiants du dépôt Maven privé de bulma-kotlin
(`grpUser` / `grpToken`, propriétés Gradle) — ou un cache Gradle déjà chaud.

Après mise à jour sur le serveur, vérifier la date affichée dans le menu About :
le navigateur ressert l'ancienne version si les en-têtes de cache ne sont pas en
`no-cache`.

## 4. Nouvelles fonctionnalités

### 4.0 Niveaux d'expertise

La liste **Débutant / Avancé / Expert** (au-dessus des courbes, défaut **Débutant**) règle l'accès
de l'interface ; les **propriétés** d'agent existent dans les trois modes.

- **Débutant** : agents, comportements, mesures ; prédicats des comportements graphiques ; pas de
  champs, géométries, exports, variables globales ni modificateurs.
- **Avancé** : ajoute les champs, les géométries et les exports de données (prédicats graphiques,
  seuils de champs compris).
- **Expert** : ajoute les modificateurs de simulation et toute la syntaxe des prédicats, actions et
  méta-actions (formules libres).

À l'ouverture d'un modèle existant, le niveau est ajusté à son contenu : **Expert** s'il contient
un modificateur de simulation, une formule ou des actions brutes (ou, dans Endless Bloom, des blocs
d'exécution explicites) ; **Avancé** s'il contient des champs, des géométries ou des exports ;
**Débutant** sinon.

Le niveau ne modifie jamais le modèle : une section masquée conserve son contenu ; un élément
sélectionné dans une section devenue inaccessible est désélectionné. Un modèle contenant une
formule ou des actions brutes est verrouillé en **Expert** (`ModelAndSimulation.expert`). L'onglet
**Variables** est masqué en mode Débutant. Le sélecteur de langue de la barre supérieure
affiche le drapeau et le nom de la langue dans sa langue (par exemple « 🇬🇧 English »)
et propose dix langues : anglais 🇬🇧, français 🇫🇷, italien 🇮🇹,
allemand 🇩🇪, espagnol 🇪🇸, portugais 🇵🇹, arabe 🇸🇦 (texte de droite à gauche, interface non renversée),
chinois simplifié 🇨🇳, japonais 🇯🇵 et coréen 🇰🇷, plus le vietnamien, l'indonésien, le swahili, le hindi, le bengali, le thaï, l'ourdou, le haoussa, l'amharique, le turc, le persan, le polonais, l'ukrainien, le roumain, le wolof, le kinyarwanda, le quechua et le guarani. Le choix est enregistré dans `localStorage`
et recharge l'interface en conservant le modèle courant (stockage local) **et le niveau
d'expertise en cours** (Débutant, Avancé ou Expert). Les commandes NetBioDyn (prédicats, actions,
formules), le langage NISMA et les clés JSON `.nbd2` restent en anglais.

Les traductions (interface, **aide** et **tutoriels**) vivent dans des modules JSON externes sous
`web/webroot/langues/` ; le bouton 📄 du sélecteur télécharge le modèle `_template.json`.
Un contributeur peut créer un module et le proposer aux mainteneurs via le forum **La Forge Edu**.
Détail de la structure et procédure : `LANGUES.md`. Le code Kotlin des locales est généré par
`tools/generate_langues.py` depuis ces modules.

L'onglet **Settings → Misc** règle les niveaux optionnels (interface+pédagogie 1–2 actif par défaut,
terminologie scientifique 3 et commandes/langage 4 désactivés par défaut) et l'alphabet des noms
et de l'éditeur (latin par défaut ou alphabet de la locale). Les boutons de signalement de bug et
de console d'administration sont retirés pour l'instant ; le forum La Forge Edu les accueillera.

### 4.1 Génération spontanée (None → Agent)

Un comportement peut maintenant créer un agent sur une case vide :

```
C0 : None -> Agent_A
Quand : #Agent_B > 3
```

- `mainReactiveId = -1` signifie "case vide"
- La case doit être vide pour que le comportement soit applicable
- La validation interdit les comportements sans effet (`None → None`)

### 4.1bis Réactif « n'importe quel agent » (Any)

Une ligne de **réaction** peut accepter n'importe quel agent comme réactif : la ligne s'applique dès
qu'une case voisine autorisée est **occupée**, quelle que soit l'espèce de l'agent qui s'y trouve, et
le produit remplace cet agent sur place.

```
C0 : Agent_A -> Agent_A
Réaction : Any -> Agent_D   (toutes directions)
```

- Nouvelle sentinelle `ANY_AGENT = -3` (`core/.../model/model.kt`), utilisable **uniquement** comme
  `reaction[].reactiveId`.
- La valeur est `-3` parce que les trois espaces d'identifiants se recouvrent déjà : les ids de
  agents sont `>= 0`, `-1` vaut « case vide » dans une ligne de réaction (et « aucun » pour un
  produit), `-2` vaut « cases vides » dans les prédicats de comptage, et `-1` y vaut aussi « tous les
  agents ». Aucune valeur négative existante n'était libre.
- **Jamais côté produits** : un produit est toujours un agent précis (ou `-1` = aucun). Un
  `productId = -3` est refusé par la validation avec un message explicite, et la liste déroulante
  des produits ne propose pas « Any ».
- Dans l'éditeur de comportement, la liste du **réactif** d'une ligne propose dans cet ordre :
  aucun agent (case vide), **Any** (n'importe quel agent), puis les agents définis.
- L'héritage de l'âge est inchangé : il vient du numéro de ligne de réaction (`sourceReactive`), pas
  du type d'agent atteint ; avec Any, c'est l'âge du voisin réellement choisi.
- Moteur : l'appariement par tri des voisins et des lignes sur `reactiveId` ne peut pas fonctionner
  avec une sentinelle négative. Les comportements qui en contiennent sont appariés par **index de
  ligne** (les voisins choisis sont déjà dans l'ordre des lignes) ; tous les autres gardent
  l'appariement trié historique, donc une trajectoire identique (`ReactionTrajectoryTest`).


### 4.2 Comptage de voisins (prédicats structurés)

```
C0 : Agent_A -> None
Quand : Agent_B > 3 AND Agent_C == 5
```

- `agentCountPredicates` : liste de `AgentCountPredicate(agentId, op, count)`
- Opérateurs : `=`, `!=`, `<`, `<=`, `>`, `>=`
- Dans l'interface (modes débutant et avancé), un prédicat « Nb voisins » est une ligne `Nb [type d'agent] [relation] [0..8] [×]` ajoutée par le bouton `+` ; « Tous les agents » correspond à `agentId = -1` (tout voisin occupé) et un type donné à `count(agentId)`

### 4.2bis Prédicats graphiques (modes débutant et avancé)

Le bloc **Prédicats** de l'éditeur de comportement propose trois groupes de prédicats graphiques, chacun avec un bouton `+` pour ajouter une ligne, un bouton `Aide` contextuel et une corbeille par ligne :

- **Âge de la simulation** (`Simulation age`) : lignes `[relation] [valeur entière]`. Chaque ligne porte sur l'âge de l'agent au pas courant (1 au premier pas de l'agent, 0 pour une génération spontanée).
- **Seuils des champs** (`Field thresholds`, visible si le modèle a au moins un champ) : lignes `[champ] [relation] [valeur 0..1]` sur la valeur du champ dans la case du comportement.
- **Nb voisins** (`Nb Neighbours`) : lignes `Nb [type d'agent] [relation] [0..8]`.

**Toutes les lignes de tous les groupes sont combinées en ET** (et avec la formule de prédicat si elle est renseignée en mode expert) : le comportement ne s'applique que si chaque condition est vraie.

Stockage : `Behaviour.agePredicates`, `Behaviour.fieldPredicates`, `Behaviour.agentCountPredicates`. Le prédicat unique historique `Behaviour.agePredicate` reste lu et évalué ; l'éditeur le replie dans la première ligne d'âge à l'ouverture (`migrateLegacyAgePredicate`), donc un ancien fichier reste utilisable et se normalise dès la première édition.

### 4.3 Expressions de condition

Expressions logiques avec parenthèses et opérateurs :

```
count(1) > 2 && (count(2) == 1 || count(3) == 0)
```

- `count(agentId)` : nombre de voisins du type donné (les 8 cases adjacentes) ; `count({ids})` somme plusieurs types et `count({ids}, x, y)` compte autour de la case absolue (x, y)
- `onAgent(id)` : vrai si **au moins un des huit voisins** contient un agent de l'agent `id` (la case centrale n'est pas comptée, comme pour `count()`) ; `onAgent({ids})` accepte une liste de types ; `onAgent(id, dx, dy)` teste une **case unique** à l'offset (dx, dy), la case centrale étant **incluse** pour `(0, 0)`, et `onAgent({ids}, dx, dy)` accepte aussi une liste. `dx` et `dy` valent -1, 0 ou 1 — toute autre valeur est refusée par la validation de formule. Les deux formes renvoient un booléen, donc elles se composent avec `&&`, `||` et `!` (`onAgent(0) && !onAgent(1)`) ; les offsets sont toriques.
- **Prédicats d'ensemble sur le voisinage** : `hasAnyOf({0,1})` (au moins un des types listés est présent), `hasAllOf({0,1})` (tous), `hasOnly({0,1})` (aucun type hors de la liste ; les types listés peuvent être absents), `hasExactly({0,1})` (exactement ceux-là, ni plus ni moins). Les noms disent la direction de la comparaison, contrairement à `isSubsetOf`/`isSupersetOf`. La liste `{…}` n'est acceptée **que** comme argument de ces quatre fonctions : `{0,1}` seule, `count(0) + {1}` ou `field({0})` sont refusés par la validation, la liste vide `{}` aussi (deux conventions s'opposeraient : `hasAnyOf({})` toujours faux, `hasAllOf({})` toujours vrai), ainsi qu'un identifiant inexistant. Ce sont des booléens, donc ils se composent avec les autres prédicats (`hasAnyOf({0,1}) && hasOnly({0,1}) && step > 3`), dans un comportement **ou** dans une formule de champ ; la condition d'un modificateur les refuse (un modificateur s'évalue hors de toute case, donc sans voisinage).
- **Limite des prédicats d'ensemble : 30 types d'agents.** L'ensemble des types présents est un masque d'entiers, un bit par type dans un entier 32 bits dont le bit 31 est le signe : les identifiants **0 à 29** sont représentables. Au-delà de 30 types d'agents, un masque débordé répondrait un résultat faux en silence : le **diagnostic du modèle** signale alors explicitement la formule (`Predicate` ou `Formula`), et non l'exécution. Utiliser `count(agentId)` dans ce cas.
- **Propriétés d'agent** : chaque type d'agent peut déclarer des valeurs nommées et typées (`unsigned int`, `int`, `bool`, `double`, `positive double`, `vector2<double>`, `vector3<double>`, `matrix2<double>`, `matrix3<double>`, `string`), avec une valeur par défaut. `age` est la propriété intégrée, d'identifiant 0, dont la valeur par défaut est l'âge de naissance des agents du type. Un nom de propriété n'a qu'un type dans tout le modèle. Les valeurs suivent l'agent quand il se déplace et reprennent leur défaut quand il apparaît.
- **Transfert de propriétés** : à droite de chaque produit, la colonne « Propriétés » choisit une propriété, une opération (`copy`, `transfer`, `exchange`, `add`, `sub`) et le réactif source. L'opération n'est appliquée que si les deux types déclarent la même propriété du même type ; « Avec l'âge de » des anciens modèles est converti à l'ouverture en `copy` de `age`.
- Variables : `step` (étape courante de la simulation), `x`, `y`, `z` (position) et les variables globales déclarées dans l'onglet **Variables**, lues par `get(P, nom)` et écrites par `set(P, nom, valeur)` (§4.18)
- `age(n)` : âge du **réactif** `n` — `1` = agent principal, `2` à N+1 = voisins des réactions, même numérotation que la colonne « Avec l'âge de » ; `0` si le réactif n'existe pas
- `age(dx, dy)` : âge de l'agent de la case au décalage (dx, dy), offsets -1, 0 ou 1, **case centrale (0, 0) comprise** ; `0` si la case est vide. Comme `onAgent(id, dx, dy)`, la lecture porte sur la grille : une paroi fermée ne la masque pas
- `ageAt(x, y)` : âge de l'agent de la case **absolue** (x, y), coordonnées enroulées ; c'est l'ancienne forme à deux arguments de `age`, renommée
- Opérateurs : `&&`, `||`, `!`, comparaisons, parenthèses
- La formule doit être un **prédicat logique** (renvoyer `true`/`false`) : `sin(step)` est refusé par la validation
- `field(id)` / `field(id, dx, dy)` (case courante ou offset) et `agent(x, y)` sont disponibles dans les formules de comportement
- Validation automatique dans l'interface et dans le diagnostic du modèle
- Dans l'interface, la ligne de formule est libellée **Predicate** (mode expert uniquement)
- La formule est combinée en **ET** avec les prédicats graphiques des modes débutant/avancé (âge, seuils de champs, nb voisins)

### 4.4 Mise à jour parallèle ou séquentielle

Chaque simulation peut choisir son mode de mise à jour :

- **Parallèle** (défaut) : tous les comportements sont calculés à partir de l'état au
  début du pas, puis appliqués simultanément. C'est le mode adapté aux automates
  cellulaires : le comptage des voisins ne dépend pas de l'ordre de mise à jour.
- **Séquentiel** : les comportements sont appliqués immédiatement, dans un ordre
  aléatoire. Un comportement peut donc voir les changements des comportements
  précédents.

Le basculement se fait par un bouton dans la barre d'outils (icône « couches » pour
le mode parallèle, « liste » pour le mode séquentiel). Le changement réinitialise
la simulation.

L'implémentation utilise un double tampon : les lectures se font sur l'état courant,
les écritures sur une copie, qui devient l'état courant à la fin du pas.

**Parallélisation CPU** : quand le mode parallèle est actif et que la grille fait au
moins 100×100, le calcul du pas est réparti sur plusieurs threads (80 % des
processeurs disponibles). Chaque bloc de cellules possède ses propres accumulateurs,
qui sont fusionnés à la fin du pas. L'exécution est séquentielle sur Kotlin/JS
(mono-thread) et parallèle sur JVM.

**Champ `updatePlan`** : le plan de mise à jour est stocké dans le modèle, sous forme
d'un champ optionnel `updatePlan` (après `description`, avant `agents`) :

```json
{
  "name": "Fourmis",
  "description": "Agent bleus et rouges",
  "updatePlan": "Sequential",
  "grains": [ ... ]
}
```

- Valeurs : `"Parallel"` (défaut) ou `"Sequential"`.
- Le champ n'est écrit que lorsque le plan est `"Sequential"`.
- Au chargement, `ModelAndSimulation.applyUpdatePlan()` applique le plan à la simulation.

> **Nomenclature** : le code utilise `Entity` / `EntityModel` (et `entities`, `entity`,
> `entityId`, `entityProxy`) ; les clés JSON historiques `grains`, `grain`, `grainId`,
> `grainProxy` sont conservées pour la compatibilité des fichiers `.nbd2` et de NISMA.

### 4.5 Actions de comportement (`actions`)

Un comportement peut définir des actions exécutées **après** les réactions, dans la
ligne **Actions** (après « Reactions », avant les effets de champs) :

```
AddProduct(0, 1, 0), Remove(1, 0, 0), Move(0, 0, 0, 1, 0), SetField(2, 0, 0, 0.5)
```

- `AddProduct(id, dx, dy)` : crée un agent de type `id` à l'offset (dx, dy) (case cible vide uniquement)
- `AddProduct(id, N)` : ajoute jusqu'à `N` agents de type `id` dans les 8 cases voisines vides (tirage sans remise)
- `Remove(id, dx, dy)` : détruit l'agent de type `id` à l'offset (dx, dy)
- `Move(id, dx1, dy1, dx2, dy2)` : déplace l'agent de type `id` de (dx1, dy1) à (dx2, dy2)
  (cible vide, ou même type : échange de cases)
- `SetField(id, dx, dy, valeur)` : fixe la valeur du champ `id` (bornée [0, 1])
- `AddField(id, dx, dy, delta)` : ajoute `delta` à la valeur du champ `id` (résultat borné [0, 1])
- `ClearField(id, dx, dy)` : remet la valeur du champ `id` à 0
- Les offsets sont relatifs à la case du comportement et suivent ses **conditions aux limites** : une paroi ouverte (torique, défaut) replie la case modulo la grille, une paroi fermée la rend inatteignable ; `AddProduct(id, N)` tire parmi les voisins visibles selon ces mêmes parois
- Les anciennes formes `Add(...)` / `Add(id, N)` de comportement sont refusées : écrire `AddProduct(agent, dx, dy)` ou `AddProduct(agent, N)` (côté modificateur : `AddAgent(world, agent, N)`)
- Les arguments sont des expressions numériques (`step`, `x`, `y`, `count(agentId)`, `field(id, dx, dy)`, fonctions mathématiques)
- Validation automatique dans l'interface (champ **Actions** + aide) et dans le diagnostic du modèle

### 4.5bis Méta-actions des modificateurs (`modifiers[].actions`)

Les méta-actions ne s'écrivent **plus** dans un comportement : `validateActionFormula()` les
refuse. Elles vivent dans la formule d'actions d'un **modificateur de simulation**
(`model.modifiers[]`), exécutée une fois par pas, **au début du pas et avant les
comportements**, quand sa condition est vraie.

**Règle de casse** : les méta-fonctions et les méta-tests commencent par une **majuscule** ; les
fonctions de formule et les prédicats restent en **minuscules** (`abs`, `min`, `max`, `sin`,
`cos`, `count`, `field`, `age`, `agent`, variables `step`, `x`, `y`, `z`, `current`).

**Boucle de course** — ces actions pilotent la simulation, pas la grille (drapeaux du
`Simulator` consommés par la boucle, jamais la file des commandes de grille) :

| Action | Effet |
|---|---|
| `Pause()` | arrête la course à la fin du pas courant, **définitivement** (un bandeau d'avertissement le signale, la course ne repart que par le bouton Run ou le pas à pas) |
| `Pause(t)` | **pause minutée** : gèle la course pendant `t` secondes **réelles** (`t` > 0, littéral ou expression, ex. `2.5`) puis la relance seule ; aucun pas n'est exécuté et le bandeau indique la durée |
| `RunOneStep()` | exécute exactement un pas de plus, puis se met en pause |
| `RunNStep(N)` | exécute N pas de plus (N >= 1, arrondi) puis se met en pause ; `N <= 0` est ignoré |
| `Rewind()` | revient à l'état initial **sans relancer** (même effet que le bouton de rembobinage) |
| `Restart()` | revient à l'état initial **et relance** la course |

**Captures** — `Capture()` (sans argument) demande une image (JPEG qualité 0,95 par défaut, ou PNG
sans perte) de la vue de simulation, prise à la fin du pas qui l'émet, après le rendu complet et
avant le pas suivant. Le
noyau ne dessine rien : il incrémente un simple compteur (`Simulator.captureRequestCount`, sur le
modèle de `modifierPauseCount`), que la vue consomme (`consumeCaptureRequest()`) pour encoder le
canevas. Le fichier s'appelle `NOM_MODELE__PAS.jpg` (`GoL_Modifiers__12.jpg`), le nom du modèle
étant nettoyé pour le système de fichiers (caractères interdits, espaces et points en début et en
fin, longueur bornée à 64 ; repli explicite `model`). Il est écrit dans `captures/NOM_MODELE/` du
**dossier de travail** (bouton maison de la rangée « Informations sur le modèle », icône `fa-home`
pleine, infobulle portant l'état : `showDirectoryPicker` qui s'ouvre dans le dossier courant,
`handle` dans la base IndexedDB
`centyllion-home` — seule de son espèce, le magasin `handles`, clé `home` —, permission
renouvelable d'un clic), ou **téléchargé** quand aucun dossier n'est défini — un message dit
toujours laquelle des deux voies a été suivie. Aucun octet d'image n'est stocké par le navigateur :
la capture reste un `Blob` en mémoire jusqu'à l'écriture ou au téléchargement. Voir l'aide
intégrée §9 pour les limites par navigateur.

### 4.5quater Onglet **Enregistrements** (réglages de capture et de CSV)

Le dernier onglet des paramètres, **après Modèle**, décide de ce que l'application écrit. Ses
réglages sont des préférences **du navigateur** : ils vivent dans `localStorage`, sous la clé
`centyllion-recording-settings` (une ligne `clé=valeur` par réglage), et **jamais** dans le fichier
`.nbd2` — ouvrir un projet venu d'un autre poste ne change pas la façon dont ce poste enregistre.

| Réglage | Valeurs | Défaut |
|---|---|---|
| Format des images | JPEG (avec perte) / PNG (sans perte) | JPEG |
| Qualité JPEG | curseur 0,50 → 1,00, pas de 0,05 (désactivé en PNG) | 0,95 |
| Résolution | « taille de l'écran » (le canevas affiché) / « taille de la grille » | taille de l'écran |
| Pixels par cellule | 1 → 8 (n'agit qu'en taille de grille) | 4 |
| Séparateur CSV | tabulation / virgule / point-virgule / espace | tabulation |

**Taille de la grille** : la grille entière est redessinée **hors écran** à `N` pixels par cellule,
puis encodée. L'image fait exactement `largeur × N` par `hauteur × N` pixels (grille 100 × 100 à
4 pixels par cellule → 400 × 400), quel que soit la fenêtre, et ne contient que les cellules et les
champs — la grille de dessin, la sélection et l'aperçu du pinceau sont des aides de l'écran. Les
deux modes réutilisent le **même rendu** (`SimulatorViewController.paint`), paramétré par
l'échelle : il n'existe pas de second moteur de rendu. C'est ce réglage, et non la qualité, qui
change réellement le détail d'une capture : à qualité 0,50 comme à 1,00, les dimensions sont
identiques et seul le poids du fichier change.

**Séparateur CSV** : il est écrit entre les colonnes des **deux** exports de courbes
(`agents.csv`, `fields.csv`), en-tête compris. Un nom qui contient le séparateur est **mis entre
guillemets** (guillemets internes doublés) : `step,"Membrane, interne",Autre` en virgule, si bien
que le nombre de colonnes reste celui du modèle. Les règles pures (bornes, conversions, échappement,
sérialisation) sont dans `core/.../model/recording.kt` et testées par
`core/src/commonTest/.../RecordingSettingsTest.kt` — une valeur absente, corrompue ou hors bornes
retombe sur sa valeur par défaut (séparateur inconnu → tabulation).

`Pause(t)` est une **pause de confort** (démonstration), pas une horloge de modèle : elle
n'exécute aucun pas, donc la grille et la trajectoire des états ne dépendent pas du temps et
restent **reproductibles** dès que le déclencheur l'est (`step == 10`, un comptage, une valeur de
champ). Seule sa **durée** vient de l'horloge de la machine : au moins `t` secondes, davantage dans
un onglet d'arrière-plan. Un `Pause()` ou un `Pause(t)` émis par un modificateur affiche un bandeau
`notification is-warning` au-dessus de la vue de simulation ; celui d'une pause minutée disparaît à
la reprise automatique.

**Population et activation** : `AddAgent(world, [id,] agent, N[, fill])` (forme courte sans id du monde 0),
`AddAgent(rect, id, agent, N, x1, y1, x2, y2[, fill])`, `AddAgent(circle, id, agent, N, x, y, radius[, fill])`,
`AddAgent(line, id, agent, N, x1, y1, x2, y2)` (N agents tirés sur la ligne), `AddAgent(point, id, agent, x, y)`,
`EraseAgent(rect, id, [agent,] x1, y1, x2, y2[, fill])`, `EraseAgent(circle, id, [agent,] x, y, radius[, fill])`,
`EraseAgent(line, id, [agent,] x1, y1, x2, y2)`, `EraseAgent(point, id, [agent,] x, y)`, `EraseAgent(world, [id,] agent[, fill])`,
`Set(B|M|F|S|G|X, id, ON|OFF)` — le type d'abord, l'identifiant ensuite, l'interrupteur en dernier :
`Set(B, 2, OFF)` éteint le comportement 2, `Set(M, 0, ON)` rallume le modificateur 0,
`Set(F, 1, OFF)` gèle le champ 1 (il garde ses valeurs, ne produit plus, ne diffuse plus, ne
décroît plus ; `Set(F, 1, ON)` le reprend). Les formes courtes `r/c/l/p/w` sont acceptées pour
`rect/circle/line/point/world`. `world` est l'entité monde d'id 0 (implicite, absente du JSON tant
qu'il n'y a qu'un layer ; l'écrire est facultatif pour la seule forme `world`). Les méta-formes ne
replient **jamais** les coordonnées : une cellule hors grille est perdue. Les anciennes formes
`AddRect`, `AddCircle`, `DrawLine`, `EraseRect`, `EraseCircle`, `Erase`, `AddDisc`, `EraseDisc` et
`Within` sont refusées avec un message qui rappelle la réécriture ; les modèles du dépôt ont été portés.

Le drapeau **`fill`** des formes (rect, circle, world) est un **littéral** `true` / `false`, écrit en dernier
(`AddAgent(rect, 0, 1, 10, 0, 0, 9, 9, false)`) : `true` (le défaut quand il est omis) trace la forme pleine,
`false` son contour seul. Un argument non booléen à cette place est refusé avec un message explicite.
Le contour est calculé à partir du plein de la même forme — rectangle des mêmes coins moins son
intérieur, disque de rayon `r` moins celui de rayon `r − 1` — par les deux fonctions pures
`rectangleRows` / `circleRows` (`core/.../model/shapes.kt`), que le simulateur **et** la barre de
dessin utilisent : il n'existe qu'une seule définition du disque dans l'application.

**Champs — peinture, remplissage et exclusion** (méta-actions de modificateur) : les gestes de la
barre de dessin en mode Champ, exécutés au début du pas. `SetField`/`AddField` gardent leur forme
de cellule (`SetField(id, dx, dy, valeur)`, comportement seulement) ; préfixés par une forme, ils
deviennent des méta-actions de peinture comme `AddAgent`/`EraseAgent` :

| Action | Effet |
|---|---|
| `SetField(point, champ, x, y[, options])` | tampon rond de diamètre `size` (défaut 1), remplace la valeur du champ |
| `SetField(line, champ, x1, y1, x2, y2[, options])` | cellules Bresenham de la ligne, chacune tamponnée par la brosse ronde de diamètre `size` |
| `SetField(rect, champ, x1, y1, x2, y2[, options])` | rectangle plein avec dégradé de dureté, ou contour avec `fill=false` |
| `SetField(circle, champ, x, y, radius[, options])` | disque de centre `(x, y)` et de rayon `radius`, plein avec dégradé radial, ou contour |
| `SetField(world, champ[, options])` | toute la grille (ou son contour avec `fill=false`) |
| `AddField(...)` | même grammaire que `SetField`, mais **ajoute** la contribution (bornée à 1) au lieu de remplacer |
| `EraseField(...)` | même grammaire, mais **gomme** : ramène la valeur vers 0 selon le poids et la dureté |
| `EraseField(world, champ)` / `EraseField(world, All)` | vide un champ / tous les champs (poubelle des champs) |
| `FillField(champ, x, y[, options])` | remplissage 4-connexe depuis `(x, y)`, les agents exclus sont des murs |

`champ` est l'identifiant d'un champ, ou `All` pour tous les champs (comme la sélection multiple
Ctrl/Cmd de l'explorateur). Les coordonnées sont **absolues** et les cases hors grille sont
perdues : aucune forme ne replie les bords. Les options se placent **après** les arguments
positionnels, sous la forme `nom=valeur`, dans n'importe quel ordre :

- `force=0..1` (défaut 1) : valeur visée par la passe ; `hardness=0..1` (défaut 1) : dureté du
  profil (1 = poids 1 partout, 0 = nul au bord et maximum au centre) ;
- `size=entier >= 1` (défaut 1, formes `point` et `line`) : diamètre de la brosse ronde ;
- `fill=true|false` (défaut `true`, formes `rect`, `circle`, `world`) : forme pleine ou contour ;
- `effect=Replace|Add` (`FillField` seulement) : remplace le fond ou ajoute la force au fond ;
- `exclude=None|All|<id d'agent>` (défaut `None`) : aucune exclusion, tous les agents, ou un type
  d'agent. Une case d'agent exclu est un **masque strict** : ni remplacée ni traversée par le
  remplissage ; `FillField` la traite comme un mur 4-connexe.

Exemples (formule d'actions d'un modificateur) :

```
SetField(rect, 0, 10, 10, 30, 30, force=0.8, hardness=0.5, exclude=All)
AddField(circle, 1, 25, 25, 8, force=0.3, exclude=All)
EraseField(line, 0, 5, 50, 95, 50, size=3, hardness=1)
FillField(All, 25, 25, force=1, effect=Replace, exclude=All)
EraseField(world, All)
```

Les formules de poids et de peinture sont les mêmes que celles de la vue
(`core/.../model/fieldPainting.kt` : brosse radiale, rectangle/disque à dureté, ligne Bresenham
tamponnée, remplissage 4-connexe) : `FieldMetaActionsTest` couvre la syntaxe et l'exécution,
`FieldPaintingTest` les profils et le remplissage. Côté agents, les opérations de dessin restent
couvertes par `AddAgent`/`EraseAgent` (`rect`, `circle`, `line`, `point`, `world`, drapeau
`fill`, tirage de `N` agents sur la forme) ; il n'y a pas de dégradé ni d'exclusion pour les
agents, qui sont discrets.

**Commandes de grille** : `Show(id)`, `Hide(id)`, `DisplayProperty(name|None)`, `DisplayMask(id|None|All)`,
`DisplayGeometry(id|None|All)`, `DisplayRender(enabled[, palette])`, `Select(x1, y1, x2, y2)`, `Cut()`, `Copy()`,
`EraseSelection()`, `Paste(x, y, overwrite)`, `FlushSelection()`, `Unselect()`,
`PasteAndFlush(x, y, overwrite)`, `Rotate(N)`, `FlipX()`, `FlipY()`,
`AllowToricSelection(enabled)`, `AllowOverwriting(enabled)` (voir l'aide §7).

**Commandes d'affichage** (méta-actions, exécutées à la fin du pas comme les autres commandes de grille) :
`DisplayProperty(name)` choisit la propriété encodée dans la saturation des agents (`DisplayProperty(None)` n'en affiche aucune ; un nom simple s'écrit nu ou entre guillemets, par exemple `DisplayProperty("cyclin")`) ;
`DisplayMask(id)` superpose le masque de la mesure `id` (`DisplayMask(None)` aucun, `DisplayMask(All)` toutes les mesures) ;
`DisplayGeometry(id)` superpose les cases-frontières de la géométrie `id` (`DisplayGeometry(None)` aucune, `DisplayGeometry(All)` toutes) ;
`DisplayRender(true|false)` allume ou éteint le mode Rendu normalisé des champs et `DisplayRender(enabled, palette)` choisit aussi la palette (`Viridis`, `Magma`, `Inferno`, `Greyscale` ; omise, la palette courante est conservée). Les widgets de la barre de simulation reflètent immédiatement l'état commandé.

**Fin d'opération et rectangle de sélection** : quatre commandes *terminent* une opération et
**lâchent donc le rectangle de sélection**, exactement comme `Unselect()` — `EraseSelection()`,
`FlushSelection()`, `PasteAndFlush(x, y, overwrite)` et `Unselect()` elle-même
(`GridCommand.dropsSelection`, appliqué par `applyGridCommands` après le travail de la commande).
Ce lâcher ne touche que l'affichage : `FlushSelection()` vide la mémoire (le presse-papiers), la
grille n'est pas modifiée, et `PasteAndFlush()` colle d'abord (le collage a besoin du
presse-papiers) avant de vider la mémoire. `Unselect()` ne fait que cela : ni la grille ni la
mémoire ne changent — l'action « Déselectionner » existe donc déjà, dans la barre d'édition
(bouton, Ctrl+Maj+S, clic droit dans la sélection) comme dans les formules.

**Tests d'état**, réservés à la condition d'un modificateur : `IsActive(B|M|F, id)` — le type
d'abord — `IsToricSelectionOn()`, `IsOverwritingOn()`, `IsVisible(id)`. `IsBehaviourActive(id)` et
`IsModifierActive(id)` restent acceptés et valent `IsActive(B, id)` et `IsActive(M, id)`.

`pause()` en minuscules reste accepté comme **alias de compatibilité** de `Pause()` pour les
modèles déjà enregistrés (il a été la seule méta-fonction à ne pas respecter la règle de casse) ;
il est **obsolète** et n'est plus documenté ailleurs que comme alias. `AddDisc` et `EraseDisc` sont
de même les anciens noms de `AddCircle` et `EraseCircle` : acceptés, obsolètes, remplacés dans
l'aide par les noms du cercle.

### 4.5ter Journal de la simulation

Sous l'écran de simulation — sous le cadre vert, la grille et sa barre de modes — un panneau
**journal** remplace les messages flottants qui recouvraient le haut de la grille. Une ligne
porte son **niveau en toutes lettres** (la couleur n'est jamais le seul signal), le **numéro de
pas affiché** et le message :

| Niveau | Couleur | Ce qu'il signale |
|---|---|---|
| `META` | bleu | une méta-action exécutée par un modificateur, par exemple `Pause(2) exécutée` |
| `INFO` | vert | un événement normal : capture écrite ou téléchargée, journal exporté, import ou chargement depuis la galerie |
| `WARN.` | orange | un point à vérifier : pause demandée par un modificateur (avec sa durée), permission du dossier à renouveler, fichier illisible |
| `ERREUR` | rouge | un échec : capture impossible, écriture refusée, fichier non décodable |

Le tampon vit dans le noyau (`Simulator.journal`, `core/.../model/journal.kt`) et il est **borné à
200 entrées** : les plus anciennes sortent. Les méta-actions l'alimentent **au moment où elles
s'exécutent** ; la vue y ajoute ce qu'elle est seule à savoir (capture écrite, pause demandée par
un modificateur, messages de la galerie et de l'import). Un rembobinage ne l'efface pas, un nouveau
projet repart d'un journal vide. Les **dialogues de confirmation restent des dialogues** : le
journal ne remplace pas une question.

L'en-tête **replie** la liste ; replié, il annonce le **nombre d'avertissements**. L'état est
mémorisé dans `localStorage` (`centyllion-journal-collapsed`). L'**icône d'export**, à droite de
l'en-tête, est désactivée quand le journal est vide et ne le vide jamais : elle écrit
`journal/NOM_MODELE__journal.txt` dans le dossier de travail — nom nettoyé comme celui d'une
capture — ou télécharge le même fichier. Le texte contient une ligne d'en-tête (date et nom du
modèle) puis une ligne par entrée, `niveau`, `pas` et `message` séparés par des tabulations, avec
les mots fixes `meta`, `info`, `avert`, `erreur`. Détails : aide intégrée §10.

### 4.6 Barre de dessin

La barre sous la vue aligne les outils (stylo, ligne, **rectangle**, **cercle**, spray, gomme,
déplacement), la taille du pinceau, l'ajout aléatoire et l'effacement total. Le rectangle et le
cercle s'ancrent sur la cellule d'appui et se tracent au relâchement du bouton ; le rayon du cercle
est la distance entre le point d'appui et le pointeur. L'interrupteur **« Fill ? » / « Remplir ? »**,
à côté des outils et dans le style de « Torique ? » et « Écraser ? » de la barre d'édition, décide
pour les deux formes entre **plein** (allumé, le défaut) et **contour** (éteint). Le tracé utilise
les mêmes fonctions pures que les méta-actions `AddRect`/`AddCircle`/`EraseRect`/`EraseCircle`
(`rectangleRows`, `circleRows`) ; une cellule qui déborde de la grille est **repliée** du côté
opposé si « Toric paste » est actif, **perdue** sinon.

Dans la fenêtre **Editing**, les boutons des deux lignes (Copier→Stencil, Suppr→Désélectionner)
sont plus bas (28 px) pour ne pas toucher le bord du cadre rose ; les deux interrupteurs de
collage, renommés **Toric paste** et **Écraser ?**, ne sont plus dans un encadré « Paste options »
et sont alignés sur la deuxième ligne ; les deux lignes partagent le même bord gauche et le bloc
entier est aligné à gauche dans la rangée (`.centy-edit-toolbar`, `align-items: flex-start`,
marges nulles).

### 4.6bis Charger un stencil (« Stencil » dans la barre d'édition)

Le bouton **Stencil** (icône tampon), à droite de Coller dans la barre d'édition, ouvre une
fenêtre qui lit un **motif** et le place dans le **presse-papiers en sélection flottante** : rien
n'est écrit sur la grille, le motif flotte sous la souris exactement comme après un Copier, puis
s'ancre d'un clic gauche, se tourne avec les boutons existants (Ctrl+R, Ctrl+F, Ctrl+Maj+F) et se
colle avec Ctrl+V.

Le format est **détecté tout seul**, sans sélecteur ; quatre formats sont acceptés :

| Format | Reconnaissance | Identifiants |
|---|---|---|
| RLE (Golly) | une ligne `x = L, y = H`, puis éventuellement `rule = …`, commentaires `#N` `#C` `#r` `#c` | `b`/`.` vide, `o` cellule vivante : un corps **sans majuscule** est à deux états et `o` désigne le **premier agent** (id 0), comme `O` dans `.cells` ; une majuscule (`A`…`Z` = états 10 à 35) rétablit la règle **état n = agent n** (`2A` = deux cellules d'agent 10) |
| `.cells` | lignes de `.` et `O` (`o`), commentaires `!`, nom après `!Name:` | le format n'a que deux états : `O` désigne le **premier agent** du modèle (id 0) |
| matrice | un caractère par cellule, `,` espace et tabulation ignorés, lignes `!` et `#` ignorées | `.` vide, `0`-`9` puis `a`-`f` (`A`-`F`) pour les agents 0 à 15 |
| projet `.nbd2` | l'objet JSON du fichier | l'environnement peuplé est extrait avec l'agent de chaque cellule, puis **recadré sur la boîte englobante** des agents |

Tout autre contenu est **refusé** : la fenêtre affiche alors la liste des formats acceptés et
rien n'est chargé.

Un identifiant d'agent **absent du modèle courant** laisse la cellule **vide** ; le journal
signale une seule fois par chargement le nombre de cellules ignorées et la liste des identifiants
en cause. Un motif qui perd toutes ses cellules n'est pas chargé du tout (un presse-papiers
entièrement transparent effacerait sa cible sous « Écraser »).

Le collage d'un stencil suit **exactement** les règles du collage manuel : « Écraser ? » actif, il
remplace les agents rencontrés ; inactif, il ne remplit que les cellules vides du motif, les
autres cellules du motif restant transparentes. « Torique ? » décide du débordement. L'analyse est
pure et vit dans le noyau (`core/.../model/stencil.kt`, `parseStencil` / `Stencil.restrictTo`),
testée sans navigateur ; la fenêtre (`controller/model/StencilDialog.kt`) ne fait qu'appeler
`loadStencil` de la vue, qui remplit le presse-papiers comme `copySelection`. Détails : aide
intégrée §7.5, et bouton **?** à côté de Stencil.

### 4.7 Visibilité des agents et des champs

Dans le panneau latéral (liste des agents, comportements et champs), chaque agent et
chaque champ possède une **case à cocher** (cochée par défaut) à gauche de sa couleur :
- décocher masque l'affichage de ce type d'agent ou de ce champ dans la simulation
  (desktop et web) ;
- la visibilité est session-only (non persistée dans le modèle).

### 4.7bis Infobulle, FPS réels et mode Rendu

**Infobulle.** `SimulatorViewController` garde la dernière case et la dernière position connues
du pointeur (`tooltipCell`, `tooltipClientX/Y`) ; `pointermove` ne fait que les enregistrer, puis
`refreshTooltip()` reconstruit le texte. `render()` rappelle `refreshTooltip()` après chaque
peinture : la valeur des champs et des propriétés sous le pointeur se met à jour à chaque pas
même quand la souris reste immobile. La cellule est oubliée au `pointerleave`, au début d'une
sélection et pendant un panoramique.

**FPS réels.** La barre de lecture garde la pastille cible `fpsLabel` et lui ajoute
`actualFpsLabel` (« fps : … fps »), pilotée par `SimulationRunController` : les heures des pas
exécutés sont conservées dans une fenêtre glissante de 1,2 s et la cadence est
`(n − 1) / (t_last − t_first)`, rafraîchie tous les 250 ms ; la pastille affiche `—` à l'arrêt,
`0` pendant une pause minutée et `is-hidden` la masque. La case **Actual FPS** (`FPS réels`) vit
dans `SimulationSettingsController.environmentPage`, à côté de **Grid**, et appelle
`setActualFpsVisible` ; elle est cochée par défaut. Tooltips : « Number of simulation steps per
second » pour la cible, « Measured simulation steps per second over the last second » pour la
mesure.

**Barre de simulation.** Sous le titre vert **Simulation**, une **ligne permanente
d'exécution** (rewind, run, un pas, pause, plan de mise à jour, itération, curseur de fps, cible
`fps`, cadence mesurée `fps : …`, puis à droite les loupes − / +, le recadrage et le plein écran)
reste au-dessus du cadre rose quelle que soit la fenêtre choisie. Le cadre rose entoure la liste
déroulante magenta et la fenêtre active : la liste propose **Features** (`Caractéristiques`, par
défaut), **Rendering** (`Rendu`), **Drawing** (`Dessin`) et **Editing** (`Édition`).
**Features** regroupe Propriété (avec encodage et « Afficher les autres agents »), Mesure et Géométrie ;
**Rendering** regroupe sur une même ligne les interrupteurs `Render`, `Display agents`
(`Afficher les agents`) et `Grid` (`Grille`), la palette et le curseur `Saturation min` ; **Drawing**
regroupe sur deux lignes compactes, alignées à gauche et centrées verticalement dans la fenêtre,
la barre de dessin, choisie automatiquement selon la sélection (outils et propriétés d'agents si un agent est sélectionné, outils de champs si un ou plusieurs champs le sont, sinon le message « Sélectionnez un agent ou un ou plusieurs champs (crtl+click) dans le navigateur ») ; **Editing** regroupe les deux lignes d'édition
(copier/couper/coller/stencil, puis supprimer/pivoter/miroirs/désélectionner et les options de
collage). Les fenêtres compactes
partagent la classe `.centy-mode-row` et une **hauteur fixe égale à celle du mode Editing**
(`5.25rem`, le plus haut), centrées verticalement : la grille sous le cadre rose ne saute plus
quand on change de mode. Un menu déroulant ouvert (Propriété, Mesure, Géométrie…) fait passer sa
rangée en `overflow: visible` (`.centy-mode-row-dropdown-open`, observée sur la classe des
`.dropdown`) pour s'afficher en surimpression de la grille au lieu d'être coupé par le cadre. Si la largeur manque, elles défilent horizontalement sans barre visible. Le
cadre rouge séparé sous la grille a disparu : dessin et édition vivent dans la barre de
simulation. **Infobulles** : `installDelayedTooltips` (`DelayedTooltips.kt`) transporte le texte
des attributs `title` dans `data-tooltip`, retire les `title` et affiche l'infobulle dans un
unique calque `#centy-floating-tooltip` en `position: fixed` ajouté au `body`, après deux
secondes de survol ou de focus. Tous les pseudo-éléments CSS d'infobulle (`[data-tooltip]::before`,
`::after`, `.centy-tooltip::before`, `::after`) sont désactivés : les anciens `::before` de Bulma
et `::after` de `.centy-tooltip` étaient rognés par l'`overflow-x: auto` du cadre rose et
laissaient des bandes noires coincées dans la barre. Le calque fixe échappe à tout ancêtre à
défilement, se positionne sous l'élément (au-dessus s'il manque de place) et reste dans la
fenêtre. Tous les boutons, interrupteurs, curseurs et listes de la ligne d'exécution et des
quatre modes de la barre de simulation ont un texte d'infobulle (vérifié au navigateur dans NF
et EB).

**Mode Rendu.** L'interrupteur `Render` et son sélecteur de palette (`renderPaletteSelect`,
désactivé hors mode Rendu) sont dans la fenêtre **Rendering** de la barre (`renderingRow`) ; ils
activent `SimulatorViewController.renderMode` et `renderPalette`. L'interrupteur **Display
agents** active `renderAgents` (vrai par défaut) : en mode Rendu, la couche transparente
`agentBuffer` est redessinée par-dessus les champs normalisés, ce qui garde les agents visibles
même quand les champs sont opaques. L'interrupteur **Grid** et le curseur **Saturation min**
règlent respectivement l'affichage de la grille et la saturation minimale de l'encodage des
propriétés ; ils modifient l'affichage sans relancer la simulation et partagent leur état avec
l'onglet **Settings > Environment**. Le noyau porte `FieldPalette` (`Viridis`, `Magma`, `Inferno`,
`Greyscale`, ancrages RGB interpolés linéairement) et `normalizeFieldValue(value, min, max)` dans
`core/.../model/fieldPalettes.kt`. Dans `fieldLayer`, le mode Rendu calcule le minimum et le
maximum finis des valeurs courantes du champ, normalise chaque case, lit la table de palette
(256 entrées) et peint la couche à l'opacité du champ ; le mode normal garde la couleur unique et
la rampe d'alpha historique. Le mode est un réglage de vue : il ne modifie ni les valeurs ni le `.nbd2`, et s'applique aussi
aux captures (`paint`). Défauts d'affichage dans `SimulationSettings` (`displayProperty`,
`displayOthers`, `renderMode` (défaut vrai), `renderPalette` (défaut Viridis), `renderAgents`
(défaut vrai), omis lorsqu'ils valent le défaut) : appliqués
par `SimulationRunController.applyDisplayDefaults` à l'ouverture d'un modèle, lors d'une nouvelle
simulation et quand ces quatre réglages changent. Une propriété inconnue du nouveau modèle est
écartée : après un chargement, la liste revient à `None` au lieu de garder la propriété du modèle
précédent. Tests noyau : `FieldPaletteTest` (normalisation, plage constante/NaN, extrémités et
bornes des palettes, correspondance des libellés de palette, conservation des défauts d'affichage
et omission des valeurs par défaut).

**Édition des champs par dessin.** La fenêtre **Drawing** n'a pas de sélecteur de mode : la
barre choisit automatiquement les outils d'agents si un agent est sélectionné, les outils de
champs si un ou plusieurs champs sont sélectionnés, et affiche sinon le message « Sélectionnez un
agent ou un ou plusieurs champs (crtl+click) dans le navigateur ». En mode Champ, le choix
**Remplacer / Ajouter** (`108 px`, « Remplacer » entier) se place à gauche avant les icônes, et
les propriétés du champ occupent la ligne du bas. La liste de champs de la barre
a été supprimée : la sélection se fait dans l'explorateur. Un clic simple sélectionne un champ ;
**Ctrl/Cmd/Maj + clic** ajoute ou retire un champ de la sélection multiple (les agents restent en
sélection simple). Toutes les opérations de dessin s'appliquent ensemble aux champs
sélectionnés. Les listes affichent les noms comme l'explorateur : `NOM (A,id)` pour un agent,
`NOM (F,id)` pour un champ.

- **Agent** : outils `Move`, `Pen`, rectangle, disque, ligne, spray, gomme ; nombre d'agents du
  spray et bouton spray ; poubelle groupée avec sa liste (`Tous les agents` ou un type
  `NOM (A,id)`). Le titre `Taille du spray` est groupé avec sa liste (`128 px`, « Personnalisée »
  entier). La ligne de propriétés contient `Remplir ?` **avant** l'interrupteur puis la taille du
  spray (`Fin`, `Petit`, `Moyen`, `Grand` ou `Personnalisée`) ; en taille personnalisée
  apparaissent un curseur de 0 à la taille maximale de la grille et une saisie manuelle.
- **Champ** : outils tracé à main levée, rectangle, disque, ligne, **remplissage** (pot) puis
  gomme ; poubelle groupée avec sa liste (`Tous les champs` ou un champ `NOM (F,id)`). Rectangle,
  disque et ligne affichent leur cadre, leur cercle ou leur ligne pendant le glissement ; au
  relâchement, la forme est peinte avec la force et la dureté, `Remplacer/Ajouter` et l'exclusion
  d'agents. `Remplir ?` précède aussi l'interrupteur en mode Champ et choisit intérieur plein ou
  contour pour rectangle et disque. La ligne de propriétés contient `Size` (curseur 1–20 et
  saisie manuelle jusqu'à la taille maximale de la grille ; au-delà de 20 le curseur devient
  rouge et reprend la valeur de saisie quand on le déplace), `Dureté` et `Force` (curseurs et
  saisies normalisées dans `[0, 1]`), puis le préfixe **croix X rouge + « Exclusion : »** groupé
  avec la liste (`126 px`, séparé de la saisie de Force par `0.4rem`), qui propose `Aucun`,
  `Tous les agents` ou un type `NOM (A,id)`. La brosse libre est ronde, avec taille, dureté et
  force. Le pot remplit en 4-connexité depuis la case cliquée.
- **Ligne de champ** : les cellules de la ligne viennent d'un **Bresenham exact** (huit
  octants, extrémités incluses), et chacune est tamponnée par la brosse ronde (`Size`, dureté,
  force). Une ligne de `Size = 1` est donc une suite continue de cellules même en biais (plus de
  pointillés) ; une ligne plus épaisse est l'union des tampons le long de la ligne. La brosse
  des agents utilise le même Bresenham.
- **Dureté** : profil `w = (1 - d) / (1 - h)` pour `h < 1` et `w = 1` pour `h = 1`, où `d` est la
  distance normalisée au centre (brosse, disque, ligne) ou à la boîte (rectangle) : `h = 1`
  donne la valeur de Force partout dans la forme, sans gradient ; `h = 0` donne 0 au bord et la
  Force au centre. La ligne applique désormais ce profil (elle utilisait un poids constant 1).
- **Exclusion et masque** : une case occupée par un agent exclu (le type choisi, ou tous les
  agents) est un masque : aucune opération d'ajout ou de remplacement du champ ne la modifie,
  pour la brosse, les formes et le remplissage ; dans le remplissage, elle agit aussi comme un
  mur 4-connexe. Le masque est aussi appliqué au rendu : la couche de champ est recoupée par le
  tampon des cases exclues (sans lissage), pour que le champ ne bave pas sur les agents et que
  les trous du remplissage restent nets ; changer la liste d'exclusion rappelle `render()`. La
  couche de champ est désormais peinte **à la résolution de la grille** (et non plus à
  demi-résolution en échantillonnant les cases paires) : le rendu des formes coïncide avec les
  cases, sans décalage d'une case vers le bas/la droite (retrait en haut/à gauche, débordement
  sur les agents en bas/à droite).
- **Dynamique des champs** : la perméabilité `fieldPermeable` d'un agent est désormais prise en
  compte des deux côtés de chaque échange (perméabilité de la case centrale × celle du voisin).
  Un agent imperméable (perméabilité 0) ne reçoit donc plus de champ et ne peut plus en laisser
  apparaître sur sa case ; la somme du champ est conservée dans une poche entourée d'agents
  imperméables (test `FieldPermeabilityTest`). La demi-vie par défaut d'un champ reste `10`
  pas pour la compatibilité des anciens `.netbiodyn` (flux2 en dépend, trajectoire verrouillée
  par `ReactionTrajectoryTest`) : un champ sans `halfLife` explicite, comme le `Champ` du modèle
  fourni, décroît donc de `2^(-1/10)` par pas même enfermé ; pour le conserver, mettre
  **Demi-vie** à `0` (affichée `∞`) dans l'éditeur de champ (la diffusion seule est alors
  conservative). Un nouveau champ créé dans l'éditeur part en revanche avec diffusion `0`,
  demi-vie `0` (`∞`) et domaine `[-1, 1]` (`SYMMETRIC`) ; les fichiers existants restent en
  domaine `[0, 1]` (`UNIT`).
- **Pas 0 ou simulation en cours** : au pas 0, la peinture (et la poubelle) d'un champ modifie son
  raster initial (`Simulation.fieldInitial`, liste de `FieldInitialCells(fieldId, cells)`, omise
  quand vide), visible au pas 0, appliqué après les formules `initial` au premier pas et conservé
  par le rewind. Au-delà du pas 0, la peinture et la poubelle des champs comme des agents sont
  éphémères : elles ne touchent pas au design, disparaissent au rewind et au rechargement.
- Tests noyau : `FieldPaintingTest` (profil de brosse, dureté, force, effets, remplissage
  4-connexe, raster initial, sérialisation) et `FieldPermeabilityTest` (poche imperméable et
  conservation d'un champ uniforme sans demi-vie).

### 4.8 Exemples complets

**Prédation** (Agent_A mangé par Agent_B voisin) :
```
C0 : Agent_A -> None
Cij : Agent_B -> Agent_B
```

**Génération catalysée** (Agent_A apparaît si 2 Agent_B voisins) :
```
C0 : None -> Agent_A
Quand : count(Agent_B) > 1
```

**Échange de position** :
```
C0 : Agent_A -> Agent_B
Cij : Agent_B -> Agent_A
```

### 4.9 Conditions aux limites

Chaque agent, chaque comportement et chaque champ a quatre parois, **toriques par
défaut** (retour en bout de plateau). Elles se règlent en **cliquant sur le carré**
dessiné dans l'éditeur, une paroi à la fois, et non avec des interrupteurs :

- **flèche verte** : paroi torique — on la franchit et l'on ressort du côté opposé ;
- **croix rouge** : paroi fermée (imperméable).

Pour un **agent** (éditeur d'agent), une paroi fermée empêche les agents de cet agent de
la traverser ; l'asymétrie est autorisée (gauche fermée + droite ouverte : l'agent du bord
gauche ne sort pas, celui du bord droit sort). Pour un **comportement** (éditeur de
comportement, section *Conditions*), elle ne gouverne pas un déplacement mais le
**voisinage visible** : une paroi fermée rend invisibles les voisins situés au-delà (ni
réactif, ni case cible, ni compté, ni champ lu).

Un **champ** a un état de plus, obtenu en cliquant une seconde fois sur une paroi torique :
**Dirichlet**. La paroi est alors dessinée en **bleu** et un champ de saisie apparaît contre
elle ; les cellules de bord de ce côté prennent la valeur saisie à chaque pas, puis le
champ diffuse vers l'intérieur — un réservoir constant. L'ordre du cycle est
**Imperméable → Torique → Dirichlet**. La valeur saisie peut être négative ; elle est vérifiée
contre le domaine et la contrainte de signe du champ (diagnostic sinon). Au coin de deux parois
imposées, la valeur retenue est leur **moyenne** (seule combinaison symétrique, donc indépendante
de l'ordre de parcours).

Les parois peuvent aussi changer **pendant la course**, sans toucher au modèle, par une
méta-action de modificateur : `SetBoundary(A|B|F, [id,] L|R|U|D, N|T|D[, valeur])` (An agent,
B comportement, F champ ; sans identifiant, toute la famille ; N fermée, T torique, D Dirichlet
réservée aux champs et suivie de sa valeur). Le changement est propre à la simulation, prend effet
au pas suivant et disparaît au rembobinage. Deux tests lisent les parois effectives :
`GetBoundaryType(A|B|F, [id,] L|R|U|D)` (0 fermée, 1 torique, 2 Dirichlet) et
`GetBoundaryValue(L|R|U|D[, id])`.

Les conditions sont stockées dans le modèle (`boundaryConditions` par agent et par
comportement, `walls` par champ), sauvegardées (cf. §4.10). Le booléen `toric` du champ est
toujours écrit à côté de `walls` (vrai quand les quatre parois bouclent) ; un ancien
fichier `toric: false` donne quatre parois imperméables, sans conversion implicite, et une
version antérieure de NetBioDyn relit un nouveau fichier comme avant.

### 4.10 Format de sauvegarde (`.netbiodyn`)

Les fichiers sauvegardés sont compacts : une valeur égale à sa valeur par
défaut est omise (`encodeDefaults = false`), sauf quatre champs qui obéissent
à un contrat explicite d'**écriture complète** pour rester autodescriptifs :

- `boundaryConditions` (agent, comportement) : omis si torique partout ; sinon les **4
  parois sont toujours écrites** (`{"left":false,"right":true,"top":true,"bottom":true}`) ;
- `toric` (champ) : écrit seulement si `false` ;
- `agentCountPredicates` (comportement) : liste omise si vide ; chaque
  prédicat écrit toujours `agentId`, `op` et `count`
  (`[{"agentId":-1,"op":"GreaterThan","count":3}]`) ;
- `sourceReactive` (réaction) : écrite si ≥ 0 ;
- `settings.displayProperty`, `settings.displayOthers`, `settings.renderMode`,
  `settings.renderPalette` : omis quand ils gardent leur valeur par défaut (`null`, `false`,
  `false`, `null` = Viridis).

Lecture rétrocompatible : un `boundaryConditions` partiel (fichiers anciens,
ex. `{"left":false}`) est accepté, les parois absentes valant `true`. Le
projet **NISMA** (C#) est aligné sur ce même contrat
(`NISMA/PROJECT_DOCUMENTATION.md` §2.4).

### 4.11 Mesures et capteurs (éditeur)

Une **mesure** est un élément de modèle qui **observe** sans agir : elle lit un **capteur** (l'union
de ses formes) et calcule des **propriétés de mesure** que les formules peuvent lire. Vocabulaire
fixe : *mesure* = l'élément, *capteur* = la cible. Conception et décisions dans `MESURES.md`.

- **Explorateur** : section **Mesures**, visible dans les **trois modes** (débutant, avancé,
  expert ; les modificateurs restent en mode expert), bouton `+`, ligne sélectionnable avec un résumé
  `2 formes · 2 propriétés · tous les 5 pas`, témoin radio On/Off qui allume ou éteint la mesure,
  étiquette `Nom (S,id)`, suppression par croix.
- **Éditeur** : blocs **Informations** (nom, identifiant, cadence, description, interrupteur
  *Active*, bouton d'aide), **Masque** et **Propriétés de mesure**, séparés par une ligne bleue ;
  ajout de
  **rectangle** et de **cercle**, coordonnées saisies et validées à la frappe, suppression par forme,
  et un **aperçu** dessiné sur la grille réelle (les formes sont tracées géométriquement) ; section
  **Propriétés de mesure** avec nom, opération (`count`, `density`, `sum`, `mean`, `min`, `max`,
  `area`) et argument contextuel (type d'agent, ou propriété d'agent plus `age`) ; diagnostic du
  modèle en bas, calculé par la même fonction que le tableau des problèmes ; aide contextuelle
  complète.
- **Noyau** : `Measure` est un `ModelElement` (identité stable par `uuid`) ; `EntityModel` gagne
  `newMeasure/updateMeasure/dropMeasure/measureForId` ; le diagnostic couvre les mesures (forme
  dégénérée, cadence nulle, argument manquant ou inexistant, nom en double).
- **Échantillonnage** : en fin de pas, un pas de retard assumé ; la **cadence** est réellement
  appliquée — une mesure de cadence `k` n'échantillonne que les pas multiples de `k` et conserve
  valeur **et** date entre deux observations. `sum/mean/…` sur `age` fonctionne (l'âge n'ayant pas de
  magasin de propriétés, il se lit par `ageAt`).
- **Lecture** : `measure(id, "propriété")` ou `measure("nom", "propriété")`, dans une condition comme
  dans une action ; 0 avant le premier échantillon.
- **Courbes** : l'en-tête du cadre porte **une seule liste déroulante** (Agents, Champs, Propriétés,
  Mesures) qui choisit la courbe affichée, et **un seul bouton CSV** qui exporte les valeurs de cette
  courbe (`agents.csv`, `fields.csv`, `properties.csv`, `measures.csv`). La hauteur du cadre suit la
  légende de la courbe affichée ; sans champ ni mesure, la page montre une explication au lieu d'un
  cadre vide.
- **Courbe des mesures** : une série par propriété, nommée `Mesure.propriété`, alimentée par le
  **dernier échantillon** — donc par ce qu'une formule lit (0 avant le premier échantillon, escalier
  si la cadence est > 1).
- **Fichier** : clé facultative `measures` (absente quand il n'y a aucune mesure) ; formes
  discriminées par `"type": "rect" | "circle"`. Un `.nbd2` sans mesures se charge à l'identique.
- **Pas encore là** : populations de capteurs (grille propre), suivi positionnel, superposition des
  zones sur la grille de simulation.

Six tests noyau verrouillent le tout (`MeasureTest`) : comptage/somme/moyenne/densité/surface dans une
zone, agrégat d'âge, cadence, contrat de fichier (absence de clé + aller-retour des formes),
diagnostic, et le délai d'un pas.

---

## 5. Structure du projet

```
CentyllionExtend/
├── core/           # Modèle, simulation, expressions (Kotlin Multiplatform)
├── compose/
│   └── shared/     # Interface Compose Multiplatform (desktop)
├── web/            # Interface navigateur (Kotlin/JS + canvas 2D)
├── db/             # Serveur Ktor REST + SQLDelight (optionnel)
├── gradle/         # Configuration Gradle
├── gradlew         # Wrapper Gradle 8.11
└── web/webroot/    # Ressources web statiques (index.html, css)
```


**Capteur-masque (décisions du 15 décembre 2026, `MESURES.md` §20)**

- **Formes** : point, ligne (`x, y, w, h` signés), stencil (texte `.cells`/RLE/matrice posé en
  `x, y`), rectangle (`x, y, w, h`) et cercle (`x, y, r`) ; chacune en mode **Add** ou **Sub**,
  l'ordre de la liste décidant de l'effet (boutons monter/descendre). Le masque est le repli
  ordonné des formes ; l'aperçu le dessine case par case.
- **Masque d'exécution** : `Simulator` garde un `SensorMask` par mesure (cases vraies = capteurs
  élémentaires), initialisé depuis le design et **restauré par `reset()`** (rewind). Les propriétés
  lisent ce masque en O(nombre de capteurs) au lieu de balayer la grille par propriété.
- **`enabled` + `Set(S, id, ON|OFF)` / `IsActive(S, id)`** : éteinte, la mesure n'échantillonne
  plus mais garde son masque éditable — une simulation peut servir de stencil.
- **Superposition** : liste **Mesure** dans la barre d'affichage (à côté de *Propriété*), elle teinte
  le masque courant d'une mesure sur la grille (le masque d'exécution, pas le design) ; son entrée
  **All** superpose en même temps les masques de toutes les mesures, de la même teinte.
- **Modificateurs** : `AddSensor(rect|circle|line|point|world, [id,] sensor, N, …)` et
  `EraseSensor(...)` (même grammaire que les agents, avec l'identifiant de la mesure),
  `SelectSensor`, `CopySensor`, `CutSensor`, `EraseSelectionSensor`, `FlushSelectionSensor`,
  `UnselectSensor`, `PasteSensor(sensor, x, y, overwrite)`, `PasteAndFlushSensor(...)`,
  `AsAgent(type, Paste(…))`, un seul presse-papiers partagé ; la portée `Within` a été supprimée.
  Les commandes s'exécutent dans le noyau pendant la phase des modificateurs.
- Pas encore là : les populations de capteurs et le suivi positionnel.

### Modules

| Module | Cible | Usage |
|---|---|---|
| `core` | jvm, js, wasmJs | Logique métier, simulation, expressions |
| `compose:shared` | jvm, wasmJs | Interface bureau (Compose) |
| `web` | js | Interface navigateur (Bulma + canvas 2D) |
| `db` | jvm | Serveur REST (optionnel) |

---

## 6. Tests

```bash
# Tests JVM (modèle, simulation, expressions)
./gradlew :core:jvmTest

# Tests JS (nécessite Chrome/Chromium — désactivés par défaut)
./gradlew :core:jsBrowserTest -PenableJsTests=true

# Build complet sans tests JS
./gradlew build
```

Tests couvrant :
- Génération spontanée (`testGenerationBehaviour`)
- Comptage de voisins (`testAgentCountPredicate`)
- Expressions de condition (`testConditionExpression`, `testConditionExpressionFalse`)
- Mise à jour parallèle vs séquentielle (`testParallelUpdate`)
- Validation des formules (`FormulaTest`)
- Journal de la simulation : bornage à 200 entrées, ordre, format d'export (`JournalTest`)
- Lecture des stencils : RLE (commentaires, `rule`, multi-états), `.cells`, matrice et séparateurs,
  `.nbd2` recadré, refus explicites et identifiants d'agents inconnus (`StencilTest`)

---

## 7. Documentation détaillée

- [`PROJECT_DOCUMENTATION.md`](PROJECT_DOCUMENTATION.md) — documentation complète du projet (architecture, modèle, simulateur, UI)
- [`README_Centyllion_Structure.md`](README_Centyllion_Structure.md) — structure des classes et diagramme UML

---

## 8. Références

- Projet original : [github.com/jeancharles-roger/centyllion-app](https://github.com/jeancharles-roger/centyllion-app)
- Simulateur en ligne : [www.centyllion.com](https://www.centyllion.com/)
- Site de référence : [virtulab.univ-brest.fr/netbiodyn.html](https://virtulab.univ-brest.fr/netbiodyn.html)

## 9. Galerie de modèles, cas d'usage et déploiement

### 9.1 À quoi sert la galerie

La galerie est une collection de modèles « exposés » : le modélisateur décide qu'un
modèle mérite d'être montré, lui associe une image (capture de la simulation, ou
vignette générée depuis l'état initial faute d'image), un titre affiché sur
l'image, et une micro-description. Les miniatures sont présentées en grille ; un
clic propose d'ouvrir le modèle dans NetBioDyn (OK) ou d'annuler.

Ces métadonnées (titre, description, image) ne sont **jamais** écrites dans le
fichier de sauvegarde `.nbd2` : le modèle reste un modèle. La description du
modèle, elle, appartient au modèle et s'édite par le bouton « Infos modèle » ;
la description de galerie est une présentation, distincte.

### 9.1bis Mots-clés et filtre

Chaque carte de galerie peut porter des **mots-clés** — `biologie`, `chimie`, `physique`, `sable`,
`eau`… Ils sont écrits dans `Gallery/gallery.json` pour la galerie distribuée, et dans le champ
**Tags** du formulaire pour un modèle ajouté ou modifié, séparés par des virgules.

Ils sont normalisés à l'enregistrement : minuscules, sans espace superflu, sans doublon, triés
(`Biologie, EAU` → `biologie, eau`), ce qui rend le filtre prévisible.

Le filtre est une barre de boutons construite à partir des mots-clés réellement présents :
« Tous », puis un bouton par mot-clé. Les mots-clés retenus se cumulent **en OU** — un modèle est
gardé dès qu'il porte l'un d'eux — et « Tous » efface le filtre. Un filtre sans résultat affiche
« Aucun modèle ne porte ces mots-clés ».

Comme le titre et l'image, les mots-clés n'entrent **pas** dans le `.nbd2` : ils appartiennent à la
présentation de galerie. Modifier les mots-clés d'un modèle distribué ne touche pas son fichier ;
la modification vit dans la galerie personnelle.

### 9.2 Deux galeries distinctes

| | galerie distribuée | galerie personnelle |
|---|---|---|
| emplacement | `Gallery/gallery.json` + modèles, livrés avec le logiciel | `galerie/` du dossier de travail (disque) **ou** IndexedDB du navigateur |
| contenu | les modèles exposés par l'équipe (Autopulse 2, Game of Life using Modifiers) | les modèles que l'utilisateur ajoute |
| visibilité | tous les visiteurs, identique | ce poste (dossier choisi) ou ce navigateur |
| écriture | jamais modifiée par l'application | immédiate, à chaque ajout ou suppression |

Le dossier `Gallery/` est à la racine du projet et **recopié dans `webroot/Gallery/`
par `syncJs`** à chaque build : il doit rester hors du webroot, qui est effacé à
chaque compilation. Il est distribué avec le logiciel.

Un modèle ajouté par un utilisateur n'est donc **ni** publié, **ni** distribué,
**ni** visible des autres visiteurs. C'est un choix assumé : sans comptes
utilisateurs, un serveur ne peut pas savoir à qui appartient un modèle.

**Deux emplacements, un seul actif.** La galerie personnelle vit dans
`galerie/` à la racine du **dossier de travail** quand ce dossier est défini et
que sa permission est accordée (`WorkFolderState.DEFINED`) ; sinon elle reste
dans l'IndexedDB du navigateur, comme avant. La fenêtre de la galerie affiche
toujours l'emplacement actif (chemin du dossier, ou « navigateur ») : il n'y a
pas de bascule silencieuse.

**Format sur le disque.** `galerie/galerie.json` ne contient que des
métadonnées — `id`, `title`, `description`, `image` (nom du fichier image),
`date` — et chaque image est un fichier JPEG séparé du même dossier, nommé
`image-<id>.jpg` (id nettoyé : `/ \ : * ? " < > |` remplacés, longueur bornée).
Le JSON a **le format de l'export** (version 1, clé `models`, plus `exportedAt`),
donc un dossier `galerie/` est directement réutilisable et importable, et jamais
une image en base64 n'y est écrite.

**Écriture.** `galerie.json` est relu juste avant chaque écriture puis fusionné
par id (`mergeById`) : le dernier écrivain gagne pour une entrée, les entrées
absentes du fichier — écrites par un autre onglet — sont conservées. Une
suppression confirmée retire l'entrée des deux côtés et ne supprime **que** le
fichier image référencé par cette entrée. Si `galerie.json` est illisible, il
n'est jamais écrasé : il est copié sous `galerie.bak-AAAAMMJJ-HHMMSS.json`, un
fichier neuf est écrit, et la galerie le signale.

**Premier usage.** Si la galerie du disque est vide ou absente et que celle du
navigateur contient des entrées, elles y sont copiées une fois, avec un message.
IndexedDB n'est **jamais vidé** : c'est le repli si le dossier est oublié ou sa
permission perdue ; il est aussi tenu à jour après chaque écriture sur le disque.

Conséquence pratique : vider les données du navigateur n'efface plus la galerie
quand elle vit sur le disque. Sans dossier de travail, elle disparaît avec les
données du navigateur — d'où les deux boutons **« Exporter ma galerie »** et
**« Importer ma galerie »** : le fichier `ma-galerie.json` exporté est autonome
(il contient les textes des modèles) et la copie du dossier `galerie/` suffit sur
le disque. La galerie distribuée n'est pas concernée : elle fait partie du
déploiement.

### 9.3 Cas d'usage

**Modélisateur, en local.** Il construit un modèle, l'essaie, puis l'expose dans sa
galerie personnelle. Si un dossier de travail est choisi, la galerie est écrite dans
`galerie/` de ce dossier : il la retrouve en copiant le dossier sur un autre poste,
ou en important `ma-galerie.json`. Pour proposer un modèle à la distribution, il
dépose le `.nbd2` et une image dans `Gallery/`, puis ajoute une entrée dans
`Gallery/gallery.json` — opération d'équipe, versionnée avec le projet.

**Enseignant, en salle.** Les étudiants se connectent à l'application déployée. Ils
partent de la galerie distribuée, qui donne des exemples immédiatement ouvrables,
puis construisent les leurs. Chaque poste garde ses ajouts — dans le dossier de
travail quand ils en choisissent un (salle de TP avec un dossier partagé, par
exemple), sinon dans le navigateur ; rien n'est centralisé, et l'enseignant n'a pas à
administrer de comptes.

**Visiteur d'une instance publique.** Il consulte les modèles exposés, en ouvre un,
l'explore, éventuellement l'édite pour lui-même. Sans dossier de travail, ses ajouts
ne quittent pas son navigateur ; la ligne d'emplacement de la galerie le lui rappelle.

### 9.4 Déploiement

**Développement local** (le seul cas où un dossier local est disponible) :

```bash
./gradlew :web:jsBrowserProductionWebpack :web:syncJs
python3 serve.py                      # http://localhost:8081
```

`serve.py` sert `web/webroot` et ajoute trois routes (`GET /api/gallery`,
`POST /api/gallery`, `POST /api/model`) qui écrivent dans `Gallery/local-gallery.json`
et `Gallery/local/`. C'est un outil de développement : l'application fonctionne sans
lui, et ne doit pas en dépendre.

```bash
python3 -m http.server 8081 --directory web/webroot   # sans en-têtes de cache : recharger avec Ctrl+Shift+R après un build
```

**Serveur partagé** (cas d'usage général, par exemple l'instance de Brest) : le
dossier `web/webroot` est publié par n'importe quel serveur web statique (nginx,
Apache, un hébergement de fichiers). Il faut y inclure `webroot/Gallery/`, donc le
contenu de `Gallery/` au moment du build. Côté client :

- aucun dossier local, aucune écriture côté serveur ;
- galerie distribuée en lecture seule, identique pour tous ;
- galerie personnelle dans le navigateur de chaque visiteur — ou dans le dossier de
  travail que le visiteur choisit, si son navigateur offre le File System Access
  (Chrome, Edge, sur HTTPS ou `localhost`) — sauvegardable par export et par copie
  du dossier `galerie/`.

Ce que l'instance doit fournir : le bundle `web.js`, `css/`, `font/`, `index.html`,
`help.html`, `favicon.ico` et `Gallery/`. Aucun service particulier, aucune base de
données, aucun compte utilisateur. En option, un fichier `nisma.json` posé à côté de
`version.json` (`{"url": "https://nisma.example/"}`) active le bouton **NISMA editor** et la
session liée (§4.19) ; sans fichier ou avec une URL vide, le bouton reste masqué. L'instance
NISMA doit alors autoriser l'origine de NetBioDyn (variable `NISMA_ALLOWED_RETURN_ORIGINS` ou
configuration `Nisma:AllowedReturnOrigins`).

**Trois points à vérifier avant la mise en service** (ils ne se voient qu'en
production) :

- **racine du domaine obligatoire** : `index.html` référence ses ressources par des
  chemins absolus (`/css/centyllion.css`, `/js/centyllion/centyllion.js`). Servir
  l'application dans un sous-répertoire (`/netbiodyn/`) ne fonctionne pas : il faut
  un sous-domaine dédié, ou adapter les chemins.
- **polices d'icônes externes** : FontAwesome est chargé depuis
  `use.fontawesome.com`. Sur un réseau filtré, les icônes manquent sans qu'aucune
  erreur ne s'affiche ; autoriser ce domaine, ou héberger FontAwesome localement.
- **cache du bundle** : `centyllion.js` porte un nom fixe, sans empreinte de
  version. Sans en-tête `Cache-Control: no-cache` sur les `.js` et `index.html`,
  les visiteurs continuent d'exécuter l'ancienne version après une mise à jour.

**Limites à annoncer aux utilisateurs d'une instance partagée.** Sans dossier de
travail, la galerie personnelle est liée au navigateur et au poste : elle ne suit pas
d'une machine à l'autre et disparaît si les données du navigateur sont effacées. Avec
un dossier de travail, elle suit le dossier (copie sur un autre poste), mais reste
invisible des autres visiteurs de l'instance. Dans les deux cas, l'emplacement est
affiché dans la galerie, et l'export (`ma-galerie.json`) ou la copie du dossier
`galerie/` est la réponse au transfert.

### 9.5 Ce que la galerie n'est pas

Ce n'est pas une publication : ajouter un modèle ne le rend pas visible des autres.
Ce n'est pas un dépôt partagé : il n'y a ni compte, ni modération, ni synchronisation
entre postes. C'est un écrin personnel, adossé à une sélection distribuée.

## 10. Synchronisation Git sur un réseau instable

Certains points d'accès, en particulier le partage de connexion depuis un téléphone,
laissent la **négociation d'objets** se bloquer : `git fetch` reste suspendu au lieu
d'échouer ou d'aboutir. Git accepte alors un algorithme plus simple, qui ne demande pas
au serveur de répondre à la liste des objets déjà possédés :

```bash
git -c fetch.negotiationAlgorithm=skipping fetch
```

Pour rendre le réglage permanent, le poser **par dépôt** — il vit dans `.git/config`,
n'est donc ni versionné ni partagé, et ne concerne que la copie locale :

```bash
cd Endless_Bloom            && git config fetch.negotiationAlgorithm skipping
cd ../NetBioDyn_Forever     && git config fetch.negotiationAlgorithm skipping
```

Vérification, dans chaque dépôt :

```bash
git config --get fetch.negotiationAlgorithm     # doit répondre : skipping
```

Le script `Centyllion/sync_from_chouette.sh` passe l'option **explicitement** sur son
`git fetch`, donc il fonctionne même sur une machine où le réglage local n'a pas été
posé. Un `git fetch` tapé à la main en bénéficie en revanche seulement si la clé est
configurée.

### 4.12 Géométries (frontières intérieures)

Chaque ligne de la section **Géométries** porte un témoin radio On/Off (même rôle que la case
*Active* de l'éditeur) et s'écrit `Nom (G,id)` ; l'éditeur est découpé en **Informations** (avec
l'aide), **Masque** et **Conditions aux limites**, séparés par une ligne bleue.

Un élément de modèle **Géométrie** (section « Géométries », visible en modes avancé et expert) est fait d'un
**masque** de cases (`MeasureShape` réutilisé, Add/Sub, ordre ; rectangle et cercle pleins ou vides,
interrupteur `Fill`, vide par défaut — un Sub perce un trou) et d'une **seule table de cibles**
valable pour tout ce masque : agents par type (ouvert/fermé) et champs par champ (N/T/D + valeur) ;
chaque cible peut porter un **prédicat** facultatif (formule booléenne, lue sur la case de l'agent
`get("masse") < 20 && get("age") > 10`, ou de la case-frontière pour un champ `field(1) > 0.66` ;
lignes graphiques en modes débutant et avancé, formule en mode expert) : prédicat vrai = l'état de la ligne,
faux = l'état opposé (Ouvert/Fermé pour un agent, N/T pour un champ) ; par défaut imperméable des
deux côtés. Les cibles se réordonnent (monter/descendre) : pour un agent, la dernière ligne dont le
type correspond décide — une seule ligne « Fermé, `get("masse") >= 16` » laisse passer les autres. Pour des conditions différentes selon l'endroit, on pose
plusieurs géométries : la plus basse dans l'explorateur l'emporte là où elles se recouvrent. Une frontière fermée
bloque tout déplacement d'un agent de son type, à l'entrée comme à la sortie : un agent déjà posé
dessus reste immobile (il n'est pas retiré) ; un type ouvert la traverse. Côté champs : flux coupé
(N), traversant (T) ou valeur imposée (D).
`Set(G, id, ON|OFF)`, `IsActive(G, id)`, `SetBoundary(G, id, champ, Mode[, valeur])` dans les
modificateurs ; superposition par la liste « Géométrie » (entrée All : toutes les géométries actives) ; clé `geometries`. Voir `GEOMETRY.md`.

### 4.13 Exports de données personnalisés

Un **objet Export** décrit un dataframe (une ligne par pas, colonnes typées) et son CSV. Section
**Exports** sous le cadre bleu des courbes, visible en modes **Avancé** et **Expert** (masquée en
Débutant) ; ligne `Nom (X,id)`, témoin radio d'activité, résumé (colonnes, séparateur, fichier),
bouton d'écriture CSV, duplication, suppression ; éditeur dans l'onglet **Modèle**.

- **Éditeur** : blocs **Informations** (nom, id, aide, description, Active, nom de fichier sans
  espace — même règle que les colonnes, `.csv` ajouté si absent —, séparateur de colonnes parmi
  `,` `;` tabulation `|` `/` avec tabulation par défaut, marque décimale `.` par défaut ou `,`),
  **Construction des colonnes** (prédicat global + colonnes) et **Aperçu** (noms des colonnes +
  premières lignes collectées ou exemples par type).
- **Prédicat global d'ajout de ligne** : vide = chaque pas ; en **Avancé** lignes graphiques en
  conjonction (pas, nombre d'agents d'un type, total des agents, propriété de mesure), en **Expert**
  formule booléenne libre (évaluée en fin de pas hors case, `rand()` autorisé).
- **Colonnes** : nom obligatoire `[A-Za-z_][A-Za-z0-9_.-]*`, type unique (Number, Boolean,
  String), source parmi une liste intelligente : **Formula** en première entrée (saisie libre :
  opérations, `measure(...)`, `count(id)` / `count({ids})` (grille entière), `count(-1)` (tous les agents),
  `count(-2)` (cases vides), `count(id,x,y)` / `count({ids},x,y)` (voisins), `field`, `agent`, `ageAt`, `rand`,
  tests d'état ; `get`/`age(n)` refusés), `step`, `agent_count`,
  `total_agents`, `agent_position_x`/`_y` (position moyenne), `agent_property` (somme/moyenne/
  min/max d'une propriété d'agent, âge compris), `measure` (dernière valeur échantillonnée,
  cadence respectée), `field` (agrégat sur la grille). Ordre modifiable (monter/descendre).
- **Runtime** : échantillonnage en fin de pas **après les mesures** (une colonne `measure` lit
  l'échantillon du pas courant), historique par export en mémoire, vidé et activation restaurée
  au rewind. Méta-actions **`Set(X, id, ON|OFF)`**, **`IsActive(X, id)`**, **`WriteExport(id)`** ;
  `ActivationTarget.X` = 5 en NF (6 en EB). Le CSV commence par la colonne implicite `step`,
  respecte l'ordre, le séparateur, la marque décimale et les types (`TRUE`/`FALSE`, chaînes
  échappées), et est écrit dans `exports/<fichier>` du dossier de travail (écrasé s'il existe)
  ou téléchargé.
- **Fichier** : clé facultative `exports` (absente si vide) ; champs par défaut omis. Anciens
  fichiers inchangés. Codes et règles de nommage testés par `ExportTest` (14 tests) ;
  `ActivationTargetsTest` étendu.
- **Documentation** : aide contextuelle de l'éditeur, aide des modificateurs (`Set(X)`,
  `IsActive(X)`, `WriteExport`), `help.html` §13, `README` §4.0/§4.13.

`ActivationTargetsTest` couvre `Set(X, id, ON|OFF)` et ses codes.

### 4.14 Tutoriels interactifs et galerie

Tous les tutoriels demandent maintenant **au moins une action réelle par étape** : ils n'ont
plus de parcours passif à boutons Suivant/Skip. Chaque étape avance seulement lorsque la
sélection, le presse-papiers, l'ancre, un interrupteur, une écriture de formule, un ajout de
forme ou de propriété, un ciblage ou un lancement a réellement changé le modèle.

- **Getting started** : ouvrir l'onglet Simulation, dessiner un agent, annuler (Undo)/rétablir
  (Redo), avancer d'un pas, rembobiner, ouvrir l'agent dans l'explorateur, lancer la simulation,
  vider la grille.
- **Cut, rotate, paste** : sélection au Shift+glisser, copier/couper, ancrer, relâcher, tourner,
  symétriser, coller, activer Torique ? et Écraser ?, effacer la sélection.
- **Load a stencil** : ouvrir la fenêtre Stencil, y copier le motif (bouton dédié), valider,
  ancrer, coller, activer Écraser ? puis Torique ?, lancer.
- **Measures and geometries** (nouveau, d'après `MASS_geom2.nbd2`) : créer un capteur, ouvrir
  « Mesure masses », ajouter une forme, ajouter une propriété de mesure, ouvrir
  « Géométrie_Cell », ajouter une forme, ouvrir « Géométrie_Mb » (prédicat de masse), ajouter
  une cible, ouvrir puis lancer la simulation.
- **ODE : Goldbeter rhythms in moving cells** : écrire les trois taux du modèle mitotique minimal
  de Goldbeter (1991) — `cyclin`, `cdk`, `protease` —, ouvrir l'agent `Cell` et lui donner une
  vitesse de déplacement 1, regarder le comportement `Collision`, dessiner vingt cellules à la
  bombe de spray, puis lancer. Chaque cellule a le même rythme mais une condition initiale
  différente calculée depuis sa position (`x`, `y`) par le comportement `Initialisation` ; quand
  deux cellules se touchent, `Collision` échange 15 % de leurs trois valeurs. Quand `cdk` dépasse
  0.5 et qu'une case voisine est libre, `Division` crée une fille, partage la cycline en deux et
  remet `cdk` et `protease` à 0.01 dans les deux cellules.
- **PDE : Turing patterns from random noise** : écrire les deux équations EDP de U et V
  (Schnakenberg avec `laplacian`), saisir les deux conditions initiales aléatoires
  `0.2 + 0.1 * rand()` et `0.18 + 0.1 * rand()` sur toute la grille, puis lancer ; le bruit
  aléatoire partout remplace un motif régulier.
- **Champ equations: a moving gradient** : écrire le taux d'un système de nature Champ
  (`0.5 + 0.5 * sin(0.2 * x + 0.1 * step) - current`), lancer et observer le gradient animé
  pendant que diffusion et demi-vie du champ restent actives.
- **Draw agent frames and fields** (à partir d'une fenêtre vide) : créer un type d'agent, le
  premier champ et sa demi-vie 0, rendre l'agent imperméable, tracer un cadre carré puis un cadre
  circulaire, sélectionner le premier champ, passer en mode Champ, exclure tous les agents,
  remplir les deux cadres au pot, créer un second champ, sélectionner les deux champs avec
  Ctrl/Cmd + clic, tracer une ligne avec les deux champs puis lancer pour voir le champ retenu
  par les cadres imperméables.
- Les autres tutoriels (bactéries, champ, formules, actions, modificateurs, propriétés)
  conservaient déjà une validation réelle à chaque étape.

La galerie distribuée (`Gallery/gallery.json`) contient désormais **MASS_geom2.nbd2** (« Mass —
mesures et géométries »), **nematics.netbiodyn** (« Nematics »), **EDO_Cycline.nbd2** (« EDO —
Cycle de la cycline », vignette `cycline.png`, propriété `cyclin` affichée par défaut),
**Turing_spots_random.nbd2** (« Turing (spots stationnaires) », vignette `turing_spots.png`,
champs U et V initialisés aléatoirement sur toute la grille, mode Rendu Inferno par défaut ; le
modèle est aussi dans `NetBioDyn_Models/Projects/Turing_spots_random/Turing_spots_random.nbd2`), **TuringMachine.nbd2** (« Machine de Turing », vignette `turing_machine.png`,
propriété `valeur` affichée par défaut avec « Afficher les autres agents ») et **Lenia_solver.nbd2**
(« Lenia — vie artificielle continue », vignette `lenia.png`, mode Rendu Viridis par défaut),
avec leurs mots-clés.

### 4.15 Loupe de la fenêtre de grille (taille de la zone de tracé)

Deux boutons loupe, dans la barre d'affichage à côté de « Recadrer la vue » et « Plein écran »,
règlent la **taille de la fenêtre de la grille** sans toucher au zoom molette :

- **loupe -** (`search-minus`) réduit la fenêtre de la grille par pas de 1,2 (facteur minimal
  0,2 de la taille maximale) ; un **clic droit** sur l'une des deux loupes dézoome aussi ;
- **loupe +** (`search-plus`) l'agrandit jusqu'à la largeur/hauteur maximale disponible.

Le zoom molette reste interne au canevas : la fenêtre peut être réduite de 650 à 300 px de large
(en gardant le rapport largeur/hauteur de la grille) tout en montrant **exactement les mêmes
cases**, qui apparaissent simplement plus petites ; les cadres Édition et Journal remontent
d'autant. En agrandissant, la zone reprend sa taille maximale et le contenu redescend. Le
décalage de panoramique et l'échelle des cases suivent la fenêtre afin que la région visible ne
bouge pas. Aide : infobulles des deux boutons ; `help.html` §15.

### 4.16 Déplacement et demi-vie : comportements explicites engendrés par les proxies

Les préfixes sont localisés : `[From …]` en anglais, `[De …]` en français ; les anciens
fichiers `[From proxy …]` sont migrés au chargement dans la langue active.

Un agent qui définit une **demi-vie** non nulle ou une **vitesse** de déplacement non nulle
engendre immédiatement deux comportements ordinaires dans la liste des comportements :

- **« [De NomAgent (A,id)] Déplacement »** : permutation de l'agent central avec une case vide voisine,
  probabilité égale à la vitesse, directions égales aux directions autorisées et mêmes influences
  de champs. Le produit principal est vide (`mainProductId = -1`), la ligne de réaction va d'une
  case vide vers l'agent (`reactiveId = -1`, `productId = id de l'agent`).
- **« [De NomAgent (A,id)] Demi-vie »** : mort de l'agent (`mainProductId = -1`) à la probabilité par pas
  `1 - 2^(-1/demi-vie)`, sans ligne de réaction.

Ces comportements partagent donc la sélection probabiliste avec les autres comportements de
l'agent (un seul comportement s'applique par case et par pas) au lieu d'une mort ou d'un
déplacement séparés. Ils sont liés au proxy par le champ JSON `grainProxy`
(`{"agentId": 0, "kind": "movement" | "half_life"}`, omis pour un comportement ordinaire, les
anciens fichiers restent inchangés et `migrated()` crée les comportements manquants).

- Modifier la demi-vie, la vitesse, les directions, les influences de champs ou le nom de l'agent
  met à jour son comportement engendré ; modifier la probabilité, les directions ou les influences
  dans l'éditeur de comportement met à jour le proxy de l'agent.
- Mettre la demi-vie ou la vitesse à 0, ou supprimer le comportement dans la liste, retire le
  comportement ; supprimer le comportement remet le proxy correspondant à zéro.
- Mettre la probabilité d'un comportement engendré à 0 le laisse dans la liste tant que son
  éditeur est ouvert ; il est supprimé à sa fermeture (passage à un autre objet ou sortie de
  l'onglet Modèle). La copie d'un comportement engendré est un comportement ordinaire non lié.
- Un comportement engendré est instancié dans le **premier bloc d'exécution** (`executionBlocks[0]`)
  lorsque le modèle en porte, et y est mis à jour ou retiré avec le proxy.
- Le nom d'un comportement engendré s'affiche `[De NomAgent (A,id)] Déplacement` ou
  `[De NomAgent (A,id)] Demi-vie` (suivi de `(B,id)` dans l'explorateur) ; quand le lien
  est coupé (édition hors proxy ou duplication), le préfixe est retiré et il reste `Déplacement` ou
  `Demi-vie`.
- Protéger les comportements de base : modifier dans l'éditeur de comportement un champ hors des
  paramètres du proxy (prédicat, formule, action, réaction/produit, propriété, parois) ouvre un
  avertissement ; **Annuler** rétablit l'éditeur, **Continuer** coupe le lien (`grainProxy = null`),
  remet la demi-vie ou la vitesse de l'agent à 0 et conserve le comportement comme comportement
  ordinaire.
- Le moteur n'ajoute plus le déplacement ou la mort implicites quand le comportement explicite
  existe ; un modèle construit sans migration garde l'ancien repli. Les modèles de référence qui
  portent une demi-vie changent de trajectoire (décision de conception, voir
  `ReactionTrajectoryTest`).

Aide : bouton Aide de l'éditeur d'agent ; `help.html` §16.

### 4.16.1 Domaine, contrainte de signe et système engendré des champs

- Chaque `Field` porte `range` (`UNIT` `[0, 1]`, `SYMMETRIC` `[-1, 1]`, `FREE` sans borne) et
  `sign` (`NONE`, `>= 0`, `> 0`, `<= 0`, `< 0`), absents des fichiers historiques = `UNIT`/`NONE`.
  La projection est centralisée dans `fieldBounds.kt` (`Field.project`) et s'applique à toutes
  les écritures : diffusion, demi-vie, systèmes d'équations, conditions initiales, peinture,
  actions, parois Dirichlet.
- Le symbole `∞` de l'éditeur de champ correspond à `halfLife = 0` (demi-vie infinie).
- L'épsilon des inégalités strictes (`> 0`, `< 0`) est réglable dans **Paramètres > Modèle**
  (`SimulationSettings.fieldEpsilon`, défaut `1e-15`).
- En mode d'affichage normal, un champ `SYMMETRIC`/`FREE` utilise un alpha proportionnel à
  `|v|` normalisé par la valeur absolue maximale courante ; le mode Rendu (Viridis par défaut)
  reste inchangé.
- Pour un champ standard (4 directions, parois toriques, sans production, perméabilité
  particulière, formule, géométrie ni autre système), modifier **Diffusion** ou **Demi-vie**
  crée ou met à jour un unique système `field` lié par `fieldProxy: {fieldId}` ; son équation
  reproduit exactement l'ancien schéma `decay * (speed/4) * laplacien - (1 - decay) * champ`
  (`decay = 2^(-1/demi-vie)`) avec `dt = 1`, `substeps = 1`. Son nom est
  `[De Nom (F,id)] Diffusion et demi-vie` / `[From Nom (F,id)] Diffusion and half-life`.
  Supprimer le système remet diffusion et demi-vie à zéro ; l'éditer le détache ; créer un
  système utilisateur sur le champ détache le proxy. Les champs non standard gardent la
  diffusion/demi-vie intégrées historiques. Aucune migration silencieuse des anciens modèles.

### 4.17 Signaler un bug

> Les boutons **Signaler un bug** et **Admin** sont désactivés et retirés de la barre supérieure
> pour l'instant ; le signalement sera centralisé sur le forum La Forge Edu.

Le bouton **Signaler un bug** de la barre supérieure ouvre une fenêtre de signalement : description
obligatoire, étapes de reproduction et contact facultatif, plus les informations techniques
(distribution, version `version.json`, nom et taille de grille du modèle, URL, navigateur, langue,
fenêtre). Le modèle courant peut être joint (`Inclure le modèle courant`, jusqu'à 250 000
caractères ; au-delà, le contrôle est désactivé et le modèle n'est pas envoyé). La fenêtre ne
propose que **Envoyer** et **Annuler**.

Le service de signalement peut être **séparé du site NetBioDyn**. Un fichier
`webroot/bugreport.json` (modèle : `bugreport.json.example`) donne les URLs publiques du service
et de sa console :

```json
{
  "reportUrl": "https://virtulab.univ-brest.fr/<dossier>/report.php",
  "adminUrl": "https://virtulab.univ-brest.fr/<dossier>/admin.php"
}
```

Le bouton **Signaler un bug** envoie un `POST` JSON à `reportUrl` (CORS allowlisté côté serveur
sur l'origine exacte de NetBioDyn) ; le bouton **Admin** ouvre `adminUrl` dans un nouvel onglet
(console réservée aux concepteurs : identifiant, mot de passe puis code à 6 chiffres envoyé par
e-mail). `bugreport.json` doit fournir deux URLs absolues `http(s)://…` ; avant d'ouvrir la
fenêtre ou la console, le client interroge `GET reportUrl?health=1` (sonde PHP : config avec
administrateur et stockage inscriptible, CORS autorisé). Si le fichier manque, est incomplet ou
si la sonde échoue, une fenêtre « Cette fonctionnalité n'est pas encore active » s'affiche ;
il n'y a plus de repli relatif, même avec `serve.py`. Pour tester le backend PHP local, créer un
`bugreport.json` temporaire avec `http://localhost:8081/report.php` et
`http://localhost:8081/admin.php` (`serve.py` écrit les e-mails dans
`web/.bugreport-local/mail.log`). Le déploiement recommandé est NetBioDyn statique sur La Forge
Éducation et le service PHP + la console sur VirtuLab (`INSTALL.md` §6.1 ; exploitation :
`Centyllion/ReadmeAdmin.md`). Une mise à jour n'écrase pas `bugreport.json` ni `nisma.json` :
`sync_from_chouette.sh` les préserve, les archives de release et les exemples `rsync --delete`
de `INSTALL.md` les excluent.

### 4.18 Variables globales, matrices et calcul matriciel

L'onglet **Variables**, placé entre **Modèle** et **Paramètres** (masqué en mode Débutant), déclare des variables globales
typées du modèle : nom, type et valeur initiale. Les types disponibles sont `uint`, `int`,
`bool`, `double`, `positiveDouble`, `string`, `vector2`, `vector3`, `matrix2` et `matrix3`.
Vecteurs et matrices acceptent deux écritures équivalentes :

- vecteurs : `[a, b]` / `(a, b)` et `[a, b, c]` / `(a, b, c)` (`vec2(...)` et `vec3(...)` restent
  acceptés) ;
- matrices : `[[a, b], [c, d]]` ou `((a, b), (c, d))` pour une 2×2 ;
  `[[a, b, c], [d, e, f], [g, h, i]]` ou `((a, b, c), (d, e, f), (g, h, i))` pour une 3×3.

Une variable se lit dans toutes les formules — prédicats de comportement, conditions de
modificateur, formules de champ, prédicats de géométrie et expressions d'export — avec
`get(P, "nom")` (les guillemets sont facultatifs pour un nom simple : `get(P, nom)`). Elle s'écrit
avec `set(P, "nom", valeur)` dans les actions d'un comportement et les méta-actions d'un
modificateur. La valeur initiale est celle de l'onglet ; `set` modifie l'état de la simulation en
cours et un rembobinage (`Rewind`/`Restart`) rétablit la valeur initiale. Le nom, le type et la
valeur sont vérifiés par le diagnostic du modèle.

Les matrices sont aussi des types de propriété d'agent (`matrix2<double>`, `matrix3<double>`),
avec les mêmes écritures pour la valeur par défaut. Le langage des formules fournit :

- `m + n`, `m - n` (mêmes dimensions), `m * n` (produit matriciel), `m * v` (produit matrice×vecteur),
  `v * m` (vecteur ligne×matrice), `3 * m`, `m * 3` et `m / 3` (scalaire) ; `-m` ;
- `transpose(m)`, `det(m)` et `inverse(m)` ;
- `abs(m)` rend le déterminant d'une matrice carrée.

La documentation de l'aide (`help.html` §18) et l'aide contextuelle de l'onglet Variables décrivent
ces formes et donnent les exemples.


### 4.19 Éditeur NISMA (session liée)

Quand `webroot/nisma.json` contient l'URL de l'éditeur NISMA (`{"url": "https://..."}`), le bouton
**NISMA editor** ouvre l'éditeur en modes **Avancé** et **Expert** (pas en Débutant, comme les
champs et les systèmes d'équations). En Avancé/Expert, le bouton reste visible même si le fichier
est absent ou invalide : son clic affiche alors « Cette fonctionnalité n'est pas encore active ». Le fichier livré contient `{"url": "http://localhost:5080/"}` ; le remplacer
par l'URL de l'instance (service ou export statique). Procédure complète d'installation, de build,
de configuration et de déploiement : `INSTALL.md` à la racine du dépôt. Le clic ouvre NISMA dans un onglet lié, sans authentification : un nonce par
onglet (`sessionStorage`), l'origine de NetBioDyn et son URL de retour passent en paramètres, et la
source `.ni` du modèle (si elle existe) voyage dans le fragment (`#source=`, jamais envoyée au
serveur). Une session liée travaille sur son propre brouillon `localStorage`.

NISMA renvoie le modèle compilé (`{type:'nisma:model', version, session, nbd2, source, summary, notes}`)
par `postMessage` vers la fenêtre qui l'a ouvert, puis ferme l'onglet NISMA pour revenir à
NetBioDyn ; le bouton est libellé **Envoyer et revenir à NetBioDyn Forever** et le bouton
**Charger…** (`Ctrl+O`) de NISMA lit un script `.ni` local. NetBioDyn contrôle l'origine, la fenêtre source,
le type, la version, le nonce et les tailles avant de décoder. Si l'ouvrant a disparu, NISMA passe
par un jeton à usage unique (`POST /api/handoff`, puis `GET /api/handoff/<id>` avec CORS limité à
l'origine autorisée, TTL 10 min, sans cookie ; disponible seulement quand NISMA tourne en service)
et ouvre NetBioDyn avec
`from=nisma&handoff=…&nisma=…&session=…`. Avec un NISMA **statique** (pas de serveur), deux replis
sans backend sont acceptés au chargement : clé `localStorage` `nisma.handoff.<session>`
(paramètre `handoff=local`, même origine uniquement) et fragment
`#nisma-handoff=<base64url(JSON {ok, nbd2, source, session})>` (autre origine, validé par
`acceptsHandoffResponse`, fragment effacé ensuite). `nisma.json`, `version.json`,
`bugreport.json`, `css/…` et `js/…` sont lus en chemins relatifs : le site peut être hébergé sous
un sous-chemin (La Forge Éducation).

À la réception, le modèle est décodé, diagnostiqué (les avertissements n'empêchent pas la réception),
puis installé après confirmation s'il existe déjà un modèle non vide. Il est alors **verrouillé** :
bandeau « Linked session… » avec **Back to the NISMA editor** et **Edit in NetBioDyn** ; tant que le modèle n'est pas déverrouillé,
les modes **Dessin** et **Édition** affichent un message invitant à repasser par **Edit in
NetBioDyn** dans le bandeau ; Nouveau,
Galerie et Import masqués ; information du modèle, taille de grille, réglages de simulation,
variables et sélecteur de niveau désactivés ; éditeurs d'agents, de comportements, etc. en lecture
seule ; barre d'édition de la grille masquée et dessin neutralisé ; Annuler/Rétablir désactivés. La
simulation peut toujours tourner et **Save As** reste disponible.

**Edit in NetBioDyn** demande confirmation, lève le verrou et conserve la source dans le modèle.
Toute modification ultérieure du modèle ou de la simulation marque la source comme périmée
(`nismaOutdated`) ; le prochain clic sur NISMA editor avertit (« NISMA source outdated ») et un
retour compilé remplacera le modèle courant après confirmation. La source `.ni` et l'indicateur sont
sérialisés dans le `.nbd2` (`nismaSource`, `nismaOutdated`) ; absents des fichiers qui n'en ont pas.

Côté NISMA, les origines autorisées se déclarent dans `Nisma:AllowedReturnOrigins` (tableau de
configuration) ou par la variable d'environnement `NISMA_ALLOWED_RETURN_ORIGINS` (liste séparée par
des virgules) ; une origine absente est refusée en `POST /api/handoff` et en `GET /api/handoff/<id>`.
Voir `INTEGRATION_NISMA.md` §11, `NISMA_Ide/README.md` et l'aide (`help.html` §19). Si NISMA est
déployé en **export statique** (sans serveur, `publish_static.sh`), l'URL est la même et la session
liée fonctionne par `postMessage` seulement (le jeton `/api/handoff` n'existe pas).


### 4.20 Systèmes d'équations (EDO, EDP, Noyau, Champ)

La section **Systèmes d'équations** de l'explorateur (modes **Avancé** et **Expert** ; masquée en
Débutant) édite les `equationSystems` du modèle. Chaque ligne porte un témoin radio d'activité, le
nom et l'identifiant, un résumé (nature et nombre d'équations, ou noyau et préréglage), la
duplication et la suppression ; le bouton **+** crée un système par `EntityModel.newEquationSystem`.
Les modifications passent par `ModelAndSimulation.addEquationSystem`,
`updateEquationSystem` et `dropEquationSystem` : le modèle est marqué modifié et persisté comme
pour les autres éléments.

L'éditeur d'un système présente : **nom**, **description**, **Active**, **nature** (EDO, EDP,
Noyau, Champ), la méthode affichée (**Euler explicite**, seule disponible), le pas **dt** (nombre
fini strictement positif) et les **sous-pas** (1 à 100). Le bloc de droite dépend de la nature :

- **EDO** (`kind: ode`) — cible **propriétés d'agent** (choix du type d'agent, cases à cocher des
  propriétés déclarées numériques ; `age` n'est pas proposé) ou **variables globales** (cases des
  variables numériques). Chaque état coché donne une ligne `d(état)/dt = taux` ; cocher ou décocher
  met à jour `target.properties`/`target.variables` et `equations` en conservant les taux déjà
  saisis. Le taux est une formule sur les états et les variables globales écrits par leur nom nu
  (`-v`, `0.1 * y`). Un taux vide est signalé, et chaque taux est validé par
  `validateSystemRate` (même contrôle que le diagnostic), erreur affichée sur la ligne.
- **EDP** (`kind: field`, anciennement nature « Champ ») — cases des champs nommés
  (`target.fields`), une équation `d(champ)/dt = taux` par champ ciblé (`state` = nom du champ).
  Opérateurs spatiaux disponibles : `laplacian(nom)` (laplacien à cinq points), `gradx(nom)` et
  `grady(nom)` (différences centrées, composante normale nulle sur paroi fermée), `chemotaxis(n,
  c, chi, g0)` (`-div(n * chi * grad(c) / sqrt(1 + (|grad c|/g0)^2))` en volumes finis décentrés
  amont, flux nul sur paroi fermée ; `n` et `c` sont deux champs ciblés par des systèmes), et
  `agent(x, y)` (identifiant de l'agent à la case, −1 si vide). Les variables globales numériques
  déclarées dans l'onglet **Variables** se lisent dans les équations et les conditions initiales
  EDP/Champ par leur **nom nu** (`Du * laplacian(U)` avec `Du = 0.5`) ou avec `get(P, Du)` ;
  `x`, `y`, `z`, `step` et `current` gardent leur sens (coordonnées, pas et valeur courante).
  Exemple : `0.2 * laplacian(State) + State * (1 - State)`, ou avec `Du` et `Dv` globaux
  `Du * laplacian(U) + 0.02 - U + 25 * U * U * V`. Un avertissement rappelle qu'un champ piloté par
  une EDP ignore sa diffusion (`speed`) et sa demi-vie intégrées (le diagnostic le signale aussi,
  sans bloquer).
- **Champ** (`kind: formula`) — les mêmes champs ciblés et une équation de taux par champ, mais le
  taux est **ajouté** à l'évolution intégrée du champ (diffusion, production, demi-vie), qui reste
  active ; `laplacian` est réservé à l'EDP. Les variables globales se lisent de même par leur nom
  nu ou `get(P, nom)` dans le taux et les conditions initiales. C'est la nature qui reçoit la formule historique d'un
  champ : la migration automatique la déplace en taux `(formule) - current` avec `dt = 1` pour
  conserver exactement la valeur calculée. Exemple : `Wave` avec diffusion 0.2 et demi-vie 10,
  taux `0.5 + 0.5 * sin(0.2 * x + 0.1 * step) - current`.
- **Fonctions dans les taux et conditions initiales** : les fonctions mathématiques usuelles,
  `rand(...)`, `measure(id, "propriété")`, `agent(x, y)`, `ageAt(x, y)`, `get(P, nom)` et les
  variables globales par nom nu sont toujours disponibles ; `count` unifie le comptage. Autour
  d'une case (EDO agent, EDP, Champ, Noyau), `count(id)`, `count({ids})`, `count(-1)`,
  `count(-2)`, `count(id, x, y)`, `count({ids}, x, y)`, `countEmpty()`, `onAgent(id)`,
  `onAgent({ids})`, `onAgent(id, dx, dy)`, `onAgent({ids}, dx, dy)` et `hasAnyOf/AllOf/Only/Exactly` ;
  dans une EDO sur variables globales, `count(id)`/`count({ids})`/`count(-1)`/`count(-2)`
  comptent dans toute la grille, `count(id, x, y)`/`count({ids}, x, y)`/`field(id, x, y)`/`agent(x, y)`/`ageAt(x, y)`
  lisent des coordonnées absolues. `laplacian`, `gradx`, `grady` et `chemotaxis` sont réservés à
  l'EDP ; `age(n)` (réactifs) et les tests d'état `Is*`/`GetBoundary*` ne sont pas disponibles
  dans un système. L'aide contextuelle de l'éditeur détaille ces listes par nature ; `population`
  et `totalAgents` n'existent plus (les fichiers d'export anciens sont migrés vers `count`).
- **Noyau** (`kind: kernel`) — un champ cible unique, le préréglage **Lenia** (rayon 1..64, cœur
  polynomial/exponentiel/rectangulaire, rang 1..8, pics `beta` en liste de nombres, croissance
  gaussienne/polynomiale/rectangulaire, `mu`, `sigma`) ou **SmoothLife** (rayon intérieur, rayon
  supérieur, `birth1`, `birth2`, `survival1`, `survival2`, `alphaN`, `alphaM`). Pas d'équation.

Pour les natures EDP, Champ et Noyau, l'éditeur ajoute une **condition initiale par champ cible**
(`system.initial`, clé = nom du champ) : expression évaluée case par case au premier pas, avec
`x`, `y` et `step` disponibles, par exemple `x == 20 && y == 20 ? 1 : 0`. Le pas 1 initialise
seulement le champ, sans appliquer la dynamique ; un champ laissé vide reste inchangé. C'est
indispensable pour Lenia/SmoothLife, dont le champ part à sa valeur minimale. Une EDO ne prend pas
de condition initiale (diagnostic). Deux systèmes actifs ne peuvent pas piloter le même état.

L'éditeur du champ n'a plus de ligne Formule : à l'ouverture d'un modèle, `EntityModel.migrated()`
déplace les formules historiques de champ dans des systèmes de nature Champ et vide le champ (un
champ déjà ciblé par une EDP ou un noyau actif perd sa formule ignorée). La formule vide reste
valide pour un champ sans système. L'éditeur du champ remplace la ligne Formule par une note qui
nomme le système pilote.

Le bas de l'éditeur affiche le diagnostic complet du système ; les systèmes sont intégrés en fin
de pas (Euler explicite, `d(état)/dt`, sous-pas `dt`). Aide utilisateur : `help.html` §2.4, avec
exemples (décroissance `-v` avec `dt = 0.5`, réaction-diffusion
`0.2 * laplacian(State) + State * (1 - State)` avec `dt = 0.1`, champ ondulant
`0.5 + 0.5 * sin(0.2 * x + 0.1 * step) - current` avec `dt = 1`).

Les taux d'équations et les conditions de comportement prises en charge sont compilés au
chargement en bytecode numérique (pile `Float`, sans parcours d'arbre ni valeurs boxées) ; une
expression non prise en charge garde le chemin historique. Un taux littéralement nul
(par exemple une carte statique) n'est pas réévalué à chaque case. Pendant la course, la grille
est repeinte au plus à 20 Hz, indépendamment du rythme des pas ; un pas manuel, un arrêt ou une
`Capture()` forcent le rendu.

Modèles de démonstration dans `NetBioDyn_Models/` : `SmoothLife_solver.nbd2` et
`Lenia_solver.nbd2` portent les prototypes `_demo.nbd2` sur un système `kernel` (même dynamique,
champ identique à `3·10⁻⁶` près, environ 20× plus rapide) ; les scripts NISMA correspondants sont
`NetBioDyn_Models/Projects/SmoothLife_solver/smoothlife.ni`, `NetBioDyn_Models/Projects/Lenia_solver/lenia.ni` et `NetBioDyn_Models/Projects/Champ_formule/champ_formule.ni`.
`Dictyostelium_hybrid.nbd2` (NISMA `NetBioDyn_Models/Projects/Dictyostelium_hybrid/dictyostelium_hybrid.ni`) illustre un modèle hybride
à centres pulsatiles, relais et spirales : chaque amibe porte un oscillateur excitable
FitzHugh-Nagumo (`act`, `rep`) avec entrée logarithmique `0.5 * ln(1 + cAMP / 0.02)` et un gain
modulé par une carte développementale statique `devMap` (amas avancé + îlot moins excitable),
sécrète du cAMP par pulses (`act > 0`) dans un champ diffusant qui dégrade (dont une dégradation
membranaire locale), et remonte le gradient par quatre règles de chimiotaxie lentes (`rep <= 0`) ;
aucun champ pacemaker n'est imposé. Détail et références :
`NISMA/docs/dictyostelium-modele-hybride.md`. Sa variante `Dictyostelium_hybrid_v2.nbd2`
(`NetBioDyn_Models/Projects/Dictyostelium_hybrid_v2/dictyostelium_hybrid_v2.ni`) est un zoom 2× du même modèle : grille 100 × 100
avec `dx = 0.5`, fenêtre physique 50 × 50, 1500 amibes (occupation 15 %) pour observer la
migration individuelle ; coefficients EDP et probabilité de chimiotaxie rescaleés en
conséquence (`D = 12`, termes locaux ×4, `p = 0.08`) ; détail dans
`NISMA/docs/dictyostelium-modele-hybride-v2.md`. La version exposée dans la galerie
(`Gallery/Dictyostelium_hybrid_v2.nbd2`, vignette `Dictyostelium_hybrid_v2.jpg`) est la variante
modifiée fournie par l'utilisateur : grille 150 × 150, 3672 amibes, centres `devMap` décalés et
mesure `Mesure` sans forme (avertissement non bloquant). `Dictyostelium_pde.nbd2`
(`NetBioDyn_Models/Projects/Dictyostelium_pde/dictyostelium_pde.ni`) est la référence EDP continue du notebook 14, avec l'opérateur
`chemotaxis`. Exemples magnétiques et mécaniques réalisés sans modification du moteur :
`Ising_domains.nbd2` (Ising zéro température, majorité à huit voisins, deux types de spins),
`XY_spins.nbd2` (spins XY d'angle `angle` par agent, relaxation par EDO sur les huit voisins ;
choisir la propriété d'affichage `angle` pour visualiser les domaines),
`Lattice_gas.nbd2` (gaz dur sur réseau : marche aléatoire avec exclusion, `Move` dans les quatre
directions) et `Membrane_wave.nbd2` (équation d'onde 2D amortie par deux champs scalaires `u` et
`w` encodés autour de 0,5), scripts NISMA `NISMA/scripts/{ising_domains,xy_spins,lattice_gas,membrane_wave}.ni`.
