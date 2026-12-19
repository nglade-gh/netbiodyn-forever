# Étude de faisabilité — intégrer l'IDE NISMA à NetBioDyn Forever

Branche : `integration_nisma` (NF). Étude du 18 décembre 2026, sur `main` = `fde3d791`.
Aucun code de production n'est modifié par cette étude ; elle fixe le périmètre, les
contraintes réelles du dépôt, les choix techniques et les étapes.

## 0. Verdict

**Faisable**, avec un seul point dur : **où tourne le compilateur NISMA**. L'application
NetBioDyn Forever est un site statique Kotlin/JS (aucun serveur d'exécution), alors que le
compilateur NISMA est du C# `net8.0`. Deux voies sérieuses existent — port Kotlin ou
compilation du C# en WebAssembly — et aucune ne se tranche sur parole : **l'étape 1 est un
spike qui les mesure** (taille, démarrage, build), avec des critères Go/No-Go écrits en §3.

Le reste est du travail d'architecture et d'état, sans inconnue majeure :

- l'IDE NISMA est une interface vanilla JS/CSS sans dépendance (46 Ko) dont les six `fetch`
  vers `/api/*` deviennent un pont local ; elle s'affiche en plein écran isolée dans une
  `iframe` même origine ;
- les modes : le sélecteur passe à quatre entrées, mais **NISMA n'est pas une quatrième
  `ExpertiseMode`** (47 usages, comparaisons `!= Beginner` / `== Expert`) ; c'est un état
  d'écran (`EditScreen` : graphique ou NISMA) qui garde le mode graphique en mémoire ;
- le verrouillage de la vue NetBioDyn et l'avertissement de retour sont un automate d'états
  à quatre états, persisté par un champ `nismaSource` ajouté à `GrainModel` ;
- les surfaces à verrouiller sont connues (éditeurs, outils de grille, réglages, nom, undo) ;
  le mécanisme `readOnly` existe déjà dans les contrôleurs mais `ModelController` le force à
  `false` aujourd'hui — il faut le brancher et auditer les surfaces qui l'ignorent.

## 1. Ce qui est demandé

1. Un quatrième mode, **NISMA**, en plus de Débutant / Avancé / Expert. Choisi, l'IDE remplace
   **la totalité de l'écran**.
2. Un modèle « en conception » : quand la compilation NISMA est **acceptée**, l'utilisateur peut
   basculer vers sa **représentation NetBioDyn actuelle, verrouillée**.
3. S'il déverrouille et édite graphiquement en NetBioDyn classique, **revenir à NISMA demande un
   avertissement** (les deux écritures ne sont pas réversibles l'une dans l'autre).
4. Travail par étapes ; la première livraison est cette étude.

Hors périmètre de cette étude : portage EB (l'étude se fait dans NF ; EB suivra si le principe
est validé), refonte du langage NISMA, co-édition temps réel.

## 2. État des lieux (mesuré dans les dépôts)

### 2.1 NetBioDyn Forever — application statique

- Point d'entrée : `web/src/jsMain/kotlin/com/centyllion/client/index.kt` crée `ShowPage` et
  l'attache à `.cent-main`. Le bundle produit fait **1,80 Mo** (`centyllion.js`), copié vers
  `web/webroot/js/centyllion/` par la tâche Gradle `syncJs` (fichier gitignoré, transporté par
  le rsync de synchronisation).
- Service : `serve.py` est un serveur **statique** (plus trois routes de galerie et un proxy PHP
  pour le site) ; il n'y a pas de backend pour compiler. Le mode « appeler une API NISMA sur un
  serveur » n'est donc pas disponible dans la distribution (pas d'API, hors-ligne, un seul
  artefact statique).
- `ShowPage` (`web/.../page/ShowPage.kt`, 628 lignes) porte : `model: ModelAndSimulation`
  (observable), `mode: ExpertiseMode`, `modeSelect`, `container` (colonnes : barre de titre et
  outils, puis `ModelController`), l'import/export `.nbd2`, `saveAs`, la persistance
  `localStorage` (`saveToStorage`/`loadFromStorage`), l'undo/redo (`UndoRedoSupport`), les
  paramètres d'URL (`?mode=`, `?model=`), les tutoriels et le tour de première connexion.
