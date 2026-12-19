# Étude de faisabilité — deux applications séparées : NetBioDyn ↔ NISMA

Branche : `integration_nisma` (NF), étude du 18 décembre 2026, **version 2** (version 1
« IDE intégré dans NetBioDyn » : commit `1ad882c8`, conservée dans l'historique). Aucun code
de production n'est touché.

## 0. Verdict

**Option recommandée : deux applications séparées qui se parlent.** NetBioDyn Forever reste une
application statique ; NISMA reste son application ASP.NET avec son compilateur C#. Plus de
compilateur à porter en Kotlin ni à compiler en WebAssembly, plus d'iframe, plus de quatrième
mode d'expertise : un **bouton NISMA** dans NetBioDyn ouvre l'application NISMA dans un onglet
lié, et NISMA renvoie le modèle compilé par un **message `postMessage`** (cas nominal) ou par un
**jeton de transfert** lu sur le serveur NISMA (repli, et cas « NISMA ouvert seul »).

Ce que « session liée » veut dire techniquement ici, sans compte utilisateur : un **nonce** de
session créé par NetBioDyn (par onglet), transmis à NISMA au lancement, exigé en retour ; la
liaison vit dans le navigateur (relation onglet parent/enfant + nonce) et, pour le repli, dans
un enregistrement court (10 min, usage unique) sur le serveur NISMA. Si une session liée à un
**compte** (api.centyllion.com) est voulue, c'est un autre chantier : l'API actuelle de NF ne
fait que recherche/simulation, sans authentification.

Ce que cette option ne change pas : le verrouillage de la vue NetBioDyn après réception d'un
modèle NISMA, l'avertissement au retour vers NISMA après édition graphique, et le portage de la
source NISMA dans le `.nbd2` (`GrainModel.nismaSource` + `nismaOutdated`). Ces trois points
restent nécessaires et sont détaillés au §6.

Risques principaux, tous maîtrisables : disponibilité de l'application NISMA (bouton masqué si
non configurée, message si injoignable), CORS/origines à allowlister proprement des deux côtés,
et deux applications à versionner ensemble pour le protocole.

## 1. Demande et principe

- Dans NetBioDyn, un **bouton NISMA** (pas une quatrième entrée du sélecteur
  Débutant/Avancé/Expert) fait basculer l'utilisateur vers l'application NISMA, potentiellement
  déployée à une autre adresse, **dans une session liée** à la session NetBioDyn en cours.
- NISMA peut, en retour, **envoyer vers NetBioDyn un modèle compilé**.
- Les règles déjà exprimées tiennent : après compilation acceptée, la représentation NetBioDyn
  est présentée **verrouillée** ; éditer graphiquement coupe le lien avec la source NISMA, et y
  revenir **exige un avertissement**.

## 2. État des lieux utile à cette option

