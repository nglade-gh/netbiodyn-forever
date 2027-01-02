# Étude de faisabilité — NetBioDyn ↔ NISMA (NISMA as a service, seul ou lié)

Branche : `integration_nisma` (NF), étude du 18 décembre 2026, **version 5 — NISMA est un
service, utilisable seul ou lié à NetBioDyn, et déployable en statique en option**.
Historique : v1 « IDE intégré à NetBioDyn » (`1ad882c8`), v2 « deux applications séparées »
(`1a4d364d`), v3 « service ou statique » (`f2ef1be5`), v4 « service seul » (`b5e73429`).
Cette étude a servi de base à l'implémentation : voir §11 pour l'état livré.

## 0. Verdict

**Deux applications séparées : NetBioDyn Forever (statique) et NISMA (service ASP.NET).**
NISMA a **trois usages**, tous avec le même code d'interface et le même compilateur C# :

1. **Lié à NetBioDyn** (l'intégration décrite ici) : le service est interrogé à distance par
   NetBioDyn. Un **bouton NISMA** (pas de quatrième mode d'expertise) ouvre l'application dans
   un onglet lié ; NISMA renvoie le modèle compilé par **`postMessage`** vers l'ouvrant (cas
   nominal), ou par un **jeton de transfert** lu sur le serveur NISMA (repli quand l'ouvrant a
   disparu, et session NISMA ouverte seule).
2. **Autonome sur serveur — comme aujourd'hui** : `NISMA_Ide` (ASP.NET, .NET 8) déployé sur un
   serveur, utilisable **par les étudiants sans passer par NetBioDyn** : éditeur, `/api/compile`
   (compilateur C#), exemples/aide/tutoriels, « Enregistrer sous » en `.nbd2`. Sans paramètres
   de lancement, aucune fonctionnalité liée ne s'active ; rien ne change pour cet usage.
3. **Statique — option possible** : le même `index.html`/`app.js`/`app.css` dans un dossier
   autonome, sans serveur : compilateur **WebAssembly .NET 8** du même C# (`NISMA_Lang`), données
   (exemples, aide, tutoriels, about) rendues en JSON au build, « Enregistrer sous » inchangé,
   marche hors ligne. Pas de jeton `/api/handoff` (pas de serveur) : une session liée ouverte
   par NetBioDyn fonctionne par `postMessage` seulement, avec repli fichier. Détail au §3bis.

- **Pour l'intégration NetBioDyn, la voie retenue est le service** (aucun compilateur dans le
  navigateur côté NetBioDyn, aucun bundle en plus dans NetBioDyn, aucune iframe). NetBioDyn
  reste une SPA statique inchangée dans sa mécanique.
- `wasm-tools` est installé sur chouette (workload 8.0.34, SDK 8.0.427) : la porte de l'option
  statique est ouverte, sans engagement.

« Session liée » : un **nonce** créé par NetBioDyn (par onglet) et transmis à NISMA au
lancement, exigé en retour ; la liaison vit dans le navigateur (relation onglet parent/enfant)
et, pour le repli, dans un enregistrement court (TTL 10 min, usage unique) sur le serveur NISMA.
**Aucune authentification** n'est requise : pas de compte, pas de cookie ; l'API actuelle de NF
(`api.centyllion.com`) n'a d'ailleurs pas d'authentification. Une session liée à un compte
serait un chantier distinct.

Ce que la décision ne change pas : le **verrouillage** de la vue NetBioDyn après réception d'un
modèle NISMA, l'**avertissement** au retour vers NISMA après édition graphique, et la
persistance de la source (`EntityModel.nismaSource` + `nismaOutdated`). Ces trois points sont
traités au §5.

### Schémas

- `diagrams/01-architecture.png` — vue d'ensemble : navigateur (NetBioDyn, NismaSession, aperçu
  verrouillé) ↔ service NISMA ↔ routes et canaux.
- `diagrams/02-sequence.png` — séquence lancement → compilation → retour (postMessage, ou jeton
  one-shot), contrôles et aperçu verrouillé.
- `diagrams/03-etats-netbiodyn.png` — états de NetBioDyn : graphique, session NISMA, aperçu
  verrouillé, source périmée, avertissement de retour.
- `diagrams/04-service-nisma.png` — service NISMA : construction (`Program.cs`, `NISMA_Lang`,
  `NISMA_Core`, `wwwroot`, ressources), routes et configuration.
- `diagrams/05-trois-usages-nisma.png` — les trois usages de NISMA : lié à NetBioDyn,
  autonome sur serveur (étudiants), statique (option possible).

Chaque schéma existe en `.png`, `.svg`, `.html` autonome (SVG en ligne) et source `.mmd`
(Mermaid) dans `diagrams/`.

## 1. Demande et principe

- Un **bouton NISMA** dans NetBioDyn fait basculer vers l'application NISMA, potentiellement
  déployée à une autre adresse, **dans une session liée** à la session NetBioDyn en cours.