- `ExpertiseMode` (`client/ExpertiseMode.kt`) : trois valeurs et des prédicats
  (`showsFields = this != Beginner`, `showsModifiers = this == Expert`…). **47 occurrences dans
  12 fichiers** ; l'ajouter comme quatrième valeur ferait passer toutes ces conditions par un
  état qui n'est pas un niveau d'expertise. À éviter (voir §4).
- `ModelController` (1 654 lignes) construit l'explorateur, la simulation, les courbes,
  l'édition ; il détient `SimulationRunController` (807 lignes : boucle de simulation, barre de
  lecture, outils d'édition de grille, barre d'affichage) et `SimulatorViewController` (rendu
  canvas, édition souris de la grille).
- Verrouillage existant : les contrôleurs dérivent d'une base avec `readOnly`
  (`client/controller/utils/utils.kt`, `Controller.readOnly`, caché des boutons de suppression)
  et les éditeurs le relaient (`editorController?.readOnly = this.readOnly` dans
  `ModelController`). Mais `ModelController.readOnly` est **figé à `false`** (lignes 202-205) et
  les offres « + » des listes, les outils de grille et les réglages de simulation ne consultent
  pas ce drapeau. Le verrouillage demande donc un audit complet (§6).
- Modèle : `GrainModel` (`core/.../model/model.kt`) énumère les champs sérialisés, tous
  `@EncodeDefault(NEVER)` quand ils sont optionnels (`measures`, `geometries`, `exports`,
  `variables`…). Le décodeur est `netbiodynJson` (`client/utils.kt`) avec
  `ignoreUnknownKeys = true` ; l'entrée standard est
  `decodeFromString<ModelAndSimulation>(texte).migrated()`. La validation est
  `GrainModel.diagnose(locale, width, height)` (`core/.../validation.kt`) : chaque `Problem`
  porte un `warning` (non bloquant ou bloquant).
- Tests : noyau JVM (`core/src/commonTest`, 655 tests via `Centyllion/test.sh NF`) ; les tests
  JS existent mais sont désactivés par défaut (`-PenableJsTests=true` demande Chrome). Il n'y a
  pas de test d'interface.

### 2.2 NISMA — IDE et compilateur

- Compilateur `NISMA_Lang` : C# `net8.0`, **aucune dépendance NuGet**.
  `Lexer.cs` 313 l., `Syntax.cs` 245 l., `Literals.cs` 275 l., `Parser.cs` 1 660 l.,
  `Compiler.cs` 1 710 l., `ProcessSyntax.cs` 53 l. = **4 256 lignes** ; `Program.cs` (92 l.) est
  la façade CLI.
- Modèle cible `NISMA_Core` : **3 236 lignes** (dont `JsonUtils.cs` 587 l. écrit le `.nbd2` avec
  `System.Text.Json`) ; le format produit est exactement celui que lit NF (NF le décode avec
  `netbiodynJson` ; les tests de ce dépôt le vérifient : `verify_turing.py`,
  `verify_mass_geom2.py`, etc.).
- IDE `NISMA_Ide` : ASP.NET Core, interface dans `wwwroot` — `index.html` 4,1 Ko, `app.js`
  27,7 Ko (≈730 lignes), `app.css` 12,3 Ko — **vanilla JS, aucune dépendance** : surlignage
  lexical, onglets résumé / `.nbd2` / problèmes / aide, tutoriels, exemples, enregistrement
  « Enregistrer sous » (File System Access), persistance `localStorage`, « à propos ».
- Contrat des routes appelées par `app.js` (six `fetch`) : `POST /api/compile`
  (`{script}` → `{ok, nbd2, notes, summary}` ou `{ok:false, error:{line, message}}`),
  `GET /api/examples` (scripts `*.ni`), `GET /api/help` (LANGAGE/GUIDE/GLOSSAIRE rendus en
  HTML), `GET /api/tutorials` et `/api/tutorials/{id}`, `GET /api/about`. Les documents sont
  lus sur le disque du dépôt NISMA ; rien n'est recopié dans `wwwroot`.