| Fait | Preuve dans le dépôt |
|---|---|
| NF est une SPA **statique** Kotlin/JS ; bundle 1,80 Mo ; `serve.py` sert des fichiers (plus 3 routes galerie et un proxy PHP) ; aucun backend d'exécution | `web/webroot/`, `serve.py`, `index.kt` |
| NF sauvegarde automatiquement le modèle courant dans `localStorage` (clé `"model"`, 25 ms de délai) et le restaure au chargement | `client/utils.kt` (`saveToStorage`, `loadFromStorage`, `decodeModelAndSimulation`) |
| NF n'a pas d'authentification : `Api(dbUrl = https://api.centyllion.com)` n'expose que recherche et `simulation/{id}` | `client/Api.kt`, `client/index.kt` |
| Un modèle `.nbd2` pèse **1 Ko à 120 Ko** sur les exemplaires mesurés (galerie : 1–120 Ko ; sorties NISMA : 1–105 Ko) ; une source `.ni` : 0,3–3,3 Ko (10 fichiers, 11,2 Ko au total) | `Gallery/*.nbd2`, `NISMA/scripts/*.ni` |
| NISMA est déjà une application **serveur** ASP.NET `net8.0` (`NISMA_Ide`) avec compilateur C# intégré ; interface vanilla JS/CSS de 46 Ko ; six `fetch('/api/…')` | `NISMA/NISMA_Ide/Program.cs`, `NISMA_Ide/wwwroot/` |
| NISMA n'a **aucune** notion de session, d'authentification ni d'utilisateur aujourd'hui ; `Program.cs` n'active pas CORS | `NISMA_Ide/Program.cs` |
| NF accepte des paramètres d'URL (`?mode=`, `?model=`), sait ouvrir un modèle distant par `fetch`, et décode un `.nbd2` par `decodeModelAndSimulation(...).migrated()` puis `diagnose(...)` | `page/ShowPage.kt`, `model/validation.kt` |
| Développement local : NF (`serve.py`, port 8081) et NISMA (`NISMA_Ide`, port 5080) → **origines différentes** (le port fait partie de l'origine) : le scénario croisé se teste sur une seule machine | `serve.py`, `NISMA_Ide/Program.cs` |

Conséquences : le compilateur reste où il est (serveur NISMA) ; le transfert de modèle ne doit
pas passer par l'URL (100 Ko de JSON → URL de plusieurs centaines de Ko, non fiable) ; la source
NISMA, elle, tient dans un fragment d'URL (≤ 3,3 Ko observés) ; la liaison de session doit être
explicite (nonce + relation d'onglet, ou jeton serveur).

## 3. Architecture cible

```
┌──────────────────────────────┐     ① clic « NISMA »              ┌───────────────────────────────┐
│  NetBioDyn Forever           │  window.open(url#source, nonce)    │  Application NISMA (ASP.NET)  │
│  statique (origine NF)       │ ────────────────────────────────► │  origine NS (ailleurs)        │
│  modèle courant (localStorage)│                                   │  éditeur + /api/compile (C#)  │
│  aperçu verrouillé / édition │ ◄──────────────────────────────── │  bouton « Envoyer vers        │
│  nismaSource, nismaOutdated  │   ② modèle compilé :              │   NetBioDyn »                 │
│                              │      postMessage à l'ouvrant       │  /api/handoff (repli)         │
│                              │      ou jeton de transfert         │                               │
└──────────────────────────────┘                                    └───────────────────────────────┘
```

- **Origines** : NF = `http://127.0.0.1:8081` en dev, le site statique en production ; NISMA =
  `http://127.0.0.1:5080` en dev, son propre déploiement en production. Les deux se configurent :
  NF connaît l'URL de NISMA (une seule origine autorisée), NISMA connaît la liste des origines NF
  autorisées à recevoir un modèle.
- **Aucune dépendance de build nouvelle** : NF reste Gradle/Kotlin/Node ; NISMA reste .NET.
- **Bouton NF masqué** si aucune URL NISMA n'est configurée : NetBioDyn fonctionne seul comme
  aujourd'hui. Si l'application NISMA est injoignable, le bouton ouvre l'URL et le navigateur
  affiche son erreur ; rien d'autre n'est cassé.

## 4. Le protocole de session liée

### 4.1 Lancement depuis NetBioDyn (NF → NISMA)

1. Au clic sur le bouton NISMA :
   - nonce de session : 16–24 octets aléatoires (`crypto.getRandomValues`), conservé dans
     `sessionStorage` de l'onglet NF (clé `nisma.session`) — il survit au rechargement de
     l'onglet NF, meurt avec lui ;
   - URL : `<nisma_base>/?from=netbiodyn&nf_origin=<origine encodée>&nf_url=<URL de retour encodée>&session=<nonce>#source=<base64url(UTF-8 de la source)>`
     - `nf_origin` et `nf_url` servent à NISMA pour les contrôles d'origine et l'adresse de
       retour ;
     - la **source** (si le modèle en porte une) passe dans le **fragment** `#source=…` : le
       fragment n'est pas envoyé au serveur, n'apparaît pas dans les journaux du serveur, et
       3,3 Ko de source au maximum est un format d'URL confortable ;
     - **le modèle compilé ne passe jamais dans une URL** (100 Ko mesurés) ;
   - ouverture par `window.open(url, 'nisma')` **sans `noopener`** (on garde `window.opener`),
     depuis le gestionnaire de clic. Si le navigateur refuse la fenêtre (`null` retourné), repli :
     navigation dans l'onglet courant (`location.href = url`) — la session NF est sauvée par le
     `localStorage`, mais il n'y a plus d'`opener` : le retour passera par le jeton serveur
     (§4.3).
2. À l'ouverture, NISMA :
   - valide `from=netbiodyn`, puis `nf_origin` contre **sa** liste d'origines autorisées (sinon
     elle ignore la liaison et se comporte comme une session autonome : pas d'envoi vers une
     origine inconnue) ;
   - décode `#source=` (base64url) dans l'éditeur, puis efface le fragment de l'URL
     (`history.replaceState`) pour qu'un rechargement ne réapplique pas une source périmée ;
   - affiche un bandeau « Session liée à NetBioDyn » et le bouton « Envoyer vers NetBioDyn » ;
   - conserve la source comme brouillon sous une clé propre à la session
     (`nisma.ide.session.<nonce>`) pour ne pas écraser le brouillon de la session autonome
     (`nisma.ide.source`).
3. Si le modèle NF n'a **pas** de source (modèle graphique ordinaire), le fragment est omis :
   NISMA s'ouvre vide (ou sur sa page d'accueil), sans charger le brouillon autonome ; la
   première compilation renvoie un modèle que NF remplacera après confirmation (§6.2).

