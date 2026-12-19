# Étude de faisabilité — deux applications séparées : NetBioDyn ↔ NISMA

Branche : `integration_nisma` (NF), étude du 18 décembre 2026, **version 3**. Versions précédentes :
v1 « IDE intégré dans NetBioDyn » (`1ad882c8`), v2 « deux applications séparées » (`1a4d364d`),
conservées dans l'historique. Aucun code de production n'est touché.

## 0. Verdict

**Option recommandée : deux applications séparées qui se parlent, et NISMA déployable en service
comme en statique.**

- **NetBioDyn Forever** reste une application statique Kotlin/JS. Un **bouton NISMA** (pas de
  quatrième mode d'expertise) ouvre l'application NISMA dans un onglet lié, et NISMA renvoie le
  modèle compilé par **`postMessage`** (cas nominal) ou par un **jeton de transfert** lu sur le
  serveur NISMA (repli, mode service uniquement).
- **NISMA a deux déploiements du même code** (même `index.html`, `app.js`, `app.css`) :
  1. **service** — l'application ASP.NET actuelle (`NISMA_Ide`) : compilation par
     `/api/compile` (C# côté serveur), exemples/aide/tutoriels lus sur le disque, et routes
     propres à l'intégration (`/api/session-config`, `/api/handoff`) ;
  2. **statique** — un dossier de fichiers sans serveur : l'IDE actuel, mais la compilation et
     les données (exemples, aide, tutoriels, à propos) sont embarquées ; on travaille **comme
     aujourd'hui** (éditeur, compiler, enregistrer le `.nbd2`), hors ligne, sans compte ni
     NetBioDyn.
- Le **seul** point technique nouveau apporté par le mode statique : faire tourner le
  compilateur C# dans le navigateur. C'est un chantier **isolé dans NISMA** (NetBioDyn n'en
  dépend pas) ; la voie recommandée est la compilation WebAssembly .NET 8 du compilateur existant
  (source unique), avec un POC mesuré à l'étape 1 (§3bis).
- Ce que l'option ne change pas (voir §6) : verrouillage de l'aperçu NetBioDyn reçu, avertissement
  au retour vers NISMA après édition graphique, `GrainModel.nismaSource` + `nismaOutdated`.

« Session liée » veut dire ici : un **nonce** créé par NetBioDyn (par onglet) et transmis à NISMA
au lancement, exigé en retour ; en mode service, un enregistrement court (10 min, usage unique)
sur le serveur pour le repli. Sans compte utilisateur : l'API actuelle de NF
(`api.centyllion.com`) n'a pas d'authentification ; une session authentifiée serait un chantier
distinct.

## 1. Demande et principe

- Dans NetBioDyn, un **bouton NISMA** fait basculer vers l'application NISMA, potentiellement
  déployée à une autre adresse, **dans une session liée** à la session NetBioDyn en cours.
- NISMA peut, en retour, **envoyer vers NetBioDyn un modèle compilé**.
- NISMA peut **aussi tourner en statique** : l'utilisateur choisit de travailler seul dans NISMA
  comme aujourd'hui (écrire le script, compiler, enregistrer le `.nbd2`).
- Règles conservées : après compilation acceptée, la représentation NetBioDyn est présentée
  **verrouillée** ; éditer graphiquement coupe le lien avec la source NISMA, et y revenir **exige
  un avertissement**.

## 2. État des lieux utile à cette option

| Fait | Preuve dans le dépôt |
|---|---|
| NF est une SPA **statique** Kotlin/JS ; bundle 1,80 Mo ; `serve.py` sert des fichiers (plus 3 routes galerie et un proxy PHP) ; aucun backend d'exécution | `web/webroot/`, `serve.py`, `index.kt` |
| NF sauvegarde automatiquement le modèle courant dans `localStorage` (clé `"model"`, 25 ms) et le restaure au chargement | `client/utils.kt` (`saveToStorage`, `loadFromStorage`, `decodeModelAndSimulation`) |
| NF n'a pas d'authentification : `Api(dbUrl = https://api.centyllion.com)` n'expose que recherche et `simulation/{id}` | `client/Api.kt`, `client/index.kt` |
| Un modèle `.nbd2` pèse **1 Ko à 120 Ko** (galerie : 1–120 Ko ; sorties NISMA : 1–105 Ko) ; une source `.ni` : 0,3–3,3 Ko (10 fichiers, 11,2 Ko) | `Gallery/*.nbd2`, `NISMA/scripts/*.ni` |
| NISMA est une application **serveur** ASP.NET `net8.0` (`NISMA_Ide`) avec compilateur C# intégré ; interface vanilla JS/CSS de 46 Ko ; six `fetch('/api/…')` ; aucune session, auth ni CORS | `NISMA_Ide/Program.cs`, `wwwroot/` |
| NISMA a déjà ce qu'il faut pour exporter tout le contenu de l'IDE en statique : `Documentation.cs` + `Markdown.cs` rendent LANGAGE/GUIDE/GLOSSAIRE/tutoriels en HTML, `About.cs` fournit l'identité du build, `/api/examples` lit `scripts/*.ni` | `NISMA_Ide/{Documentation,Markdown,About}.cs`, `NISMA/scripts/` |
| Le compilateur `NISMA_Lang` + `NISMA_Core` n'utilise que `System.Text.Json`, `System.Globalization`, `System.Text` — aucune dépendance NuGet, bon candidat WebAssembly | `NISMA_Lang/*.csproj`, `NISMA_Core/*.csproj` |
| NF accepte des paramètres d'URL (`?mode=`, `?model=`), ouvre un modèle distant par `fetch`, décode un `.nbd2` par `decodeModelAndSimulation(...).migrated()` puis `diagnose(...)` | `page/ShowPage.kt`, `model/validation.kt` |
| Développement local : NF (`serve.py`, 8081) et NISMA service (`NISMA_Ide`, 5080) → origines différentes (le port fait partie de l'origine) ; le scénario croisé se teste sur une machine | `serve.py`, `NISMA_Ide/Program.cs` |
| Outillage WASM : SDK .NET 8.0.427 présent ; `dotnet workload list` : aucun workload ; `wasm-tools` visible dans `dotnet workload search` ; NuGet joignable ici | commandes `dotnet` sur chouette |

Conséquences : la source NISMA (≤ 3,3 Ko) peut passer dans un fragment d'URL, **pas le modèle
compilé** (jusqu'à 120 Ko) ; la liaison de session doit être explicite (nonce + relation d'onglet,
ou jeton serveur) ; en mode statique, l'absence de serveur se traduit par des données embarquées
et un compilateur dans la page, et par l'absence du jeton de transfert (le `postMessage` reste).

## 3. Architecture cible

```
┌──────────────────────────────┐     ① clic « NISMA »              ┌───────────────────────────────┐
│  NetBioDyn Forever           │  window.open(url#source, nonce)    │  NISMA                        │
│  statique (origine NF)       │ ────────────────────────────────► │  — déploiement service (.NET) │
│  modèle courant (localStorage)│                                   │    compile serveur + handoff  │
│  aperçu verrouillé / édition │ ◄──────────────────────────────── │  — ou déploiement statique    │
│  nismaSource, nismaOutdated  │   ② modèle compilé :               │    compile embarquée, fichiers │
│                              │      postMessage à l'ouvrant       │  même index/app.js/app.css    │
│                              │      ou jeton de transfert (service)│                              │
└──────────────────────────────┘                                    └───────────────────────────────┘
```

- **Origines** : NF = `http://127.0.0.1:8081` en dev, le site statique en production ; NISMA =
  `http://127.0.0.1:5080` (service) ou un dossier statique (même origine que NF ou autre) en
  production. NF connaît l'URL NISMA (`nisma.json`, une origine) ; NISMA connaît la liste des
  origines NF autorisées (configuration serveur en mode service, configuration embarquée au
  build en mode statique).
- **Aucune dépendance nouvelle côté NetBioDyn** : Gradle/Kotlin/Node inchangés.
- **Bouton NF masqué** si aucune URL NISMA n'est configurée ; si NISMA est injoignable, le
  navigateur affiche son erreur, le reste de NetBioDyn n'est pas touché.

## 3bis. Les deux déploiements de NISMA

| Aspect | Mode **service** (ASP.NET, aujourd'hui) | Mode **statique** (nouveau) |
|---|---|---|
| Fichiers | `wwwroot` + serveur `NISMA_Ide` | un dossier servi par n'importe quel hébergeur statique |
| Compilation | `POST /api/compile` (compilateur C# côté serveur) | compilateur **dans le navigateur** (WebAssembly du même C#, §3ter) |
| Exemples `.ni` | lus sur le disque (`scripts/*.ni`) | `examples.json` généré au build |
| Aide (LANGAGE/GUIDE/GLOSSAIRE) et tutoriels | rendus par `Documentation.cs` à la demande | HTML/JSON pré-rendus au build (même code C#) |
| À propos | `About.cs` à la demande | `about.json` embarqué |
| Enregistrer sous | File System Access + repli Blob + `localStorage` (déjà en place) | identique |
| Session liée par `postMessage` | oui | oui, si la liste d'origines NF est embarquée au build |
| Jeton `/api/handoff` | oui (service) | **non** : sans autre repli que « Enregistrer sous » puis « Import » dans NF |
| Hors ligne | non (serveur requis) | **oui**, après chargement de la page |
| `localStorage` des brouillons | par origine | par origine (déployé sous l'origine NF, partage le stockage de NF — sans en dépendre) |

Fonctions communes aux deux modes : éditeur, coloration, onglets résumé/`.nbd2`/problèmes/aide,
tutoriels, exemples, compilation avec erreurs ligne à ligne, résumé, « Enregistrer sous »,
brouillon `localStorage`, fenêtre « À propos ».

### Fabrication du mode statique

Un script d'export, à ajouter à `NISMA_Ide` (par exemple `nisma-ide --export-static <dossier>`),
produit un dossier autonome :

1. copie de `wwwroot` (`index.html`, `app.js`, `app.css`) ;
2. `examples.json`, `help.json`, `tutorials.json` (+ HTML par tutoriel), `about.json`, produits
   par le code C# existant (`Documentation.cs`, `Markdown.cs`, `About.cs`) — une seule source
   pour les deux modes ;
3. `nisma-config.json` : `{ "mode": "static", "allowedNfOrigins": ["https://…"] }` ;
4. le compilateur navigateur (bundle WebAssembly, §3ter) et son petit adaptateur JS.

`app.js` utilise une **couche d'adaptation** décidée au démarrage par `nisma-config.json` :
`compile(script)`, `examples()`, `help()`, `tutorials()`, `tutorial(id)`, `about()`,
`handoff(...)`. En mode service, `compile` et les données passent par les routes actuelles (et le
serveur peut injecter les origines autorisées) ; en mode statique, `compile` appelle le
compilateur embarqué et les données sont lues dans les JSON du dossier. Les `fetch('/api/…')`
directs six endroits d'`app.js` passent par cette couche.

## 3ter. Le compilateur dans le navigateur (mode statique seulement)

- **Voie recommandée — WebAssembly .NET 8.** Un petit projet d'exposition autour de
  `NISMA_Lang` et `NISMA_Core` (`[JSExport]` d'une fonction `compile(script) -> JSON` du même
  contrat que `/api/compile`), publié en `-r browser-wasm` avec globalisation invariante,
  donne un dossier `_framework/` statique. Le mode service continue d'appeler son
  `/api/compile` : le bundle WASM n'est embarqué que dans l'export statique. **Source unique**
  (le C# de NISMA), pas de dérive.
  - Outillage : `wasm-tools` **n'est pas installé** (SDK 8.0.427 ; `dotnet workload search`
    le propose ; réseau joignable). Son installation modifie le SDK partagé de chouette : à
    valider ; en CI, c'est une étape de build à documenter. À défaut d'installation, un
    artefact `_framework/` précompilé peut être produit sur une machine outillée et joint à la
    distribution statique (taille de l'ordre de quelques Mo, **à mesurer**).
  - À mesurer à l'étape 1 : taille totale et compressée du bundle, temps de démarrage du
    runtime, temps de compilation d'un script, sortie identique au CLI C# sur les 10
    `scripts/*.ni`. Critères indicatifs Go : sortie identique, bundle ≤ ~5 Mo compressé,
    démarrage ≤ 1 s, build reproductible par un script documenté.
- **Repli si le POC WASM échoue ou si le workload est refusé** : port du compilateur en
  JavaScript/Kotlin dans NISMA (≈4 300 lignes C# à réécrire, deuxième implémentation à
  maintenir, corpus d'or C# contre port à chaque évolution du langage). Viabilité réelle mais
  coût et dérive élevés ; ce n'est pas la recommandation.
- Un mode statique **sans compilation** (éditeur seul) ne répondrait pas à la demande (« compiler
  et sauvegarder un modèle dans un fichier nbd2 ») : écarté.
- Ce chantier ne touche ni NetBioDyn ni le protocole de session : c'est la seule partie
  « compilateur » de cette étude, et elle est confinée au dépôt NISMA.

## 4. Le protocole de session liée

### 4.1 Lancement depuis NetBioDyn (NF → NISMA)

1. Au clic sur le bouton NISMA :
   - nonce de session : 16–24 octets aléatoires (`crypto.getRandomValues`), conservé dans
     `sessionStorage` de l'onglet NF (clé `nisma.session`) — survit au rechargement de l'onglet
     NF, meurt avec lui ;
   - URL : `<nisma_base>/?from=netbiodyn&nf_origin=<origine encodée>&nf_url=<URL de retour encodée>&session=<nonce>#source=<base64url(UTF-8 de la source)>`
     - `nf_origin` et `nf_url` servent à NISMA pour les contrôles d'origine et l'adresse de
       retour ;
     - la source (si le modèle en porte une) passe dans le **fragment** `#source=…` : non envoyé
       au serveur, absent des journaux, et 3,3 Ko max est un format d'URL confortable ;
     - **le modèle compilé ne passe jamais dans une URL** (jusqu'à 120 Ko mesurés) ;
   - ouverture par `window.open(url, 'nisma')` **sans `noopener`** (on garde `window.opener`),
     depuis le gestionnaire de clic. Si la fenêtre est refusée (`null`), repli : navigation dans
     l'onglet courant (`location.href = url`) ; la session NF est sauvée par le `localStorage`,
     mais sans `opener` le retour dépend du jeton serveur (mode service) ou du fichier (statique).
2. À l'ouverture, NISMA (les deux modes) :
   - valide `from=netbiodyn`, puis `nf_origin` contre **sa** liste d'origines autorisées
     (serveur : configuration ; statique : `nisma-config.json` embarqué au build) ; sinon elle
     ignore la liaison et se comporte en session autonome ;
   - décode `#source=` dans l'éditeur, puis efface le fragment (`history.replaceState`) pour
     qu'un rechargement ne réapplique pas une source périmée ;
   - affiche un bandeau « Session liée à NetBioDyn » et le bouton « Envoyer vers NetBioDyn » ;
   - enregistre le brouillon sous une clé propre à la session (`nisma.ide.session.<nonce>`) pour
     ne pas écraser le brouillon autonome (`nisma.ide.source`).
3. Si le modèle NF n'a **pas** de source, le fragment est omis : NISMA s'ouvre vide (sans
   charger le brouillon autonome) ; la première compilation renvoie un modèle que NF remplacera
   après confirmation (§6.2).

### 4.2 Retour nominal : `postMessage` vers l'ouvrant (service et statique)

1. Dans NISMA, « Envoyer vers NetBioDyn » n'est actif que si une compilation a réussi et que la
   source n'a pas changé depuis (sinon le bouton indique « recompiler »).
2. NISMA envoie :
   ```
   { type: 'nisma:model', version: 1,
     session: <nonce reçu au lancement>,
     nbd2: <texte JSON du .nbd2>, source: <texte .ni courant>,
     summary: {agents, fields, behaviours, modifiers, measures, geometries, exports, cells, bytes},
     notes: [ …] }
   ```
   à `window.opener` avec **`targetOrigin = nf_origin` exact** (jamais `'*'`).
3. NetBioDyn (écouteur installé au chargement de la page) :
   - vérifie `event.origin === origine configurée de NISMA` **et** `event.source === nismaWindow`,
     `data.type === 'nisma:model'`, `data.session === nonce` de `sessionStorage`, tailles
     bornées ; sinon : ignore (console seulement) ;
   - si le modèle courant n'est pas vide et diffère, demande confirmation du remplacement
     (§6.2) ; sinon charge directement ;
   - met le modèle reçu en **aperçu verrouillé** (§6), pose `nismaSource = source`,
     `nismaOutdated = false` ; le `.nbd2` est décodé par `decodeModelAndSimulation` + `migrated()`
     puis passé à `diagnose()` : refus si `Problem` bloquant, sinon aperçu.
4. NISMA affiche « Modèle envoyé à NetBioDyn » et propose de fermer son onglet
   (`window.close()`, autorisé pour une fenêtre ouverte par script) ; `window.opener.focus()`
   ramène l'utilisateur à NetBioDyn.
5. Si l'`opener` a disparu (onglet NF fermé/rechargé, lancement dans le même onglet) :
   - **mode service** : NISMA bascule sur le **jeton de transfert** (§4.3) ;
   - **mode statique** : pas de serveur, donc pas de jeton ; NISMA le dit et renvoie vers
     « Enregistrer sous » puis « Import » dans NetBioDyn (non lié).

### 4.3 Repli et session autonome : jeton de transfert (mode service seulement)

- `POST /api/handoff` (même origine que l'IDE) : corps
  `{ nbd2, source, summary, notes, session, target_origin }`. Le serveur vérifie que
  `target_origin` est dans sa liste d'origines NF autorisées, crée un identifiant aléatoire
  (≥ 128 bits, base64url) et mémorise en **mémoire** :
  `{ id, nbd2, source, summary, notes, session, target_origin, créé, expire }` (TTL 10 min,
  usage unique, taille maximale ~5 Mo, plafond d'enregistrements). Réponse `{ ok: true, id }`.
- `GET /api/handoff/<id>` (appelé par NetBioDyn, **CORS** `Access-Control-Allow-Origin`
  seulement pour une origine autorisée, `Vary: Origin`, `Cache-Control: no-store`, sans
  cookies) : rend l'enregistrement et le **supprime** (usage unique ; 404/410 si inconnu ou
  expiré). Pas d'`Access-Control-Allow-Credentials` : la capacité est le jeton.
- Côté IDE NISMA (mode service), si `postMessage` n'est pas possible : `POST /api/handoff` puis
  ouverture de NetBioDyn à `<nf_url>?from=nisma&handoff=<id>&nisma=<origine NISMA>&session=<nonce>`
  (nouvel onglet, ou navigation si NISMA a été ouvert dans le même onglet). En session autonome
  (NISMA ouvert directement), l'adresse de retour est l'URL par défaut configurée, toujours dans
  la liste autorisée.
- Côté NetBioDyn, au chargement avec ces paramètres :
  - vérifie que l'origine de `nisma=` est exactement l'origine configurée de NISMA (jamais de
    `fetch` vers une origine venue de l'URL) ;
  - si un nonce existe dans `sessionStorage`, il doit égaler `session` ;
  - `fetch(<nisma_origin>/api/handoff/<id>, {cache: 'no-store'})`, puis efface les paramètres par
    `history.replaceState` ;
  - même contrôle et même chargement que §4.2 (confirmation, `diagnose`, aperçu verrouillé).
- Jeton déjà consommé (double chargement) : message clair, rien de changé ; relancer l'envoi.
- **Dernier repli, sans protocole** (les deux modes) : « Enregistrer sous » → NF « Import » ;
  modèle non lié, c'est le comportement actuel.

### 4.4 Pourquoi pas un modèle dans l'URL ou le partage de stockage

- URL : 100 Ko de `.nbd2` → encodage > 150 Ko, limites pratiques de l'historique et des
  intermédiaires ; réservé à la source (3,3 Ko max).
- `localStorage`/IndexedDB : par origine (sauf si NISMA statique est déployé sous l'origine NF —
  cas optionnel, non requis par le protocole).
- `BroadcastChannel` : même origine uniquement.
- `window.name` : plus fiable entre origines sur les navigateurs modernes.
- Compte partagé (api.centyllion.com) : sans authentification aujourd'hui ; chantier séparé.

### 4.5 Onglet séparé ou même onglet

Recommandation : **nouvel onglet** (`window.open`, `opener` conservé). NetBioDyn garde son état
(mémoire, undo, simulation) pendant que NISMA est ouvert ; le `postMessage` est direct ; rien
n'est perdu si l'utilisateur ferme NISMA sans envoyer. Le cas « même onglet » reste couvert par
le jeton (service) ou le fichier (statique) ; il détruit l'état d'édition fin et perd l'`opener`.

## 5. Modifications côté NISMA

### 5.1 Mode service (`NISMA_Ide`)

- `Program.cs` :
  - configuration `Nisma:AllowedReturnOrigins` (origines NF autorisées ; vide par défaut → aucune
    session liée) ;
  - `GET /api/session-config` (ou champ injecté dans l'index) : mode `service`, origines
    autorisées, `about` ;
  - `POST /api/handoff`, `GET /api/handoff/{id}` (stockage mémoire, TTL, usage unique, plafond,
    CORS ciblé) ;
  - pas de changement du compilateur ni des routes existantes.
- `app.js` : couche d'adaptation (§3bis), lecture des paramètres de lancement, bandeau lié,
  bouton « Envoyer vers NetBioDyn », brouillon par session, handoff.

### 5.2 Mode statique

- **Export statique** : commande (`--export-static <dossier>`) qui écrit `wwwroot`, les JSON de
  données rendus par `Documentation.cs`/`Markdown.cs`/`About.cs`, `nisma-config.json`, et le
  bundle compilateur + adaptateur. Résultat : un dossier à publier sur n'importe quel hébergeur
  statique (ou sous l'origine de NetBioDyn, p. ex. `/nisma/`).
- **Compilateur navigateur** : projet d'exposition `[JSExport]` autour de `NISMA_Lang` et
  `NISMA_Core`, publication `browser-wasm` (globalisation invariante) ; script de build
  documenté (workload `wasm-tools` à installer, ou artefact précompilé joint). Adapter JS :
  `compile(script) -> Promise<{ok, nbd2, notes, summary} | {ok:false, error:{line, message}}>`
  avec le même contrat que l'API, y compris le format d'erreur.
- **`app.js`** : `mode: static` dans `nisma-config.json` → `compile` appelle le compilateur
  embarqué, `examples/help/tutorials/about` lisent les JSON locaux ; `handoff` absent (bouton
  « Envoyer vers NetBioDyn » uniquement par `postMessage` quand la session est liée) ;
  sauvegarde `.nbd2` inchangée (File System Access + repli Blob, testée aussi hors ligne).
- **Liste d'origines NF** : embarquée dans `nisma-config.json` au build (vide par défaut →
  session liée refusée, l'IDE reste utilisable seul).
- Documentation `NISMA_Ide/README.md` : deux modes, export statique, prérequis de build du
  compilateur.

### 5.3 Commun

- Tests du compilateur : corpus d'or C# (CLI) contre sortie navigateur (WASM) sur les 10
  `scripts/*.ni` et des cas d'erreur ; tests serveur du handoff ; tests d'export statique
  (présence des JSON, pas de `fetch('/api/…')` résiduel en mode statique).

## 6. Modifications côté NetBioDyn

### 6.1 Bouton, configuration, session

- Configuration statique `web/webroot/nisma.json` : `{ "url": "https://…/" }` ; absent ou vide →
  bouton NISMA masqué. L'URL peut pointer indifféremment vers le déploiement service ou
  statique : le protocole de lancement est le même (`from`, `nf_origin`, `nf_url`, `session`,
  fragment `#source`).
- Bouton « NISMA » dans la barre d'outils de `ShowPage` (à côté de Tutoriel/Aide), infobulle et
  i18n fr/en.
- Module client `NismaSession` (≈200–300 lignes) : nonce `sessionStorage`, URL de lancement,
  `window.open`, écouteur `message`, réception du jeton (`?from=nisma&handoff=…`), nettoyage
  d'URL, validations origine/nonce/forme, `diagnose`/décodage.
- Le bouton respecte les états : édition graphique → ouvre NISMA (source si présente) ; aperçu
  verrouillé → ouvre NISMA avec la source ; `nismaOutdated` → avertissement modal (§6.3).

### 6.2 Réception d'un modèle et remplacement

Par `postMessage` ou par jeton : décoder (`decodeModelAndSimulation`) ; refus si échec ;
`diagnose(locale, width, height)` bloquant → message + onglet Problèmes, modèle courant intact ;
si modèle courant non vide et différent → **confirmation modale** de remplacement (annuler = rien
ne change) ; accepté → `undoRedo.reset`, modèle posé, simulation réinitialisée, mode d'expertise
requis, `nismaSource = source`, `nismaOutdated = false`, **aperçu verrouillé** et message au
journal.

### 6.3 États, verrouillage et avertissements

```
              ouvrir NISMA (source)                     envoi accepté
  Graphique ─────────────────────────►  (NISMA)  ──────────────────────►  Aperçu verrouillé
      ▲                                                                         │
      │  « Éditer en NetBioDyn » (déverrouille, nismaOutdated=true               │
      │   dès la 1re édition graphique)                                         │
      └───────────────────────────────────────────────────────────────◄──────────┘
              clic NISMA avec nismaOutdated → avertissement modal
              « Retour à l'éditeur NISMA » (nismaOutdated=false) : sans avertissement
```

- **Aperçu verrouillé** : `ModelController.readOnly` (figé `false` aujourd'hui) devient un vrai
  drapeau : éditeurs d'explorateur, outils de grille et souris (`SimulationRunController`,
  `SimulatorViewController`), nom/description, réglages de simulation, Nouveau/Import/Galerie,
  undo/redo verrouillés ; restent actifs Run/Step/Rewind/Stop/vitesse et la barre d'affichage
  (Property, Mask, Geometry) ; « Enregistrer sous » reste permis (il écrit `nismaSource`).
  Bandeau « Aperçu verrouillé d'un modèle NISMA » avec **« Retour à l'éditeur NISMA »** (ouvre
  NISMA avec la source) et **« Éditer en NetBioDyn »** (déverrouille, après confirmation brève).
- **Après déverrouillage** : première édition graphique → `nismaOutdated = true`.
- **Clic NISMA avec `nismaOutdated`** : avertissement modal — « Ce modèle a été modifié en
  NetBioDyn après sa dernière compilation NISMA. Revenir à NISMA rouvre la source antérieure ;
  une compilation renvoyée remplacera le modèle actuel. » « Ouvrir NISMA » / « Annuler ».
- **Modèle sans source** : le bouton ouvre une session vide ; l'envoi remplace le modèle courant
  après confirmation.
- **Rechargement de NF** : modèle restauré du `localStorage` (source et drapeau compris) ;
  l'état « aperçu verrouillé » est transitoire ; `nismaOutdated` se conserve.
- **Fichier `.nbd2`** : `GrainModel.nismaSource` et `nismaOutdated`
  (`@EncodeDefault(NEVER)`, omis s'ils sont nuls/faux) + `PersistenceTest` ; anciens fichiers
  inchangés ; EB perdra ces champs à la réécriture (à porter plus tard, `PORTAGE.md`).
- En aperçu verrouillé, le sélecteur de mode graphique est masqué (les modèles NISMA ont souvent
  `expert = true` via formules/actions : la mécanique `mode = Expert` ne doit pas interférer).

## 7. Sécurité, vie privée, fonctionnement

- **Allowlists des deux côtés** : NF n'ouvre que son URL NISMA configurée et ne fait confiance
  qu'à cette origine ; NISMA n'accepte que `nf_origin`/`nf_url` autorisées (config depuis le
  base en service ; liste embarquée dans `nisma-config.json` en statique). Aucune redirection
  ouverte, aucun `fetch` vers une origine venue d'un paramètre non vérifié.
- **postMessage** : `targetOrigin` exact ; réception avec contrôle d'origine, fenêtre source,
  type, nonce, tailles avant décodage ; jamais d'`eval`.
- **Jeton de transfert** (service) : ≥ 128 bits, usage unique, TTL 10 min, plafonds, mémoire,
  CORS limité, pas de cookie, pas de journalisation du contenu ; capacité éphémère, pas identité.
- **Mode statique** : aucun serveur, donc aucune donnée quitte la machine de l'utilisateur ;
  la liste d'origines NF est figée au build ; le compilateur WASM est servi par le même
  hébergeur statique (pas de ressource externe). Le mode service envoie déjà le script au
  serveur pour compiler ; le handoff y stocke temporairement le modèle compilé.
- **HTTPS** en production (contenu mixte bloqué sinon) ; en dev, deux ports locaux suffisent.
- **Indisponibilité** : bouton masqué si non configuré ; erreur du navigateur si NISMA est
  arrêté ; NF ne dépend d'aucune route NISMA.

## 8. Documentation, i18n et tests

- NF : clés `english.kt` **et** `french.kt` (bouton NISMA, bandeau verrouillé, sorties,
  avertissement de source périmée, remplacement, erreurs de réception) ; `help.html` (section
  « NISMA »), aide contextuelle/infobulles, `README.md`, `PROJECT_DOCUMENTATION.md`,
  `PORTAGE.md` ; ce document.
- NISMA : `NISMA_Ide/README.md` (deux modes, session liée, paramètres de lancement, origines,
  export statique, build du compilateur) ; aide en ligne inchangée.
- Tests NF : `PersistenceTest` ; logique d'état/session testable en JVM ; `./test.sh NF`,
  `./build.sh NF`.
- Tests NISMA : handoff (TTL, usage unique, origine refusée, taille, CORS) ; corpus d'or C#
  (CLI) contre compilateur WASM (10 scripts + cas d'erreur) ; export statique (JSON présents,
  aucune requête `/api` en mode statique, compilation et « Enregistrer sous » hors ligne) ;
  `dotnet build NISMA.sln` ; `verify_*.py` inchangés.
- Tests navigateur croisés (deux origines locales : `serve.py` + `nisma-ide`) : lancement,
  source préremplie, compilation, envoi `postMessage`, réception en aperçu verrouillé ; surfaces
  verrouillées refusées ; « Retour à l'éditeur NISMA » ; « Éditer en NetBioDyn » puis clic NISMA
  = avertissement ; NISMA rouvert seul → handoff (service) ; jeton rejoué → message ;
  origine/nonce faux → ignorés ; popup bloqué → repli même onglet ; **et** NISMA statique :
  ouverture directe, compilation hors ligne, « Enregistrer sous », aide/tutoriels/exemples,
  session liée par `postMessage` seulement, pas de bouton handoff.

## 9. Étapes proposées

| Étape | Contenu | Critère d'acceptation |
|---|---|---|
| **0** | Cette étude (version 3) | accord sur les points du §10 |
| **1** | **POC compilateur statique** (NISMA seul) : projet `[JSExport]` autour de `NISMA_Lang`, publication `browser-wasm` dans un dossier de travail, appel depuis une page et compilation d'un script ; mesures taille/démarrage/temps | sortie identique au CLI C# sur `turing.ni` ; tailles et temps mesurés ; décision Go WASM, sinon repli JS/Kotlin acté. Rien de modifié dans NF |
| **2** | Protocole nominal (service) : bouton NISMA + `nisma.json` dans NF ; `window.open` (nonce + source en fragment) ; NISMA lit les paramètres, bandeau lié, « Envoyer vers NetBioDyn » ; `postMessage` ; NF décode, valide et charge (aperçu d'abord sans verrou si besoin) | en local sur deux ports, boucle NF → NISMA → NF complète ; refus silencieux des mauvaises origines/nonces |
| **3** | Verrou et état : `nismaSource`/`nismaOutdated` + tests ; verrou de l'aperçu (toutes les surfaces), bandeau et sorties ; confirmation de remplacement ; avertissement de source périmée ; `undoRedo.reset` | impossible d'éditer en aperçu ; simulation/affichage OK ; sauvegarde/relecture conserve source et drapeau ; avertissement au retour si source périmée, pas sinon |
| **4** | Repli serveur et cas autonomes : `/api/handoff` POST/GET + CORS + allowlists + TTL/usage unique ; repli même onglet/popup bloqué ; NISMA ouvert seul ; erreurs | chaque repli testé au navigateur ; aucun `fetch` vers une origine non configurée |
| **5** | **Mode statique de NISMA** : commande d'export (`--export-static`), données JSON rendues, `nisma-config.json`, compilateur WASM + adaptateur, `app.js` adapté ; session liée en `postMessage` seulement | dossier autonome testé hors ligne (serveur statique simple) : compiler, enregistrer/réouvrir `.nbd2`, aide/tutoriels/exemples ; en lié, envoi par `postMessage` ou repli fichier annoncé |
| **6** | Finition : docs/i18n/help des deux dépôts, tests complets, nettoyage, revue ; éventuel port EB (hors périmètre) | `./test.sh NF`, `./build.sh NF`, `dotnet build NISMA.sln` verts ; docs livrées avec le code |

Ordres de grandeur : étapes 2–4 = NF ≈300–500 lignes Kotlin + audit du verrou, NISMA ≈150–250
lignes JS/C# + tests ; étape 5 = NISMA ≈300–500 lignes C#/JS (export + adaptateur + config) +
script de build WASM ; l'étape 1 est un POC borné (taille/démarrage à mesurer). Aucun bundle
supplémentaire dans NetBioDyn.

## 10. Points à trancher

1. **« Session liée »** : liaison technique par onglet/nonce + jeton (cette étude) ou session
   authentifiée par compte (pas d'auth aujourd'hui dans l'API NF : chantier distinct) ? Défaut :
   liaison technique.
2. **Nouvel onglet** (recommandé) ou même onglet ? Le repli (jeton service, fichier statique)
   couvre les deux.
3. **URL de NISMA** dans `nisma.json` : déploiement service ou statique indifféremment ; quelles
   origines NF autoriser (prod + dev) ?
4. **Sens unique** : aucun retour modèle → source NISMA (pas de décompilation) ; le retour à
   NISMA repart toujours de la source. Confirmer.
5. **Remplacement du modèle courant** : confirmation systématique quand il est non vide (proposé)
   ou remplacement direct ?
6. **EB** : champs `nismaSource`/`nismaOutdated` et bouton NISMA hors périmètre ; planifier ou
   documenter la perte.
7. **Stockage du handoff** : mémoire seule (proposé) ou fichier temporaire ?
8. **Mode statique** : hébergement cible (même origine que NF sous `/nisma/`, ou autre hôte
   statique) ; acceptation d'installer `wasm-tools` sur la machine de build, ou précompilation
   puis artefact `_framework/` joint à la distribution ; liste d'origines NF à figer dans
   `nisma-config.json`.

## Annexe — versions précédentes (historique)

- **v1** (`1ad882c8`) : IDE NISMA intégré dans NetBioDyn (4e entrée du sélecteur, iframe plein
  écran) ; exigeait le compilateur C# dans le navigateur de NetBioDyn (port Kotlin ~4 500 lignes
  ou WebAssembly .NET). Écartée.
- **v2** (`1a4d364d`) : deux applications séparées, session liée par nonce/`postMessage`/jeton ;
  NISMA reste service ASP.NET. La **v3** ajoute le déploiement **statique** de NISMA (même
  interface, compilation et données embarquées) : le besoin de compilateur navigateur
  réapparaît, mais **confiné au dépôt NISMA** (mode statique), NetBioDyn n'en dépendant pas.
  Verrou, avertissements et persistance (`nismaSource`, `nismaOutdated`) restent ceux des
  versions précédentes (§6).