- Documents et exemples à embarquer si l'IDE doit rester complet : `LANGAGE.md`, `GUIDE.md`,
  `GLOSSAIRE.md`, 6 tutoriels, `scripts/*.ni` (10 scripts, dont `turing.ni` et
  `mass_geom2.ni`) — 3 544 lignes de markdown au total.
- L'`app.js` appelle `fetch('/api/…')` et `app.css` style `html, body` : il faut isoler le CSS
  (iframe) et brancher un pont à la place des `fetch` (§4).

## 3. Le verrou : faire tourner le compilateur dans le navigateur

NF n'a pas de serveur d'exécution (§2.1). Trois voies :

### Option A — porter le compilateur en Kotlin

- Port de `Lexer` + `Syntax` + `Literals` + `Parser` + `Compiler` : ~4 250 lignes C# → Kotlin
  (estimé 4 000–4 500 lignes). `NISMA_Core` n'est pas forcément à porter : le port peut
  construire les objets `com.centyllion.model` de NF et laisser `kotlinx.serialization` écrire
  le `.nbd2`, ce qui supprime `JsonUtils.cs` et garantit le format lu par NF. Sinon, émission
  JSON directe avec les mêmes clés. À trancher au démarrage de l'étape 2.
- Un module Gradle dédié `:nisma` (multiplateforme `jvm` + `js`, comme `:core`) ou un paquet
  `com.centyllion.nisma` dans `:core` : le compilateur est testable en JVM avec les tests
  existants (`core/src/commonTest`, JUnit), sans navigateur.
- Conformité : le corpus d'or existe déjà (les 10 `scripts/*.ni` compilés par le CLI C# en
  `.nbd2`) ; un script compare la sortie C# de référence et celle du port (égalité structurelle
  du JSON, messages d'erreur et numéros de ligne sur des cas fautifs). Ce contrôle doit être
  relancé **à chaque changement du langage dans l'un ou l'autre dépôt**.
- Avantages : bundle inchangé (~1,8 Mo), pas de nouveau runtime, pas de nouvelle dépendance de
  build, exécution synchrone immédiate (quelques ms pour un script), testable hors navigateur,
  débogage Kotlin commun avec le reste de NF.