### 4.2 Retour nominal : `postMessage` vers l'ouvrant

1. Dans NISMA, le bouton « Envoyer vers NetBioDyn » n'est actif que si :
   - une compilation a réussi, et
   - la source n'a pas changé depuis cette compilation (sinon il indique « recompiler »).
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
   - vérifie `event.origin === origine configurée de NISMA` **et** `event.source === nismaWindow`
     (la fenêtre ouverte), `data.type === 'nisma:model'`, `data.session === nonce` de
     `sessionStorage`, tailles bornées ;
   - sinon : ignore et journalise dans la console seulement ;
   - si le modèle courant diffère (ou n'est pas vide), demande confirmation du remplacement
     (§6.2) ; sinon charge directement ;
   - met le modèle reçu en **aperçu verrouillé** (§6), pose `nismaSource = source`,
     `nismaOutdated = false` ; le `.nbd2` est décodé par `decodeModelAndSimulation` + `migrated()`
     puis passé à `diagnose()` : refus si `Problem` bloquant, sinon aperçu.
4. NISMA affiche « Modèle envoyé à NetBioDyn » et propose de fermer son onglet
   (`window.close()`, autorisé pour une fenêtre ouverte par script) ; `window.opener.focus()`
   ramène l'utilisateur à NetBioDyn.
5. Cas où l'`opener` a disparu (onglet NF fermé ou rechargé, ou lancement par navigation dans le
   même onglet) : NISMA bascule automatiquement sur le **jeton de transfert** (§4.3).

### 4.3 Repli et session autonome : jeton de transfert côté NISMA