- NISMA peut, en retour, **envoyer vers NetBioDyn un modèle compilé**.
- Règles conservées : après compilation acceptée, la représentation NetBioDyn est présentée
  **verrouillée** ; éditer graphiquement coupe le lien avec la source NISMA, et y revenir **exige
  un avertissement**.
- NISMA doit rester **utilisable seul** (déployé sur un serveur, pour les étudiants sans
  NetBioDyn) et peut aussi être déployé **en statique** (option possible, §3bis). L'intégration
  NetBioDyn passe par le service ; les trois usages partagent interface et compilateur.

## 2. État des lieux utile à cette option

| Fait | Preuve dans le dépôt |
|---|---|
| NF est une SPA **statique** Kotlin/JS ; bundle 1,80 Mo ; `serve.py` sert des fichiers (plus 3 routes galerie et un proxy PHP) ; aucun backend d'exécution | `web/webroot/`, `serve.py`, `index.kt` |
| NF sauvegarde automatiquement le modèle courant dans `localStorage` (clé `"model"`, 25 ms) et le restaure au chargement | `client/utils.kt` (`saveToStorage`, `loadFromStorage`, `decodeModelAndSimulation`) |
| NF n'a pas d'authentification : `Api(dbUrl = https://api.centyllion.com)` n'expose que recherche et `simulation/{id}` | `client/Api.kt`, `client/index.kt` |
| Un modèle `.nbd2` pèse **1 Ko à 120 Ko** (galerie : 1–120 Ko ; sorties NISMA : 1–105 Ko) ; une source `.ni` : 0,3–3,3 Ko (10 fichiers, 11,2 Ko) | `Gallery/*.nbd2`, `NISMA/scripts/*.ni` |
| NISMA est une application **serveur** ASP.NET `net8.0` (`NISMA_Ide`) avec compilateur C# intégré ; interface vanilla JS/CSS de 46 Ko ; six `fetch('/api/…')` ; aucune session, auth ni CORS | `NISMA_Ide/Program.cs`, `wwwroot/` |
| NF accepte des paramètres d'URL (`?mode=`, `?model=`), ouvre un modèle distant par `fetch`, décode un `.nbd2` par `decodeModelAndSimulation(...).migrated()` puis `diagnose(...)` | `page/ShowPage.kt`, `model/validation.kt` |
| Développement local : NF (`serve.py`, 8081) et NISMA service (`NISMA_Ide`, 5080) → origines différentes (le port fait partie de l'origine) ; le scénario croisé se teste sur une machine | `serve.py`, `NISMA_Ide/Program.cs` |

Conséquences : la source NISMA (≤ 3,3 Ko) peut passer dans un fragment d'URL, **pas le modèle
compilé** (jusqu'à 120 Ko) ; la liaison de session doit être explicite (nonce + relation
d'onglet, ou jeton serveur) ; le compilateur reste sur le serveur NISMA.

## 3. Architecture cible

```
┌──────────────────────────────┐     ① clic « NISMA »              ┌───────────────────────────────┐
│  NetBioDyn Forever           │  window.open(url#source, nonce)    │  NISMA — service (ASP.NET)    │
│  statique (origine NF)       │ ────────────────────────────────► │  origine NS (ailleurs)        │
│  modèle courant (localStorage)│                                   │  IDE (wwwroot)                │
│  aperçu verrouillé / édition │ ◄──────────────────────────────── │  /api/compile (NISMA_Lang C#) │
│  nismaSource, nismaOutdated  │   ② modèle compilé :               │  /api/session-config          │
│                              │      postMessage à l'ouvrant       │  /api/handoff (TTL, one-shot) │
│                              │      ou jeton de transfert         │  exemples/aide/tutoriels      │
└──────────────────────────────┘                                    └───────────────────────────────┘
```

Voir `diagrams/01-architecture.png` et `diagrams/04-service-nisma.png`.

- **Origines** : NF = `http://127.0.0.1:8081` en dev, le site statique en production ; NISMA =
  `http://127.0.0.1:5080` en dev, son propre déploiement en production. NF connaît l'URL NISMA
  (`nisma.json`, une origine) ; NISMA connaît la liste des origines NF autorisées (configuration
  serveur, `Nisma:AllowedReturnOrigins`).
- **Aucune dépendance nouvelle côté NetBioDyn** : Gradle/Kotlin/Node inchangés.
- **Bouton NF masqué** si aucune URL NISMA n'est configurée ; si NISMA est injoignable, le
  navigateur affiche son erreur, le reste de NetBioDyn n'est pas touché.

## 3bis. Les trois usages de NISMA

| | 1 · **Lié à NetBioDyn** | 2 · **Autonome sur serveur** (aujourd'hui) | 3 · **Statique** (option) |
|---|---|---|---|
| Qui l'utilise | NetBioDyn, bouton NISMA | étudiants, URL de l'IDE | étudiants / NetBioDyn, dossier |
| Déploiement | `NISMA_Ide` (ASP.NET net8.0) | le même `NISMA_Ide` | dossier statique, aucun serveur |
| Lancement | `?from=netbiodyn…` (nonce, origine, source en fragment) | URL nue, aucun paramètre | URL nue ou `?from=netbiodyn…` |
| Compilation | `POST /api/compile` (C# serveur) | `POST /api/compile` (C# serveur) | compilateur **WASM .NET 8** dans la page |
| Données | `scripts/*.ni`, `.md`, tutoriels lus sur disque | idem | `examples.json`, `help.json`, `tutorials.json`, `about.json` rendus au build |
| Retour vers NetBioDyn | `postMessage` + jeton `/api/handoff` | sans objet | `postMessage` seulement (sinon fichier `.nbd2`) |
| Enregistrer sous `.nbd2` | oui | oui | oui (sans changement) |
| Hors ligne | non (serveur requis) | non | oui |
| Code | `NISMA_Ide/wwwroot` + `Program.cs` | le même | les mêmes `wwwroot` + couche d'adaptation + bundle WASM |

Le mode autonome ne demande **aucun code** : sans paramètres de session, `app.js` n'affiche ni
bandeau lié ni bouton d'envoi ; `/api/session-config` annonce simplement `allowedReturnOrigins`
(éventuellement vide). Le mode statique est l'option étudiée en v3, conservée ici en §3ter.

### Fabrication du mode statique (option)

Commande d'export à ajouter à `NISMA_Ide` (`--export-static <dossier>`) : copie de `wwwroot` ;
`examples.json`, `help.json`, `tutorials.json`, `about.json` produits par `Documentation.cs` /
`Markdown.cs` / `About.cs` ; `nisma-config.json` (`mode: static`, `allowedNfOrigins`) ; bundle
compilateur WASM + petit adaptateur JS. Dans `app.js`, une couche d'adaptation choisit, via
`nisma-config.json`, entre les routes `/api/*` (service) et le compilateur WASM + JSON locaux
(statique). Les fonctionnalités de session liée restent identiques ; `handoff` n'existe qu'en
service. Voir §3ter pour le compilateur et l'outillage.

## 3ter. Compilateur pour le mode statique (option seulement)

- **Voie retenue si l'option est activée : WebAssembly .NET 8.** Un petit projet `[JSExport]`
  autour de `NISMA_Lang` et `NISMA_Core` (une fonction `compile(script)` rendant le même
  contrat JSON que `/api/compile`), publié en `-r browser-wasm` avec globalisation invariante,
  donne un dossier `_framework/` statique joint à l'export. **Une seule source** (le C# de
  NISMA), pas de dérive. Le mode service continue d'appeler `/api/compile` : le bundle WASM
  n'existe que dans l'export statique.
- **Outillage** : `wasm-tools` est **installé** sur chouette (`dotnet workload install
  wasm-tools` → workload 8.0.34, SDK 8.0.427). À documenter sur les machines/CI qui
  construisent l'export statique ; à défaut, un `_framework/` précompilé peut être joint à la
  distribution.
- **À mesurer au POC** : taille totale et compressée du bundle, temps de démarrage du runtime,
  temps de compilation, sortie identique au CLI C# sur les 10 `scripts/*.ni` et des cas
  d'erreur. Critères indicatifs Go : sortie identique, bundle ≤ ~5 Mo compressé, démarrage
  ≤ 1 s, build reproductible par un script documenté.
- **Repli si le POC échoue** : port JS/Kotlin du compilateur (≈4 300 lignes C# à réécrire,
  deuxième implémentation à maintenir) — viabilité réelle, coût et dérive élevés.
- Ce chantier ne touche ni NetBioDyn ni le protocole de session : il est confiné au dépôt NISMA.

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
     mais sans `opener` le retour passe par le jeton serveur (§4.3).
2. À l'ouverture, NISMA :
   - valide `from=netbiodyn`, puis `nf_origin` contre **sa** liste d'origines autorisées
     (`/api/session-config`) ; sinon elle ignore la liaison et se comporte en session autonome ;
   - décode `#source=` dans l'éditeur, puis efface le fragment (`history.replaceState`) pour
     qu'un rechargement ne réapplique pas une source périmée ;
   - affiche un bandeau « Session liée à NetBioDyn » et le bouton « Envoyer vers NetBioDyn » ;
   - enregistre le brouillon sous une clé propre à la session (`nisma.ide.session.<nonce>`) pour
     ne pas écraser le brouillon autonome (`nisma.ide.source`).
3. Si le modèle NF n'a **pas** de source, le fragment est omis : NISMA s'ouvre vide (sans
   charger le brouillon autonome) ; la première compilation renvoie un modèle que NF remplacera
   après confirmation (§5.2).

### 4.2 Retour nominal : `postMessage` vers l'ouvrant

1. Dans NISMA, « Envoyer vers NetBioDyn » n'est actif que si une compilation a réussi et que la
   source n'a pas changé depuis (sinon le bouton indique « recompiler »). En session autonome
   (aucun paramètre de lancement), ce bouton n'apparaît pas : l'interface est celle d'aujourd'hui
   (compilation, onglets, exemples/aide/tutoriels, « Enregistrer sous »).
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
     (§5.2) ; sinon charge directement ;
   - met le modèle reçu en **aperçu verrouillé** (§5.3), pose `nismaSource = source`,
     `nismaOutdated = false` ; le `.nbd2` est décodé par `decodeModelAndSimulation` + `migrated()`
     puis passé à `diagnose()` : refus si `Problem` bloquant, sinon aperçu.
4. NISMA affiche « Modèle envoyé à NetBioDyn » et propose de fermer son onglet
   (`window.close()`, autorisé pour une fenêtre ouverte par script) ; `window.opener.focus()`
   ramène l'utilisateur à NetBioDyn.
5. Si l'`opener` a disparu (onglet NF fermé/rechargé, lancement dans le même onglet) : NISMA
   bascule sur le **jeton de transfert** (§4.3).

### 4.3 Repli et session autonome : jeton de transfert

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
- Côté IDE NISMA, si `postMessage` n'est pas possible : `POST /api/handoff` puis ouverture de
  NetBioDyn à `<nf_url>?from=nisma&handoff=<id>&nisma=<origine NISMA>&session=<nonce>` (nouvel
  onglet, ou navigation si NISMA a été ouvert dans le même onglet). En session autonome (NISMA
  ouvert directement), l'adresse de retour est l'URL par défaut configurée, toujours dans la
  liste autorisée.
- Côté NetBioDyn, au chargement avec ces paramètres :
  - vérifie que l'origine de `nisma=` est exactement l'origine configurée de NISMA (jamais de
    `fetch` vers une origine venue de l'URL) ;
  - si un nonce existe dans `sessionStorage`, il doit égaler `session` ;
  - `fetch(<nisma_origin>/api/handoff/<id>, {cache: 'no-store'})`, puis efface les paramètres par
    `history.replaceState` ;
  - même contrôle et même chargement que §4.2 (confirmation, `diagnose`, aperçu verrouillé).
- Jeton déjà consommé (double chargement) : message clair, rien de changé ; relancer l'envoi.
- **Dernier repli, sans protocole** : « Enregistrer sous » → NF « Import » ; modèle non lié,
  c'est le comportement actuel.

### 4.4 Ce que le protocole ne fait pas

- Pas de modèle dans une URL (100 Ko de `.nbd2` → encodage > 150 Ko) ; la source seule passe
  dans le fragment.
- Pas de partage de stockage entre origines (`localStorage`/IndexedDB par origine,
  `BroadcastChannel` même origine, `window.name` non fiable entre origines).
- Pas d'authentification ni de compte : nonce par onglet + jeton de capacité éphémère.
- Pas de retour modèle → source (pas de décompilation) : le retour à NISMA repart toujours de la
  source.

### 4.5 Onglet séparé ou même onglet

Recommandation : **nouvel onglet** (`window.open`, `opener` conservé). NetBioDyn garde son état
(mémoire, undo, simulation) pendant que NISMA est ouvert ; le `postMessage` est direct ; rien
n'est perdu si l'utilisateur ferme NISMA sans envoyer. Le cas « même onglet » reste couvert par
le jeton ; il détruit l'état d'édition fin et perd l'`opener`.

## 5. Modifications

### 5.1 Côté NISMA (service)

- `NISMA_Ide/Program.cs` :
  - configuration `Nisma:AllowedReturnOrigins` (liste d'origines NF autorisées ; vide par défaut
    → aucune session liée, l'IDE reste utilisable seul et « Enregistrer sous » inchangé) ;
  - `GET /api/session-config` : `{ mode: "service", allowedReturnOrigins, about }` (ou champ
    injecté dans l'index) ;
  - `POST /api/handoff`, `GET /api/handoff/{id}` : stockage mémoire, TTL, usage unique, plafond,
    CORS ciblé (`Vary: Origin`, `no-store`), style des `MapPost`/`MapGet` existants ;
  - pas de changement du compilateur ni des routes `/api/compile`, `/api/examples`, `/api/help`,
    `/api/tutorials`, `/api/about`.
- `NISMA_Ide/wwwroot/app.js` :
  - lecture des paramètres de lancement et du fragment `#source`, validation de l'origine avec
    `/api/session-config` ;
  - bandeau « Session liée à NetBioDyn », état lié en mémoire ;
  - bouton « Envoyer vers NetBioDyn » (actif selon compilation valide et source non modifiée),
    envoi `postMessage`, puis repli handoff + ouverture/redirection NF ;
  - brouillon sous `nisma.ide.session.<nonce>` quand lié ; brouillon autonome
    `nisma.ide.source` et « Enregistrer sous » inchangés ;
  - `NISMA_Ide/README.md` : paramètres de lancement, session liée, configuration des origines,
    routes handoff.
- Tests : `verify_*.py` inchangés (compilateur inchangé) ; tests serveur du handoff (TTL, usage
  unique, origine refusée, taille, CORS) ; test navigateur du `postMessage` ; test de l'usage
  autonome (URL nue : pas de bandeau lié, pas de bouton d'envoi, compilation et « Enregistrer
  sous » inchangés).
- Option statique (si activée) : export `--export-static`, couche d'adaptation de `app.js`,
  compilateur WASM (`[JSExport]` autour de `NISMA_Lang`/`NISMA_Core`, `browser-wasm`,
  globalisation invariante), corpus d'or C# contre sortie navigateur ; le build WASM exige
  `wasm-tools` (installé sur chouette ; à documenter sur les machines/CI).

### 5.2 Côté NetBioDyn — bouton, réception, remplacement

- Configuration statique `web/webroot/nisma.json` : `{ "url": "https://…/" }` ; absent ou invalide → fenêtre « fonctionnalité inactive » ;
  bouton NISMA masqué. Changer l'URL ne demande pas de reconstruire le bundle.
- Bouton « NISMA » dans la barre d'outils de `ShowPage` (à côté de Tutoriel/Aide), infobulle et
  i18n fr/en.
- Module client `NismaSession` (≈200–300 lignes) : nonce `sessionStorage`, URL de lancement,
  `window.open`, écouteur `message`, réception du jeton (`?from=nisma&handoff=…`), nettoyage
  d'URL, validations origine/nonce/forme, `diagnose`/décodage.
- Le bouton respecte les états : édition graphique → ouvre NISMA (source si présente) ; aperçu
  verrouillé → ouvre NISMA avec la source (« Retour à l'éditeur NISMA ») ; `nismaOutdated` →
  avertissement modal (§5.3).
- Réception d'un modèle (postMessage ou jeton) : décoder (`decodeModelAndSimulation`), refus si
  échec ; `diagnose(locale, width, height)` bloquant → message + onglet Problèmes, modèle courant
  intact ; si modèle courant non vide et différent → **confirmation modale** de remplacement
  (annuler = rien ne change) ; accepté → `undoRedo.reset`, modèle posé, simulation
  réinitialisée, mode d'expertise requis, `nismaSource = source`, `nismaOutdated = false`,
  **aperçu verrouillé** et message au journal.

### 5.3 États, verrouillage et avertissements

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

Voir `diagrams/03-etats-netbiodyn.png`.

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
  (Avec le nouvel onglet, NetBioDyn n'est pas détruit : annuler laisse tout en place, et
  l'utilisateur peut enregistrer son modèle graphique avant.)
- **Modèle sans source** : le bouton ouvre une session vide ; l'envoi remplace le modèle courant
  après confirmation.
- **Rechargement de NF** : modèle restauré du `localStorage` (source et drapeau compris) ;
  l'état « aperçu verrouillé » est transitoire ; `nismaOutdated` se conserve.
- **Fichier `.nbd2`** : `EntityModel.nismaSource` et `nismaOutdated` (`@EncodeDefault(NEVER)`,
  omis s'ils sont nuls/faux) + `PersistenceTest` ; anciens fichiers inchangés ; lecteurs
  actuels tolérants (`ignoreUnknownKeys`) ; EB perdra ces champs à la réécriture (à porter plus
  tard, `PORTAGE.md`).
- En aperçu verrouillé, le sélecteur de mode graphique est masqué (les modèles NISMA ont souvent
  `expert = true` via formules/actions : la mécanique `mode = Expert` ne doit pas interférer).

## 6. Sécurité, vie privée, fonctionnement

- **Allowlists des deux côtés** : NF n'ouvre que son URL NISMA configurée et ne fait confiance
  qu'à cette origine ; NISMA n'accepte que `nf_origin`/`nf_url` de sa liste
  (`Nisma:AllowedReturnOrigins`). Aucune redirection ouverte, aucun `fetch` vers une origine
  venue d'un paramètre non vérifié.
- **postMessage** : `targetOrigin` exact ; réception avec contrôle d'origine, fenêtre source,
  type, nonce, tailles avant décodage ; jamais d'`eval`.
- **Jeton de transfert** : ≥ 128 bits aléatoires, usage unique, TTL 10 min, plafonds, mémoire,
  CORS limité, pas de cookie, pas de journalisation du contenu ; capacité éphémère, pas identité.
- **Données** : le script est envoyé au serveur NISMA pour compiler (c'est déjà le cas) ; le
  handoff y stocke temporairement le modèle compilé ; la voie `postMessage` ne stocke rien côté
  serveur.
- **HTTPS** en production des deux côtés (contenu mixte bloqué sinon) ; en dev, deux ports
  locaux suffisent à tester le caractère cross-origin.
- **Indisponibilité** : en Avancé/Expert le bouton reste visible et affiche « Cette fonctionnalité n'est pas encore active » si `nisma.json` est absent/invalide ; erreur du navigateur si NISMA est
  arrêté ; NF ne dépend d'aucune route NISMA.

## 7. Documentation, i18n et tests

- NF : clés `english.kt` **et** `french.kt` (bouton NISMA, bandeau verrouillé, sorties,
  avertissement de source périmée, remplacement, erreurs de réception) ; `help.html` (section
  « NISMA »), aide contextuelle/infobulles, `README.md`, `PROJECT_DOCUMENTATION.md`,
  `PORTAGE.md` ; ce document et ses schémas.
- NISMA : `NISMA_Ide/README.md` (session liée, paramètres de lancement, origines, routes
  handoff) ; aide en ligne inchangée.
- Tests NF : `PersistenceTest` (champs NISMA) ; logique d'état/session testable en JVM ;
  `./test.sh NF`, `./build.sh NF`.
- Tests NISMA : handoff (TTL, usage unique, origine refusée, taille, CORS) ; `dotnet build
  NISMA.sln` ; `verify_*.py` inchangés.
- Tests navigateur croisés (deux origines locales : `serve.py` + `nisma-ide`) : lancement,
  source préremplie, compilation, envoi `postMessage`, réception en aperçu verrouillé ; surfaces
  verrouillées refusées ; « Retour à l'éditeur NISMA » ; « Éditer en NetBioDyn » puis clic NISMA
  = avertissement ; NISMA rouvert seul → handoff ; jeton rejoué → message ; origine/nonce faux →
  ignorés ; popup bloqué → repli même onglet ; NISMA indisponible → bouton/erreur sans effet sur
  NetBioDyn.

## 8. Étapes proposées

| Étape | Contenu | Critère d'acceptation |
|---|---|---|
| **0** | Cette étude (v4) et ses schémas | accord sur les points du §9 |
| **1** | Protocole nominal : bouton NISMA + `nisma.json` dans NF ; `window.open` (nonce + source en fragment) ; NISMA : `/api/session-config`, lecture des paramètres, bandeau lié, « Envoyer vers NetBioDyn » ; `postMessage` ; NF décode, valide et charge (aperçu d'abord sans verrou si besoin) | en local sur deux ports, boucle NF → NISMA → NF complète sur un script ; refus silencieux des mauvaises origines/nonces |
| **2** | Verrou et état : `nismaSource`/`nismaOutdated` + tests ; verrou de l'aperçu (toutes les surfaces), bandeau et sorties ; confirmation de remplacement ; avertissement de source périmée ; `undoRedo.reset` | impossible d'éditer en aperçu ; simulation/affichage OK ; sauvegarde/relecture conserve source et drapeau ; avertissement au retour si source périmée, pas sinon |
| **3** | Repli serveur et cas autonomes : `/api/handoff` POST/GET + CORS + allowlists + TTL/usage unique ; repli même onglet/popup bloqué ; NISMA ouvert seul ; erreurs (jeton expiré/rejoué, NISMA indisponible) | chaque repli testé au navigateur sur deux origines ; aucun `fetch` vers une origine non configurée |
| **4** | Finition : docs/i18n/help des deux dépôts, tests complets (dont usage autonome étudiants), nettoyage, revue ; éventuel port EB (hors périmètre) | `./test.sh NF`, `./build.sh NF`, `dotnet build NISMA.sln` verts ; docs livrées avec le code |
| **5 (option)** | NISMA statique : `--export-static`, données JSON rendues, `nisma-config.json`, compilateur WASM + adaptateur, `app.js` adapté | dossier autonome testé hors ligne : compiler, enregistrer/réouvrir `.nbd2`, aide/tutoriels/exemples ; en lié, envoi `postMessage` ou repli fichier |

Ordre de grandeur : étapes 1–3 = NF ≈300–500 lignes Kotlin + audit du verrou, NISMA ≈150–250
lignes JS/C# + tests ; aucun compilateur à porter, aucun bundle en plus dans NetBioDyn. L'étape
5 optionnelle (statique) = NISMA ≈300–500 lignes C#/JS + POC WASM (taille, démarrage, corpus
d'or).

## 9. Points à trancher

1. **« Session liée »** : liaison technique par onglet/nonce + jeton (cette étude) ou session
   authentifiée par compte (pas d'auth aujourd'hui dans l'API NF : chantier distinct) ? Défaut :
   liaison technique, sans authentification.
2. **Nouvel onglet** (recommandé) ou même onglet ? Le repli jeton couvre les deux.
3. **URL de NISMA** dans `nisma.json` : quel déploiement (prod + dev) et quelles origines NF
   autoriser dans `Nisma:AllowedReturnOrigins` ?
4. **Sens unique** : aucun retour modèle → source NISMA (pas de décompilation) ; le retour à
   NISMA repart toujours de la source. Confirmer.
5. **Remplacement du modèle courant** : confirmation systématique quand il est non vide (proposé)
   ou remplacement direct ?
6. **EB** : champs `nismaSource`/`nismaOutdated` et bouton NISMA hors périmètre ; planifier ou
   documenter la perte.
7. **Stockage du handoff** : mémoire seule (proposé) ou fichier temporaire ?
8. **NISMA statique (option)** : à financer maintenant ou plus tard ? Si oui : hébergement cible
   et origines NF figées dans `nisma-config.json` ; `wasm-tools` déjà installé sur chouette.

## Annexe — options écartées

- **v1** (`1ad882c8`) : IDE NISMA intégré dans NetBioDyn (4e entrée du sélecteur, iframe plein
  écran) ; exigeait le compilateur C# dans le navigateur de NetBioDyn (port Kotlin ~4 500 lignes
  ou WebAssembly .NET). Écartée.
- **v3 (déploiement statique de NISMA)** : même interface en dossier autonome, compilateur dans
  le navigateur (WebAssembly .NET 8 de `NISMA_Lang`, données exemples/aide/tutoriels rendues en
  JSON au build). **Conservée comme option possible** (§3bis/§3ter, étape 5 optionnelle) ;
  `dotnet workload install wasm-tools` a réussi sur chouette (workload 8.0.34, SDK 8.0.427),
  ce qui ouvre la porte du POC WASM. L'intégration NetBioDyn, elle, passe par le service.
- **Serveur d'API intégré à NetBioDyn** : jamais retenu (NF reste statique).


## 11. Mise en œuvre (état au 19 décembre 2026)

Implémenté sur la branche `integration_nisma` (NF) et sur `master` (NISMA) : étapes 1 à 3 de
l'étude, soit le parcours nominal complet et ses garde-fous.

**NISMA (service)** — `NISMA_Ide/Program.cs` : `GET /api/session-config`, `POST /api/handoff`,
`GET /api/handoff/{id}` (CORS allowlisté, `no-store`, `Vary: Origin`, usage unique, TTL 10 min,
plafonds 200 jetons / 5 Mo modèle / 1 Mo source), origines lues dans
`Nisma:AllowedReturnOrigins` ou `NISMA_ALLOWED_RETURN_ORIGINS`. `app.js`/`index.html`/`app.css` :
lecture de la configuration, paramètres `from/nf_origin/nf_url/session`, source en fragment
`#source=` effacée de l'URL, bandeau de session liée, bouton **Envoyer vers NetBioDyn** actif
seulement quand la compilation correspond à la source, `postMessage` vers l'ouvrant ou repli
`/api/handoff` + ouverture de NetBioDyn avec le jeton, brouillon `nisma.ide.session.<nonce>`.
L'usage autonome et l'usage statique sont inchangés.

**NetBioDyn Forever** — `core` : `EntityModel.nismaSource` / `nismaOutdated` (absents par défaut,
sérialisés seulement s'ils existent ; test `NismaSourceTest`). `web` : `NismaSession.kt` (config
`nisma.json`, nonce `sessionStorage`, encodage base64url, écoute `message` avec contrôles
origine/fenêtre/type/version/nonce/tailles, paramètres de jeton) ; `ShowPage.kt` (bouton NISMA
masqué sans configuration, avertissement de source périmée, confirmation de remplacement,
bandeau verrouillé, `setNismaLocked`, réception `postMessage` et jeton) ; verrous propagés par
`ModelController.readOnly` (boutons d'ajout, variables, éditeurs, `simulationController.readOnly`,
`settingsController.readOnly`), `UndoRedoSupport.locked`, `SimulatorViewController.readOnly`
(dessin/pointerdown neutralisés, barre d'édition masquée, pan à la souris conservé), radios de
taille de grille désactivées ; `webroot/nisma.json` livré avec `http://localhost:5080/` (`e2eae7ea`) ; chaînes i18n EN/FR ;
aide `help.html` §19, README §4.19 et §9.4, `PROJECT_DOCUMENTATION.md` §8.4quater.

**Vérifications faites** : `./test.sh NF` → 658 tests, 0 échec (655 + 3) ; `./build.sh NF` vert ;
`curl` sur `/api/session-config`, `POST /api/handoff` (origine refusée / acceptée), `GET` jeton
(403 mauvaise origine, 200 avec CORS, 404 au second appel) ; navigateur : clic réel sur le bouton
NISMA (URL liée avec nonce, sans fragment si pas de source), bandeau et bouton d'envoi dans NISMA,
compilation d'un script (Jeu de la vie), envoi `postMessage` → modèle reçu et verrouillé dans
NetBioDyn (bandeau, Nouveau/Galerie/Import masqués, information du modèle et réglages désactivés,
Annuler/Rétablir désactivés, éditeurs et grille en lecture seule), retour vers NISMA avec source en
fragment rechargée et fragment effacé, déverrouillage par **Edit in NetBioDyn** avec confirmation,
renommage d'un agent → avertissement « NISMA source outdated » au clic NISMA, et parcours de repli
`/api/handoff` dans un onglet NISMA sans ouvrant puis ouverture d'une URL `from=nisma&handoff=…`
(confirmation de remplacement, réception, verrou). Le parcours `postMessage` a été validé après correction du bouton
NISMA (masqué par erreur), le parcours jeton après correction de l'en-tête `Content-Type` de
`Api.fetch`.

**Étape 4 — tests automatisés du protocole (livrée)** :

- **NISMA** : `NISMA_Ide/tests/verify_session.py` démarre le service sur un port libre avec une
  liste d'origines de test, puis vérifie `GET /api/session-config` (mode, normalisation des
  origines), `POST /api/handoff` (origine refusée, champs manquants, `nbd2` > 5 Mo, source > 1 Mo,
  origine cible avec barre finale), `GET /api/handoff/{id}` (Origin absent ou faux → 403, bonne
  origine → 200 + `Access-Control-Allow-Origin` exact + `Cache-Control: no-store` + `Vary: Origin`,
  contenu restitué, jeton consommé une seule fois, jeton inconnu → 404) et le plafond de 200 jetons
  vivants (429 puis place libérée). Résultat : 228 contrôles verts.
- **NF** : les règles du protocole sont sorties dans `core/.../nisma/NismaProtocol.kt` (`originOf`,
  `normalizeOrigin`, `isAllowedOrigin`, `acceptsModelPayload`, `acceptsHandoffResponse`,
  `base64UrlEncode`) et couvertes par `NismaProtocolTest` (6 tests JVM) : origines (ports par défaut,
  majuscules, IPv6, identifiants refusés), vecteurs base64url UTF-8, charge utile valide et rejets
  (type, version, nonce, origine, tailles), réponses de jeton (succès, session, tailles). La suite
  passe de 658 à **664 tests** verts. `NismaSession` consume ces règles sans les dupliquer.
- Le parcours navigateur complet (jeton puis `postMessage`, source en fragment décodée, verrou,
  confirmation de remplacement) a été rejoué après ce refactor. Il reste un parcours manuel
  (browser_use), pas encore un test Playwright versionné.

**Étape 5 — export statique (livrée)** : côté NISMA uniquement (aucun changement NetBioDyn).

- `NISMA_Wasm` (`browser-wasm`, hors solution, TFM choisie selon le SDK : `net8.0` sur SDK 8,
  `net9.0` sur SDK 9, `net10.0` sur SDK 10 via `-p:WasmTargetFramework=…`, surchargeable par
  `NISMA_WASM_TFM`) : `[JSExport] Program.Compile(script)`, même contrat JSON que `/api/compile`,
  mêmes `NISMA_Lang`/`NISMA_Core` (sources reprises car `NISMA_Lang` est un exe non
  self-contained), `TrimmerRootAssembly` sur `NISMA_Core` et `NISMA_Wasm` ; bundle `_framework/`
  4,6 Mo (mesuré sur SDK 8).
- `NISMA_Ide --export-static <dossier>` (`StaticExport.cs`) : copie `wwwroot` + `_framework/`,
  écrit `data/examples.json` (10 scripts), `help.json` (`GUIDE`/`LANGAGE`/`GLOSSAIRE`),
  `tutorials.json` + `tutorials/<id>.json`, `about.json`, `nisma-config.json`
  (`mode: "static"`, `allowedReturnOrigins`). `publish_static.sh` enchaîne publish WASM + export
  (prérequis `wasm-tools`).
- `app.js` : lecture de `nisma-config.json`, bascule `data/*.json` + `nisma-wasm.js` (import
  paresseux, `window.nismaStaticCompile`), compilation par `NISMA_Wasm.Program.Compile`, erreur
  de syntaxe et résumé inchangés ; en statique la session liée reste identique (source en
  fragment, nonce, bandeau, envoi) mais `postMessage` seulement — sans ouvrant le bouton d'envoi
  affiche « envoi impossible en mode statique : rouvrez NISMA depuis NetBioDyn ».
- Vérifications au navigateur : export autonome (exemples, Aide, Tutoriels, À propos, compilation
  sans erreur puis cas d'erreur ligne 2), **sortie identique au CLI (SHA-256) sur les 10
  `scripts/*.ni`**, session liée depuis NetBioDyn avec NISMA statique (bouton NISMA → onglet
  statique lié, compilation WASM ≈ 1,2 s, `postMessage` → modèle reçu et verrouillé dans NF),
  retour avec source en fragment (312 caractères décodés) et message d'envoi sans ouvrant.
  Mesures : dossier 4,9 Mo, gzip 1,78 Mo, démarrage ≈ 0,37 s, compilation ≈ 0,9–1,2 s.

**Liaison statique sans backend (29 décembre 2026)** : chemins relatifs (`nisma.json`,
`version.json`, `bugreport.json`, `index.html`) pour un hébergement sous sous-chemin ; repli de
retour statique côté PAUL et NF — même origine par `localStorage` (`handoff=local`), autre origine
par fragment `#nisma-handoff=<base64url(JSON)>` décodé par `NismaProtocol.base64UrlDecode` puis
`NismaSession.pendingHandoff` / `ShowPage.consumePendingNismaHandoff` (tailles et session
validées, fragment effacé). Vérifié : tests `NismaProtocolTest` (dont aller-retour base64url),
`:web:compileKotlinJs`, export statique réel de PAUL et parcours navigateur `postMessage`,
fragment et `localStorage`.

**Reste à faire** : rien de prévu dans l'étude (étapes 1–5 livrées). Le verrou couvre les contrôles
listés ci-dessus ; en dernier ressort, le garde-fou `if (!nismaLocked)` sur le canal
`ModelController -> page` empêche une modification issue d'un contrôle non désactivé d'atteindre le
modèle. Les parcours navigateur restent vérifiés à la main (browser_use), pas par Playwright.