- Coût : **deux compilateurs à maintenir** (C# dans NISMA, Kotlin dans NF). C'est le vrai
  risque : toute évolution du langage doit être portée deux fois, et la dérive n'est visible
  que si le corpus d'or est exécuté. Mitigation : script de conformité dans les deux dépôts.

### Option B — compiler `NISMA_Lang` en WebAssembly (.NET 8)

- `NISMA_Lang` est déjà un modèle C# autonome ; un petit projet d'exposition `[JSExport]`
  (une fonction `compile(script) -> JSON`) publié en `-r browser-wasm` donne un
  `_framework/` statique chargé à la demande par JS (`dotnet.js`, `dotnet.wasm`, les
  assemblies). `NISMA_Core`/`System.Text.Json` sont compatibles WASM ; l'invariance de
  globalisation (`DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1`, déjà utilisée ici pour le CLI)
  évite ICU.
- État de l'outillage constaté : SDK .NET **8.0.427** présent ; `dotnet workload list` :
  **aucun workload installé** ; `dotnet workload search wasm` liste `wasm-tools` ; le dépôt NuGet
  est joignable depuis cette machine. Installer `wasm-tools` modifie le SDK partagé
  (`/workspace/dotnet`) : c'est une décision à prendre, pas un prérequis acquis.
- Le build de NF doit alors produire/recopier `_framework/` dans `web/webroot/nisma/` (tâche
  Gradle déléguée à un script) : une dépendance de build supplémentaire (SDK .NET + workload)
  sur chaque machine ou CI, à documenter et à tester. Les artefacts générés sont volumineux
  (ordre de grandeur : plusieurs Mo, **à mesurer**) ; chargement paresseux à l'ouverture du
  mode NISMA pour ne pas peser sur le démarrage de NetBioDyn ; démarrage du runtime WASM
  attendu entre quelques centaines de ms et ~1 s.
- Avantages : **une seule source du compilateur** (le C# de NISMA), donc pas de dérive, et
  l'IDE NISMA (JS) réutilise le contrat `/api/compile` presque tel quel derrière un pont.
- Coût/risques : dépendance de chaîne d'outils, poids du bundle et temps de démarrage à
  mesurer, interop strings/erreurs, politique de build (avec ou sans artefact précompilé
  versionné), discipline de version entre le compilateur C# et NF.

### Option C — garder le serveur NISMA (iframe/API distante)

- Écartée pour la distribution : NF est servi statiquement (`serve.py`, site statique) ; une
  API exigerait un serveur toujours en ligne, casserait le hors-ligne et ajouterait un
  déploiement. Retenue seulement si l'on renonçait au mode « un seul paquet statique ».

### Décision (étape 1, spike borné)

1. **POC de l'option B** dans un projet jetable : exposer `compile`, publier en `browser-wasm`
   (après installation du workload ou dans un `DOTNET_ROOT` de travail), charger dans une page,
   appeler et compiler `scripts/turing.ni` ; mesurer taille totale du `_framework/`, taille
   compressée, temps de démarrage et temps de compilation.
2. Critères Go : sortie identique au CLI C# ; bundle ≤ ~5 Mo compressé ; démarrage ≤ 1 s ;
   build reproductible par un script documenté. Sinon : **No-Go → Option A** (dont on aura
   vérifié au même moment la faisabilité par un petit port pilote du lexer/parser sur un
   script, pour confirmer l'ordre de grandeur de l'effort).
3. Le résultat du spike est consigné et fixe la voie pour les étapes suivantes. Tant que la
   voie n'est pas tranchée, aucune ligne de l'intégration UI ne dépend de ce choix (le pont
   `compile(source) -> réponse` est le même).

## 4. Intégration de l'interface

### 4.1 Quatrième entrée du sélecteur sans quatrième `ExpertiseMode`

Le sélecteur (`modeSelect` dans `ShowPage`, options construites depuis
`ExpertiseMode.entries`) reçoit une quatrième option « NISMA ». En interne, `ShowPage` garde
`mode` (expertise graphique) inchangé et ajoute un état d'écran :

```
enum class EditScreen { Graphical, Nisma }
var screen: EditScreen
```

- Sélectionner « NISMA » : mémorise le mode graphique courant, bascule `screen = Nisma`.
  Les 47 usages de `ExpertiseMode` restent valides et ne voient jamais l'état NISMA.
- Sélectionner Débutant/Avancé/Expert depuis l'écran NISMA : bascule `screen = Graphical` et
  applique l'expertise (avec la règle existante `requiredMode`/`onModeRefused`).
- `?mode=nisma` et le stockage `localStorage` : même traitement.
- Le sélecteur doit exister **à l'intérieur** de l'écran NISMA pour en sortir (voir 4.2) ;
  sinon l'utilisateur est prisonnier de l'IDE.

### 4.2 Écran NISMA plein écran

- L'IDE NISMA est repris comme ressource statique de NF, sous `web/webroot/nisma/` :
  `index.html`, `app.js`, `app.css`, plus les données des routes (`examples.json`, aide et
  tutoriels rendus en HTML au build, ou rendus à la volée par le port Kotlin/WASM). Le code
  NISMA reste la source : un script de copie (avec la mention de l'origine) reporte les
  fichiers et les documents ; aucune copie divergente n'est maintenue à la main.
- **Isolation : `iframe` même origine** remplissant tout l'écran (`position: fixed; inset: 0`
  ou hôte plein cadre). Raison : `app.css` stylise `html`, `body` et `*` ; l'iframe isole sans
  préfixer 800 lignes de CSS. Le JS NISMA reste quasi intact : les six `fetch('/api/…')` sont
  remplacés par des appels au pont exposé par le parent (même origine : `window.parent.nisma…`)
  ou par un petit routeur JS local dans l'iframe qui appelle `window.nismaHost`.
- Le pont fournit : `compile(script)`, `examples()`, `help()`, `tutorials()`,
  `tutorial(id)`, `about()`. Côté NF, `compile` appelle le compilateur embarqué (option A ou B)
  et rend le même contrat JSON que `/api/compile` ; les autres viennent des ressources
  statiques embarquées.
- L'en-tête NISMA reçoit deux contrôles hôtes : le sélecteur de mode à quatre entrées
  (retour Débutant/Avancé/Expert) et, quand une compilation est acceptée, le bouton
  « Afficher dans NetBioDyn » (§5). Tant que rsync/iframe ne sont pas en place, l'écran NISMA
  peut être testé seul avec `serve.py` pointant sur un webroot contenant `nisma/`.
- Avant d'afficher l'écran NISMA : arrêter la boucle de simulation
  (`SimulationRunController.stop()`), fermer les couches tutoriel/dialogues le cas échéant,
  et de la même façon arrêter la simulation au retour. Les écouteurs globaux (clic document
  pour les listes, raccourcis) doivent être neutralisés pendant l'écran NISMA.
- **Alternative écartée au premier temps** (à garder en réserve si l'iframe pose problème) :
  réécrire l'IDE en composants Bulma/Kotlin. Plus coûteux (~800–1 000 lignes Kotlin + CSS) et
  fait diverger l'IDE de celui du dépôt NISMA.

## 5. Automate d'états, vérité et persistance

### 5.1 Quatre états

```
                 choisir NISMA (source vide ou modèle sans source)
  Graphique ────────────────────────────────────────────────────► NismaEditing
      ▲                                                               │
      │ « Éditer en NetBioDyn »  (déverrouille, marque la             │ compilation acceptée
      │ source périmée dès la 1re édition)                            ▼
      │                                                      NismaPreview
      └───── avertissement : « Revenir à NISMA ? » ◄──── (NetBioDyn verrouillé)
             accepter = recompiler la source et abandonner       │      ▲
             les modifications graphiques / annuler              │      │ « Afficher dans NetBioDyn »
                                                                 └──────┘  « Retour à l'éditeur NISMA »
```

| État | Écran | Modèle | Édition | Sorties |
|---|---|---|---|---|
| `NismaEditing` | IDE NISMA plein écran | dernier modèle compilé accepté (ou modèle courant avant toute compilation) | source `.ni` | compiler ; vers Débutant/Avancé/Expert (si le modèle n'a plus de source vivante) |
| `NismaPreview` | NF classique, verrouillé | modèle issu de la dernière compilation acceptée | interdite | « Retour à l'éditeur NISMA » (sans perte) ; « Éditer en NetBioDyn » (déverrouille) |
| `Graphique` | NF classique | modèle édité graphiquement | permise | choisir NISMA → avertissement si la source existe et que le modèle a été édité |
| (chargement) | NF classique | modèle importé/galerie | permise | si `nismaSource` présent : proposer NISMA (source à jour) |

Règles :

1. **Compilation acceptée** = le compilateur répond `ok`, le `.nbd2` se décode dans NF
   (`netbiodynJson`, `migrated()`), et `GrainModel.diagnose(locale, width, height)` ne rend
   aucun `Problem` non-`warning`. Alors seulement `lastCompiledModel` est mis à jour, le
   bouton « Afficher dans NetBioDyn » s'active, et le résumé de l'IDE affiche agents,
   comportements, cellules, notes.
2. Source modifiée après la dernière compilation acceptée : l'aperçu reste sur le dernier
   modèle compilé, le bouton indique qu'une recompilation est nécessaire (pas de bascule
   silencieuse sur un modèle périmé).
3. `NismaPreview → NismaEditing` : la source est intacte, aucune perte, aucun avertissement.
4. `NismaPreview → Graphique` (« Éditer en NetBioDyn ») : confirmation brève (l'édition
   graphique coupe le lien avec la source NISMA ; revenir à NISMA exigera de recompiler et
   d'abandonner ces modifications), puis déverrouillage.
5. `Graphique → NismaEditing` quand le modèle courant diffère de `lastCompiledModel` (ou dès
   qu'une édition graphique a eu lieu après le déverrouillage) : **avertissement modal** :
   « Le modèle a été modifié en NetBioDyn. Revenir à l'éditeur NISMA rechargera la source et
   remplacera le modèle courant ; les modifications graphiques seront perdues. » Boutons
   « Revenir à NISMA (remplacer le modèle) » / « Annuler ». Accepter remet `nismaSource` dans
   l'éditeur et recompile immédiatement (le modèle devient celui de la source).
6. Modèle sans source (galerie, import ordinaire, nouveau modèle) → choisir NISMA ouvre un
   éditeur vide (ou un exemple) ; la première compilation acceptée pose
   `nismaSource = source` sur le modèle. Aucun avertissement de perte, mais la confirmation
   que compiler remplace le modèle courant s'il n'est pas vide.
7. Enregistrer le `.nbd2` depuis la vue verrouillée ou graphique écrit `nismaSource` s'il est
   présent ; rouvrir le fichier dans NF retrouve la source et peut rouvrir en mode NISMA sans
   avertissement si elle n'est pas périmée.
8. Undo/redo : la compilation acceptée est une nouvelle référence
   (`undoRedo.reset`) ; en `NismaPreview` les boutons sont désactivés. Une fois déverrouillé,
   chaque édition graphique marque la source périmée (première édition seulement).

### 5.2 Persistance de la source

- **Champ `GrainModel.nismaSource: String? = null`**, `@EncodeDefault(NEVER)` : absent des
  fichiers qui n'en ont pas, les lecteurs actuels l'ignorent (`ignoreUnknownKeys = true`),
  les anciens fichiers se lisent sans changement. Nécessite un test de round-trip dans
  `PersistenceTest` (aller-retour avec et sans source) et un contrôle `diagnose` (pas de
  contrainte).
- Un drapeau de péremption : soit un champ `nismaOutdated: Boolean = false`
  (`@EncodeDefault(NEVER)`), soit la dérivation « source présente && modèle issu d'une édition
  graphique ». Le drapeau sérialisé survit à l'enregistrement et à la réouverture (un fichier
  enregistré après édition graphique doit avertir à la prochaine ouverture en NISMA) ; c'est
  la solution recommandée. Elle se remet à `false` à chaque compilation acceptée.
- Alternative plus simple (source effacée au déverrouillage) : aucune ambiguïté, mais
  réouvrir un fichier après édition graphique ne propose plus la source. Rejetée par défaut ;
  à trancher avec l'utilisateur.
- Conséquence EB : un `.nbd2` écrit par NF avec ces champs puis édité dans EB perdra la source
  (EB ignore la clé inconnue et réécrit sans elle). À porter dans EB dans un lot ultérieur,
  et à signaler dans `PORTAGE.md`.
- La source de l'éditeur (brouillon en cours avant compilation) reste aussi dans
  `localStorage` sous une clé propre au mode NISMA intégré (comme `nisma.ide.source`
  aujourd'hui), pour ne pas perdre un brouillon au rechargement.

## 6. Verrouiller la vue NetBioDyn

`NismaPreview` doit être une vue **de lecture et de simulation**, pas d'édition. Surfaces
recensées dans le code :

| Surface | Fichier | Aujourd'hui | À faire pour verrouiller |
|---|---|---|---|
| Éditeurs de la colonne d'édition (agents, comportements, champs, modificateurs, mesures, géométries, exports, variables) | `ModelController.kt` | `editorController.readOnly = readOnly` mais `ModelController.readOnly` figé `false` ; les éditeurs respectent `readOnly` (champs, listes, suppressions) | `ModelController.readOnly` devient un observable relié à l'état de page ; auditer chaque éditeur pour les boutons « + », ajouts, glisser, sélecteurs |
| Suppression dans l'explorateur | `controller/utils/utils.kt` (hide si `readOnly`) | déjà conditionné | vérifier les listes et leurs boutons « + » (non testés) |
| Nom et description du modèle | `ShowPage` (`modelName`, `modelDescription`, `modelInfoButton`) | éditables | `readOnly`/désactiver |
| Outils d'édition de la grille (Fill, Copy, Cut, Paste, Stencil, Erase, Deselect) et clic de dessin | `SimulationRunController`, `SimulatorViewController` | actifs | drapeau `editable` : ignorer les actions, griser la barre d'édition |
| Réglages de simulation (graine, plan de mise à jour, grille, etc.) | `SimulationRunController`/`SimulationSettingsController` | éditables | verrouiller |
| Nouveau / Import / Galerie | `ShowPage` | actifs | désactiver ou avertir « vue verrouillée » |
| Undo / Redo | `UndoRedoSupport` | actifs | désactiver |
| Sélecteur de mode | `ShowPage.modeSelect` | libre | en verrouillé : masqué ou remplacé par les deux sorties explicites |
| Lecture : Run, Step, Rewind, Stop, vitesse, barre d'affichage (Property, Mask, Geometry) | `SimulationRunController` | actifs | **restent actifs** (c'est le but de l'aperçu) |
| Enregistrer sous | `ShowPage.saveAs` | actif | reste actif (écrit `nismaSource`), c'est le seul enregistrement possible tant que verrouillé |

La barre de titre ajoute un bandeau d'état (« Aperçu NetBioDyn d'un modèle NISMA —
verrouillé ») avec les deux boutons de sortie. Un garde-fou double est recommandé : les
contrôles grisés **et** un refus dans les fonctions de mutation si un chemin clavier ou
programmatique est oublié.

## 7. Documentation, aide et i18n (dans le lot, pas après)

- Nouvelles chaînes dans `i18n/english.kt` **et** `i18n/french.kt` : entrée « NISMA » du
  sélecteur, vue verrouillée, bouton « Afficher dans NetBioDyn », « Éditer en NetBioDyn »,
  avertissement de retour, résumés d'erreur ; vérifier les clés par script avant commit.
- `web/webroot/help.html` : nouvelle section « NISMA » (sélection du mode, écran NISMA,
  aperçu verrouillé, retour et avertissement) ; aide contextuelle des contrôles (infobulles) ;
  `README.md` et `PROJECT_DOCUMENTATION.md` ; `PORTAGE.md` (champ `nismaSource`).
- Les documents NISMA embarqués (LANGAGE, GUIDE, GLOSSAIRE, tutoriels, exemples) restent ceux
  du dépôt NISMA ; le script de copie s'exécute au build d'intégration. L'aide NISMA affichée
  dans l'IDE est donc exactement celle du dépôt NISMA au moment de la copie (à dater dans le
  bundle, comme `version.json`).

## 8. Tests et critères d'acceptation par étape

- Compilateur (option retenue) : corpus d'or (10 scripts + cas d'erreur) comparé au CLI C# ;
  test exécuté par `test.sh NF` (ou script dédié appelé avant chaque commit de l'un ou l'autre
  dépôt).
- Noyau : `PersistenceTest` avec `nismaSource`/`nismaOutdated` (présent/absent, relecture,
  anciens fichiers) ; `./test.sh NF` vert ; `./build.sh NF` vert.
- Automate d'états : tests JVM sur la logique d'état si elle est séparée de la page
  (transitions autorisées, avertissement obligatoire après édition graphique, source périmée).
- Navigateur (vérification manuelle guidée puis scriptée au besoin sur `serve.py`) :
  - Bascule Débutant/Avancé/Expert → NISMA → retour : écran plein, simulation arrêtée,
    aucun état résiduel ;
  - compilation erreur (ligne surlignée, onglet Problèmes) puis compilation valide (résumé) ;
  - bouton « Afficher dans NetBioDyn » seulement après compilation acceptée ; vue verrouillée :
    tenter chaque surface d'édition (nom, agent, comportement, grille, réglage, undo,
    import) ; la simulation, le pas et l'affichage fonctionnent ;
  - « Retour à l'éditeur NISMA » sans perte ; « Éditer en NetBioDyn » puis retour NISMA :
    avertissement, accepter remplace le modèle, annuler ne change rien ;
  - enregistrer/recharger un `.nbd2` avec source : rouvre en NISMA sans avertissement ;
    après édition graphique + enregistrement : avertissement à la réouverture ;
  - modèle de galerie sans source : NISMA proposé, compilation remplace le modèle après
    confirmation.
- Documentation : `help.html`, README, i18n, aide contextuelle présents dans le même lot.

## 9. Risques et points à trancher

1. **Voie compilateur** (A/B) : décidée par le spike de l'étape 1. En B : taille, démarrage,
   dépendance de build (workload `wasm-tools`, SDK .NET sur les machines/CI). En A :
   duplication et dérive — le corpus d'or doit être exécuté dans les deux dépôts.
2. **Périmètre du verrou** : la liste du §6 est un recensement par grep, pas un audit exhaustif
   des chemins d'édition programmatiques ; l'étape 3 doit inclure un essai de chaque surface.
3. **Signification exacte de l'avertissement de retour** : remplacer le modèle graphique par
   la recompilation de la source (proposé) ou l'inverse (ignorer la source) ? À confirmer par
   l'utilisateur ; par défaut, la source est la référence et les modifications graphiques sont
   abandonnées après confirmation explicite.
4. **Source de vérité en édition NISMA** : le modèle compilé vit dans NF, la source dans
   l'IDE ; ils ne sont égaux que juste après une compilation acceptée. Les bandeaux doivent le
   dire (bouton « Afficher » désactivé ou libellé « recompiler »).
5. **Documents et exemples NISMA dans NF** : copie au build depuis un checkout NISMA frère
   (chemin configurable) ou copie versionnée dans `web/webroot/nisma/` ; à trancher à
   l'étape 2 (recommandation : script de copie au build, artefacts non versionnés comme le
   bundle JS).