Nouveau sur le serveur NISMA (le seul endroit où de l'état supplémentaire est nécessaire) :

- `POST /api/handoff` (même origine que l'IDE) : corps
  `{ nbd2, source, summary, notes, session, target_origin }`. Le serveur vérifie que
  `target_origin` est dans sa liste d'origines NF autorisées, crée un identifiant aléatoire
  (≥ 128 bits, base64url) et mémorise l'enregistrement **en mémoire** :
  `{ id, nbd2, source, summary, notes, session, target_origin, créé, expire }` (TTL 10 min,
  usage unique, taille maximale ~5 Mo, petit plafond d'enregistrements). Réponse :
  `{ ok: true, id }`.
- `GET /api/handoff/<id>` (appelé par NetBioDyn, **CORS** `Access-Control-Allow-Origin`
  seulement pour une origine autorisée, `Vary: Origin`, `Cache-Control: no-store`, sans
  cookies) : rend l'enregistrement et le **supprime** (usage unique ; 404/410 si inconnu ou
  expiré). Pas d'`Access-Control-Allow-Credentials` : la capacité est le jeton.
- Côté IDE NISMA, si l'envoi par `postMessage` n'est pas possible : `POST /api/handoff`, puis
  ouverture de NetBioDyn à l'adresse
  `<nf_url>?from=nisma&handoff=<id>&nisma=<origine NISMA>&session=<nonce>`
  (nouvel onglet ; ou navigation si NISMA a été ouvert dans le même onglet). En session autonome
  (NISMA ouvert directement, sans paramètres NF), l'adresse de retour est l'URL par défaut
  configurée, toujours dans la liste autorisée.
- Côté NetBioDyn, au chargement avec ces paramètres :
  - vérifie que l'origine de `nisma=` est exactement l'origine configurée de NISMA (jamais
    d'appel `fetch` vers une origine venue de l'URL : protection contre une redirection vers un
    serveur tiers) ;
  - si un nonce existe dans `sessionStorage` pour cet onglet, il doit égaler `session` ;
  - appelle `fetch(<nisma_origin>/api/handoff/<id>, {cache: 'no-store'})`, puis efface les
    paramètres par `history.replaceState` (le jeton ne reste ni dans la barre d'adresse ni dans
    l'historique : on remplace l'entrée) ;
  - applique le même contrôle et le même chargement que §4.2 (confirmation de remplacement,
    `diagnose`, aperçu verrouillé).
- Si le jeton est déjà consommé (double chargement), NF affiche un message clair et ne change
  rien ; l'utilisateur relance l'envoi depuis NISMA.
- **Dernier repli, sans protocole** : NISMA « Enregistrer sous » (déjà en place) → NF « Import ».
  Le modèle arrive non lié (ni source, ni verrou) ; c'est le comportement actuel.

### 4.4 Pourquoi pas un modèle dans l'URL ou le partage de stockage

- URL : 100 Ko de `.nbd2` → fragmentation/encodage > 150 Ko ; au-delà des limites pratiques de
  l'historique et des intermédiaires. Réservé à la source (3,3 Ko max).
- `localStorage`/IndexedDB : par origine, illisibles depuis l'autre application.
- `BroadcastChannel` : limité à la même origine.
- `window.name` : n'est plus fiable entre origines sur les navigateurs modernes.
- Un compte partagé (api.centyllion.com) : l'API actuelle n'a pas d'authentification (voir §2) ;
  ce serait un chantier séparé. Le protocole ci-dessus n'en a pas besoin.

### 4.5 Onglet séparé ou même onglet

Recommandation : **nouvel onglet** (`window.open`, `opener` conservé). NetBioDyn garde son état
(mémoire, undo, simulation) pendant que NISMA est ouvert ; le `postMessage` est direct ; rien
n'est perdu si l'utilisateur ferme NISMA sans envoyer.

Le cas « même onglet » (navigation) est couvert par le repli §4.3 (le `localStorage` de NF
restaure le modèle au retour). Il n'est pas le cas nominal car il détruit l'état d'édition fin
et perd l'`opener`.

## 5. Modifications côté NISMA

- `NISMA_Ide/Program.cs` :
  - configuration `Nisma:AllowedReturnOrigins` (liste d'origines NF autorisées ; vide par défaut
    → aucune session liée n'est acceptée, le bouton « Envoyer vers NetBioDyn » reste réservé au
    repli fichier) ;
  - `POST /api/handoff` et `GET /api/handoff/{id}` (stockage mémoire, TTL, usage unique, plafond,
    CORS ciblé) ; même style que les `MapPost`/`MapGet` existants ;
  - pas de changement du compilateur ni des routes `/api/compile`, `/api/examples`, `/api/help`,
    `/api/tutorials`, `/api/about`.
- `NISMA_Ide/wwwroot/app.js` :
  - lecture des paramètres de lancement (`from`, `nf_origin`, `nf_url`, `session`) et du fragment
    `#source` ; validation de l'origine contre une donnée fournie par le serveur (ex. un champ
    dans l'index généré ou une route `/api/session-info`) ;
  - bandeau « Session liée à NetBioDyn », état lié en mémoire ;
  - bouton « Envoyer vers NetBioDyn » (visible/actif selon compilation valide et source non
    modifiée depuis), envoi `postMessage` puis repli handoff + ouverture/redirection NF ;
  - brouillon sous `nisma.ide.session.<nonce>` quand lié ; le brouillon autonome
    `nisma.ide.source` et « Enregistrer sous » restent inchangés ;
  - aide : `NISMA_Ide/README.md` (paramètres de lancement, session liée, configuration des
    origines, routes handoff).
- Tests : `verify_*.py` inchangés (le compilateur ne change pas) ; nouveaux tests serveur du
  handoff (TTL, usage unique, origine refusée, taille, CORS) ; test navigateur du `postMessage`.

## 6. Modifications côté NetBioDyn

### 6.1 Bouton, configuration, session

- Configuration statique `web/webroot/nisma.json` (à côté de `version.json`) :
  `{ "url": "https://…/" }`. Absent ou vide → bouton NISMA masqué. Changer l'URL ne demande pas
  de reconstruire le bundle.
- Bouton « NISMA » dans la barre d'outils de `ShowPage` (à côté de Tutoriel/Aide), avec infobulle
  et i18n fr/en ; icône à choisir dans la police FontAwesome déjà embarquée.
- Petit module client `NismaSession` (≈200–300 lignes) : nonce `sessionStorage`, construction de
  l'URL de lancement (fragment source), `window.open`, écouteur `message`, réception du jeton par
  `?from=nisma&handoff=…`, nettoyage d'URL, validations d'origine/nonce/forme, appels
  `diagnose`/décodage.
- Le bouton respecte les états de NF :
  - édition graphique normale : ouvre NISMA (source si présente) ;
  - aperçu verrouillé : ouvre NISMA avec la source (c'est le « retour à l'éditeur NISMA ») ;
  - **source périmée** (`nismaOutdated`) : avertissement modal avant d'ouvrir NISMA (§6.3).

### 6.2 Réception d'un modèle et remplacement

- Un modèle reçu par l'une des voies (§4.2/§4.3) :
  1. décode le `.nbd2` par `decodeModelAndSimulation` (échec → message, rien de changé) ;
  2. vérifie `diagnose(locale, width, height)` : un `Problem` bloquant → message et onglet
     Problèmes, le modèle courant n'est pas remplacé ;
  3. si le modèle courant n'est pas vide et diffère, **confirmation modale** : « Un modèle
     compilé dans NISMA arrive. Il remplacera le modèle courant. » Annuler = rien ne change (si le
     modèle venait d'un jeton, le jeton est déjà consommé ; l'utilisateur relance) ;
  4. accepté : `undoRedo.reset`, modèle posé, simulation remise à l'état initial, mode
     d'expertise requis (la vue est verrouillée, le sélecteur est masqué), `nismaSource` posé,
     `nismaOutdated = false` ;
  5. entrée dans l'**aperçu verrouillé** (§6.3) et message dans le journal.
- La compilation est « acceptée » au sens de la demande au moment de l'envoi (NISMA ne propose le
  bouton qu'après succès) ; NF refait sa propre validation pour ne jamais charger un modèle
  invalide.

### 6.3 États, verrouillage et avertissements

```
              ouvrir NISMA (source)                    envoi accepté
  Graphique ─────────────────────────►  (NISMA)  ─────────────────────►  Aperçu verrouillé
      ▲                                                                        │
      │  « Éditer en NetBioDyn » (déverrouille, nismaOutdated=true              │
      │   dès la 1re édition graphique)                                        │
      └──────────────────────────────────────────────────────────────◄──────────┘
              clic NISMA avec nismaOutdated → avertissement modal
              « Retour à l'éditeur NISMA » (nismaOutdated=false) : sans avertissement
```

- **Aperçu verrouillé** : le verrou recensé dans la version 1 de l'étude :
  `ModelController.readOnly` (aujourd'hui figé à `false`) devient un vrai drapeau relié à l'état,
  éditeurs d'explorateur, outils de grille et souris (`SimulationRunController`,
  `SimulatorViewController`), nom/description, réglages de simulation, Nouveau/Import/Galerie,
  undo/redo ; restent actifs Run/Step/Rewind/Stop/vitesse et la barre d'affichage (Property,
  Mask, Geometry) ; « Enregistrer sous » reste permis (il écrit `nismaSource`). Bandeau
  « Aperçu verrouillé d'un modèle NISMA » avec deux sorties : **« Retour à l'éditeur NISMA »**
  (ouvre NISMA avec la source, sans perte) et **« Éditer en NetBioDyn »** (déverrouille, après
  une confirmation brève qui annonce qu'éditer coupe le lien et qu'un retour à NISMA repartira
  de la source).
- **Après déverrouillage** : première édition graphique → `nismaOutdated = true`.
- **Clic NISMA avec `nismaOutdated`** : avertissement modal — « Ce modèle a été modifié en
  NetBioDyn après sa dernière compilation NISMA. Revenir à NISMA rouvre la source antérieure ;
  une compilation renvoyée remplacera le modèle actuel. » Boutons « Ouvrir NISMA » / « Annuler ».
  (Avec le nouvel onglet, NetBioDyn n'est pas détruit : annuler laisse tout en place, et
  l'utilisateur peut enregistrer son modèle graphique avant.)
- **Modèle sans source** (galerie, import, nouveau) : le bouton NISMA ouvre une session vide ;
  l'envoi d'un modèle remplace le modèle courant après la confirmation du §6.2.
- **Rechargement de NF** : le modèle revient de `localStorage` (source et drapeau compris). L'état
  « aperçu verrouillé » est transitoire : après rechargement on est en édition graphique
  normale, avec `nismaOutdated` tel qu'enregistré (avertissement au clic NISMA si vrai).
- **Fichier `.nbd2`** : `nismaSource` et `nismaOutdated` dans `GrainModel`
  (`@EncodeDefault(NEVER)`, omis s'ils sont nuls/faux) ; `PersistenceTest` aller-retour ;
  anciens fichiers inchangés ; lecteurs actuels tolérants (`ignoreUnknownKeys`) ; EB perdra ces
  champs à la réécriture tant qu'ils n'y sont pas portés (à noter dans `PORTAGE.md`).
- En aperçu verrouillé, le sélecteur de mode graphique est masqué (le modèle NISMA a souvent
  `expert = true` à cause des formules et actions : la mécanique existante `mode = Expert` forcée
  ne doit pas interférer avec le verrou ; à traiter explicitement dans `ShowPage.mode` /
  `modeSelect.disabled`).

## 7. Sécurité, vie privée, fonctionnement

- **Allowlists des deux côtés** : NF n'ouvre que son URL NISMA configurée et ne fait confiance
  qu'à cette origine ; NISMA n'accepte que `nf_origin`/`nf_url` de sa liste pour la liaison, le
  `postMessage` et le handoff. Aucune redirection ouverte, aucun `fetch` vers une origine venue
  d'un paramètre non vérifié.
- **postMessage** : `targetOrigin` exact côté envoi ; côté réception contrôle d'origine, de
  fenêtre source, de type, de nonce, de taille avant de décoder le JSON. Jamais de `eval`.
- **Jeton de transfert** : ≥ 128 bits aléatoires, usage unique, TTL 10 min, plafond taille et
  nombre, en mémoire (perdu au redémarrage de NISMA — acceptable), CORS limité, pas de cookie,
  pas de journalisation du contenu. Le jeton est une capacité éphémère, pas une identité.
- **Données** : le script est déjà envoyé au serveur NISMA pour compiler ; le handoff y stocke
  temporairement le modèle compilé (même niveau de confiance). La voie `postMessage` ne stocke
  rien côté serveur.
- **HTTPS** en production des deux côtés (contenu mixte bloqué sinon) ; en dev, deux ports
  locaux suffisent à tester le caractère cross-origin.
- **Indisponibilité** : bouton masqué si non configuré ; erreur du navigateur si NISMA est
  arrêté ; NF ne dépend d'aucune route NISMA pour fonctionner.

## 8. Documentation, i18n et tests

- NF : nouvelles clés `english.kt` **et** `french.kt` (bouton NISMA, bandeau verrouillé, boutons
  de sortie, avertissement de source périmée, message de remplacement, erreurs de réception) ;
  `web/webroot/help.html` (section « NISMA »), aide contextuelle/infobulles, `README.md`,
  `PROJECT_DOCUMENTATION.md`, `PORTAGE.md` ; ce document mis à jour.
- NISMA : `NISMA_Ide/README.md` (paramètres de lancement, session liée, bouton d'envoi,
  configuration des origines, routes handoff) ; aide NISMA en ligne inchangée.
- Tests NF : `PersistenceTest` (champs NISMA) ; logique d'état/session séparée de la page si
  possible (tests JVM) ; `./test.sh NF`, `./build.sh NF`.
- Tests NISMA : tests du handoff (usage unique, TTL, origine refusée, taille, CORS) ; build
  `dotnet build NISMA.sln` ; `verify_*.py` inchangés.
- Tests navigateur croisés (deux origines locales : `serve.py` + `nisma-ide`) : lancement,
  source préremplie, compilation, envoi `postMessage`, réception en aperçu verrouillé ; chaque
  surface verrouillée refusée ; « Retour à l'éditeur NISMA » ; « Éditer en NetBioDyn » puis clic
  NISMA = avertissement ; onglet NISMA rouvert seul → handoff ; jeton rejoué → message ;
  origine/nonce faux → ignorés ; popup bloqué → repli même onglet.

## 9. Étapes proposées

| Étape | Contenu | Critère d'acceptation |
|---|---|---|
| **0** | Cette étude (version 2) | accord sur les points du §10 |
| **1** | Protocole nominal : bouton NISMA + `nisma.json` dans NF ; `window.open` avec nonce + source en fragment ; NISMA lit les paramètres, affiche le bandeau lié et « Envoyer vers NetBioDyn » ; `postMessage` ; NF décode, valide et charge le modèle (aperçu d'abord sans verrou si besoin) | en local sur deux ports, boucle NF → NISMA → NF complète sur un script ; refus silencieux des mauvaises origines/nonces |
| **2** | Verrou et état : `nismaSource`/`nismaOutdated` + tests ; verrou de l'aperçu (toutes les surfaces), bandeau et sorties ; confirmation de remplacement ; avertissement de source périmée ; `undoRedo.reset` | impossible d'éditer en aperçu ; simulation et affichage OK ; sauvegarde/relecture conserve source et drapeau ; retour NISMA sans avertissement si source à jour, avec avertissement sinon |
| **3** | Repli serveur et cas autonomes : `/api/handoff` POST/GET + CORS + allowlists + TTL/usage unique ; repli même onglet/popup bloqué ; NISMA ouvert seul ; erreurs (jeton expiré/rejoué, NISMA indisponible) | chaque repli testé au navigateur sur deux origines ; aucun `fetch` vers une origine non configurée |
| **4** | Finition : docs/i18n/help des deux dépôts, tests complets, nettoyage, revue ; éventuel port EB (hors périmètre initial) | `./test.sh NF`, `./build.sh NF`, `dotnet build NISMA.sln` verts ; docs livrées avec le code |

Ordre de grandeur : étapes 1–3 = le gros du travail (NF : ≈300–500 lignes Kotlin + audit du
verrou ; NISMA : ≈150–250 lignes JS/C# + tests) ; pas de port de compilateur, pas de bundle
supplémentaire dans NetBioDyn.

## 10. Points à trancher

1. **« Session liée »** : liaison technique par onglet/nonce + jeton (cette étude) ou session
   authentifiée par compte (api.centyllion.com n'a pas d'authentification aujourd'hui : ce
   serait un chantier distinct) ? Par défaut : liaison technique.
2. **Nouvel onglet** (recommandé) ou même onglet pour l'ouverture de NISMA ? Le repli handoff
   couvre les deux.
3. **URL de NISMA** : un seul déploiement connu par build de NF (`nisma.json`) ; quelles
   origines NF NISMA doit-il autoriser (prod + local dev) ?
4. **Sens unique** : aucun retour modèle → source NISMA (pas de décompilation) ; le retour à
   NISMA repart toujours de la source. Confirmer que c'est le comportement attendu.
5. **Remplacement du modèle courant** à la réception : confirmation systématique quand le modèle
   courant est non vide (proposé) ou remplacement direct ?
6. **EB** : les champs `nismaSource`/`nismaOutdated` et le bouton NISMA ne sont pas portés dans
   cette étude ; à planifier ou documenter la perte de champs.
7. **Stockage du handoff** : mémoire seule (perdu au redémarrage de NISMA) ou fichier temporaire ?
   Mémoire proposée.

## Annexe — version 1 écartée (intégration de l'IDE dans NF)

La version 1 concluait qu'il fallait embarquer l'IDE dans NetBioDyn : 4e entrée du sélecteur,
iframe plein écran, et surtout exécuter le compilateur C# dans un navigateur sans serveur (port
Kotlin de ~4 500 lignes, avec duplication à maintenir, ou compilation WebAssembly .NET 8 avec
workload `wasm-tools` non installé et bundle à mesurer). L'option « deux applications » retenue
ici supprime ces deux difficultés : le compilateur reste sur son serveur NISMA, et NetBioDyn
n'ajoute qu'un bouton, un protocole de liaison et la réception d'un modèle. Le travail de
l'application NISMA existante (interface, compilation, documentation) est réutilisé tel quel.
Les points de verrouillage, d'avertissement et de persistance (`nismaSource`, `nismaOutdated`)
étudiés en version 1 restent valables et sont repris au §6.