6. **EB** : champ `nismaSource` et verrou à porter plus tard (ou documenter la perte) ; pas
   dans cette étude.
7. **Taille du dépôt et du rsync** : ajouter `_framework/` (option B) ou les documents
   embarqués augmente le transfert `sync_from_chouette.sh` ; à mesurer à l'étape 1/2.

## 10. Étapes proposées

| Étape | Contenu | Sortie / critère d'acceptation |
|---|---|---|
| **0** | Cette étude | relecture et accord sur les choix par défaut (§9) |
| **1** | Spike compilateur : POC WASM (mesures) ; si No-Go, port pilote Kotlin (lexer/parser sur un script) et estimation confirmée | décision A/B argumentée, consignée dans ce fichier ; rien d'autre modifié |
| **2** | Écran NISMA plein écran : 4e entrée du sélecteur, état d'écran, iframe + pont, compilation réelle dans NF, erreurs/résumé ; documents et exemples embarqués | compiler un script dans NF et voir le résumé ; basculer vers NetBioDyn et revenir sans perte |
| **3** | Compilation acceptée → modèle NF (decode, migrate, diagnose) ; champ `nismaSource`/`nismaOutdated` + tests ; vue verrouillée de bout en bout (verrou sur toutes les surfaces du §6, bandeau, boutons de sortie) | impossible d'éditer en verrouillé ; simulation/affichage OK ; sauvegarde/relecture conserve la source |
| **4** | « Éditer en NetBioDyn », avertissement de retour à NISMA, source périmée, réouverture d'un fichier avec source, modèles sans source | automate d'états complet vérifié au navigateur (scénarios §8) |
| **5** | Finition : i18n FR/EN, `help.html`, README/PROJECT_DOCUMENTATION/PORTAGE, test du corpus d'or dans la porte de test, nettoyage, revue | `./test.sh NF`, `./build.sh NF` verts ; documentation livrée avec le code |

Ordres de grandeur (à confirmer à l'étape 1) : étapes 2–4 = le gros du travail UI/état
(quelques centaines de lignes Kotlin + reprise de l'IDE NISMA et de son pont) ; étape 1 =
un à deux jours de spike ; en option A, le port du compilateur (~4 500 lignes) domine l'effort
total et se découperait en sous-étapes (lexer, parser, compilateur, conformité).
