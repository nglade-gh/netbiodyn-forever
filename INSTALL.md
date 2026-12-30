# INSTALL — installer, compiler, configurer, lancer et déployer NetBioDyn Forever + NISMA

Document opérationnel pour la pile **NetBioDyn Forever** (SPA statique Kotlin/JS) et **NISMA**
(service ASP.NET de compilation NISMA, ou export statique WASM), avec la session liée entre les
deux. Il s'adresse à un humain comme à une IA qui doit exécuter l'installation complète.


> **Document commun aux deux dépôts.** Ce fichier existe à l'identique dans
> `NISMA/INSTALL.md` et dans `Centyllion/NetBioDyn_Forever/INSTALL.md` : chaque dépôt étant
> cloné séparément, l'IA qui déploie l'un doit pouvoir lire toutes les instructions de l'autre
> sans dépendre de fichiers restés hors git. Toute correction doit être reportée dans les deux
> copies.

## Où sont les dépôts, les modèles et les scripts non versionnés

Arborescence de travail attendue (les chemins ci-dessous sont ceux du workspace ; adapter la
base `~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators` ou
`/workspace/Prog/Simulateurs/NetBioDyn_Simulators` à la machine) :

```
NetBioDyn_Simulators/
├── NISMA/                              # dépôt git NISMA (branche de travail : solveurs)
├── Centyllion/NetBioDyn_Forever/       # dépôt git NetBioDyn Forever (branche main)
│   └── NetBioDyn_Models/               # modèles et projets NISMA/PAUL, versionnés dans ce dépôt
├── Centyllion/test.sh, build.sh…       # enveloppes de développement, hors dépôt
└── INSTALL.md                          # copie racine hors git (facultative)
```

- Depuis le dépôt **NISMA** (`cwd = NISMA/`) : workspace = `..`, NetBioDyn Forever =
  `../Centyllion/NetBioDyn_Forever`, modèles = `../Centyllion/NetBioDyn_Forever/NetBioDyn_Models`.
- Depuis le dépôt **NetBioDyn Forever** (`cwd = Centyllion/NetBioDyn_Forever/`) : workspace =
  `../..`, NISMA = `../../NISMA`, modèles = `NetBioDyn_Models` (dans le dépôt).
- Les commandes de ce document sont écrites depuis la racine du workspace (elles commencent
  souvent par `cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/...`). Depuis un dépôt,
  faire d'abord `cd` vers le workspace ou utiliser les chemins relatifs ci-dessus.
- `NetBioDyn_Models/` (projets, exemples NISMA, `Old_Models/`, `captures/`, `exports/`,
  `galerie/`) est désormais **versionné dans le dépôt NetBioDyn Forever** : un clone ou un `git
  pull` le fournit ; l'ancien dossier à la racine du workspace n'est plus nécessaire.
- Les scripts `Centyllion/test.sh` et `Centyllion/build.sh` et le script racine `launch.sh` ne
  sont pas versionnés. S'ils manquent, utiliser les commandes Gradle/.NET directes données en
  §3.2 et §6.1.1, ou les scripts versionnés `NISMA/launch.sh`,
  `Centyllion/NetBioDyn_Forever/launch.sh` et `NISMA/publish_static.sh`.
- Clones neufs : `git clone https://github.com/nglade-gh/netbiodyn-forever.git
  Centyllion/NetBioDyn_Forever` et `git clone https://github.com/nglade-gh/NISMA.git NISMA`
  (`git -C NISMA checkout solveurs`).

## Prompt de déploiement (à lire et appliquer avant toute action)

Tu es l'agent chargé de déployer **NetBioDyn Forever** et **NISMA**. Tu travailles sur le dépôt
réel et tu suis `INSTALL.md` ; une valeur d'exemple entre `<...>` doit être remplacée par une
information réelle, jamais inventée. Si une URL, un chemin serveur, un identifiant ou un secret
manque, arrête-toi et demande-le à l'utilisateur.

1. **Vérifie l'état réel avant d'agir** : lis `CONTINUATION.md`, puis dans chaque dépôt
   (`NetBioDyn_Forever`, `NISMA`, `Endless_Bloom`) exécute `git branch --show-current`,
   `git log --oneline -1` et `git status --short`. Ne te fie pas à une SHA citée dans un document.
   Vérifie les prérequis (`java -version`, `node --version`, `python3 --version`, `dotnet --version`,
   `php -v`) avant toute installation.
2. **Respecte l'architecture** : La Forge Éducation ne sert que des fichiers statiques (GitLab
   Pages, aucun PHP ni backend) ; le signalement de bugs et sa console admin sont un service PHP
   séparé sur VirtuLab, avec données privées hors racine web ; NISMA est déployé sur VirtuLab
   (service ASP.NET ou export statique). Ne tente jamais de déployer `report.php`/`admin.php` sur
   La Forge, et ne mets aucun secret dans `bugreport.json`, `nisma.json`, `appsettings.json` ou
   un fichier versionné. **Cas « les deux sur La Forge Éducation, sans backend » : suivre §6.3**
   (co-déploiement statique PAUL + NF) : pas d'assistant IA pour PAUL, pas de `/api/handoff`, pas
   de PHP ; lier uniquement par `nisma.json` + `allowedReturnOrigins` exacte, `postMessage` et
   repli fragment d'URL.
3. **Deux constructions NISMA** : la construction publique pour VirtuLab est
   `dotnet build NISMA.sln -c Release -p:NismaAssistant=false` (valeur par défaut) : **aucune
   route `/api/assistant*`** ni onglet Assistant. La construction standalone personnelle
   (`-p:NismaAssistant=true`) n'est pas destinée au VirtuLab public ; son endpoint IA reste
   inactif sans `NISMA_ASSISTANT_URL`/`NISMA_ASSISTANT_MODEL` et sa clé reste côté serveur.
4. **Configuration du signalement** : `public/bugreport.json` (côté NF) et
   `web/webroot/bugreport.json` (local) doivent contenir **deux URLs absolues http(s)**,
   `reportUrl` et `adminUrl`. Vérifie le backend avant de conclure :
   `GET <reportUrl>?health=1` avec l'en-tête `Origin` exact de NF doit répondre `200` et
   `{"ok":true,"service":"netbiodyn-bugreport"}` (CORS autorisé, `config.json` avec au moins un
   administrateur, dossier de stockage inscriptible). Sinon l'interface affiche « Cette
   fonctionnalité n'est pas encore active » : ne livre pas une configuration non vérifiée.
   Déclare l'origine exacte de NF dans `allowed_origins`/`BUGREPORT_ALLOWED_ORIGINS` côté PHP.
5. **Configuration NISMA** : `public/nisma.json` (ou `web/webroot/nisma.json`) contient
   `{"url":"https://…/"}` avec une URL absolue http(s) et une barre finale si l'application est
   dans un sous-chemin. Si le fichier manque ou est invalide, le bouton NISMA reste visible en
   modes Avancé/Expert mais affiche la fenêtre « Cette fonctionnalité n'est pas encore active ».
   Déclare l'origine exacte de NF dans `NISMA_ALLOWED_RETURN_ORIGINS` (ou
   `Nisma:AllowedReturnOrigins`) côté NISMA.
6. **Ne jamais écraser une configuration existante lors d'une mise à jour** :
   `nisma.json` et `bugreport.json` sont des fichiers d'instance. Avant toute écriture, fais une
   sauvegarde datée (`cp fichier fichier.bak-AAAAMMJJ-contexte`) et compare avec l'existant. Les
   archives de release (`tools/make_release_zip.py`, `Endless_Bloom/tools/version_deployment.py`),
   `sync_from_chouette.sh` et les exemples `rsync` de ce document excluent déjà ces deux fichiers ;
   si tu utilises un autre `rsync --delete`, ajoute `--exclude='bugreport.json'
   --exclude='nisma.json'`. Ne supprime jamais le dossier privé du service PHP
   (`config.json`, `reports/`, `rate/`, `salt.txt`) : sauvegarde-le avant mise à jour
   (`tar czf ...`) et restaure-le si besoin.
7. **Vérifie avant de déclarer terminé** : build et tests réels (`./test.sh NF` et, si NISMA est
   touché, `dotnet build NISMA.sln` + tests adaptés), `GET /<forge>/bugreport.json` et
   `/<forge>/nisma.json`, précontrôle et `POST` réels vers VirtuLab, sonde `health=1`, `curl
   /api/health` et `/api/session-config` pour NISMA, et parcours navigateur sur la page publiée
   (boutons Signaler un bug, Admin, NISMA editor). Un code HTTP ou un `systemctl start` seul n'est
   pas une preuve. Ne rapporte que des sorties réellement observées ; en cas de blocage, nomme
   l'obstacle précis et l'information minimale manquante.

---

> 🤖 **ENCART IA — contrat de travail avant toute action**
>
> 1. Lire d'abord `CONTINUATION.md` à la racine du workspace (état réel, décisions, dernières SHA)
>    et vérifier sur disque : `git log --oneline -1`, `git status --short`, `git branch --show-current`
>    dans chaque dépôt. Une SHA citée dans un document est indicative : seul l'état réel fait foi.
> 2. Ne jamais inventer une sortie, un test vert, un fichier écrit ou une URL. Toute affirmation
>    s'appuie sur une commande exécutée et relue.
> 3. Aucune action destructive sans accord explicite (`reset --hard`, `clean -fd`, suppression de
>    dossier de données, force-push). Avant d'éditer une configuration ou un document d'état :
>    sauvegarde datée (`cp fichier fichier.bak-AAAAMMJJ-contexte`).
> 4. Ne pas pousser depuis `chouette` (pas d'identifiants GitHub sur cette machine : la synchro
>    et le push se font depuis le PC de l'utilisateur via `sync_from_chouette.sh`).
> 5. Ne jamais afficher ni committer de secret (clés, jetons, sel, mot de passe, `.bugreport-local`).
> 6. Après toute modification de code : tests et build réels, journal lu, documentation mise à jour
>    dans le même mouvement (`README`, `PROJECT_DOCUMENTATION`, aide, ce fichier si l'installation
>    change).
> 7. Le rapport final est court, en français : ce qui a été fait, fichiers modifiés, commandes
>    exécutées et résultats réels, limites restantes.

État de référence (27 décembre 2026 ; **à revérifier par `git log` et `git status`**) :

- `Centyllion/NetBioDyn_Forever` — branche `main` : SPA statique, signalement/console sur
  VirtuLab, fonctionnalités inactives sans backend vérifié, 719 tests noyau (`./test.sh NF`).
- `NISMA` — branche de travail `solveurs` : service ASP.NET/export statique, constructions
  publique (`NismaAssistant=false`) et standalone avec endpoint IA optionnel ; vérifier la
  branche réellement déployée sur le serveur.
- `Centyllion/Endless_Bloom` — branche `main`, hors périmètre NISMA ; porte l'outil
  `tools/version_deployment.py` qui archive aussi NetBioDyn Forever.
- Dépôts : NF `https://github.com/nglade-gh/netbiodyn-forever.git`, NISMA
  `https://github.com/nglade-gh/NISMA.git`, EB `https://github.com/nglade-gh/centyllion-app-EH.git`.

---

## 0. Architecture en une page

```
La Forge Éducation (site statique, aucun backend)        VirtuLab (backend, PHP / ASP.NET)
  NetBioDyn Forever (public/ = web/webroot)                report.php  ◄── POST JSON + CORS
    index.html, js/centyllion/centyllion.js, Gallery/       admin.php   (console à part)
    nisma.json      ──► URL publique de NISMA                données privées hors racine web
    bugreport.json  ──► URLs report.php + admin.php        NISMA (service ASP.NET ou statique)
    bouton « Signaler un bug » / « Admin »  ──────────────►      ▲
    bouton « NISMA editor » (fenêtre liée)  ─────────────────────┘  postMessage / jeton
        ▲
        └──────────── modèle compilé + source .ni ◄───────────────
```

- **NF** : SPA statique (`web/webroot`, bundle `js/centyllion/centyllion.js`). Aucun backend
  d'exécution sur La Forge ; `serve.py` n'est qu'un serveur de développement. Les URLs des
  services externes sont dans `nisma.json` (NISMA) et `bugreport.json` (signalement/admin).
- **Signalement de bug et console admin** : service PHP séparé sur VirtuLab
  (`tools/bugreport/`), avec données privées hors racine web, CORS allowlisté sur l'origine
  de La Forge. La console admin (`admin.php`) est une page à part, ouverte par le bouton
  **Admin** ou directement dans le navigateur.
- **NISMA** a trois usages (détail : `Centyllion/NetBioDyn_Forever/INTEGRATION_NISMA.md`) :
  1. **lié à NetBioDyn** — session liée sans authentification (nonce par onglet, source dans le
     fragment `#source=`, retour par `postMessage`, repli par jeton `/api/handoff` en service) ;
  2. **autonome sur serveur** — même service, URL nue, utilisable sans NetBioDyn (étudiants) ;
  3. **statique (option)** — dossier autonome sans serveur applicatif, compilation par
     `NISMA_Wasm` (WebAssembly .NET 8/9/10), données JSON générées à l'export ; session liée par
     `postMessage` uniquement.
- **Aucune authentification NISMA** : la confiance repose sur l'origine allowlistée côté NISMA,
  le nonce d'onglet et le caractère éphémère du jeton (mémoire, TTL 10 min, usage unique).

---

## 1. Prérequis

| Outil | Version / rôle | Vérification |
|---|---|---|
| Linux (Ubuntu testée) + shell POSIX | | `uname -a` |
| Git | clone, branches, hooks | `git --version` |
| Python 3 | `serve.py`, tests `verify_session.py`, `http.server` | `python3 --version` (≥ 3.10) |
| PHP 8 (CLI) | service de signalement local (`serve.py`) et déploiement VirtuLab | `php -v` |
| JDK 21 | Gradle 8.11 / Kotlin 2.1 / tests noyau | `java -version` |
| Node.js | webpack Kotlin/JS (Gradle utilise le Node système, `download = false`) | `node --version` (≥ 18) |
| SDK .NET | 8.0 minimum ; 8, 9 ou 10 acceptés. Service : cible `net8.0` | `dotnet --version` |
| Workload `wasm-tools` | **seulement** pour l'export statique NISMA | `dotnet workload list` |
| Navigateur | Chrome/Chromium de préférence (File System Access pour « Enregistrer sous »/« Save As » ; repli Blob/download sinon) | |
| SSH vers `chouette` | synchro du poste de travail (optionnel en déploiement neuf) | `ssh -o BatchMode=yes chouette true` |
| Ports locaux | 5080 (NISMA service), 8080 (NISMA statique), 8081 (NF) | `ss -ltnp` |

Installations (Debian/Ubuntu, adaptées à ta distribution) :

```bash
sudo apt-get install -y git python3 openjdk-21-jdk nodejs npm
# SDK .NET 8/9/10 : paquet Microsoft ou script officiel (https://dot.net)
dotnet workload install wasm-tools        # seulement si tu publies l'export statique NISMA
```

> 🤖 **ENCART IA — dépendances**
>
> - Vérifier chaque outil avec sa commande de version AVANT d'installer quoi que ce soit ; ne pas
>   réinstaller un outil déjà présent. Ne pas changer la version de Java/Node/.NET sans raison :
>   le projet est validé sur JDK 21, Node ≥ 18, SDK 8 (`chouette`) et 10 (PC utilisateur).
> - Sur SDK 9/10, `dotnet workload install wasm-tools` installe le workload de la version du SDK ;
>   `publish_static.sh` choisit la TFM correspondante (`net8.0`/`net9.0`/`net10.0`). Le workload
>   `wasm-tools-net8` n'est nécessaire que pour forcer `NISMA_WASM_TFM=net8.0`.
> - Réseau : le premier build Gradle (Maven Central) et le premier build .NET (NuGet) peuvent
>   demander le réseau. Ensuite `test.sh`/`build.sh` utilisent `--offline` : un cache Gradle
>   incomplet se répare par un `./gradlew … --console=plain` **sans** `--offline` (voir §8).
> - Les avertissements `NU1900` (« index NuGet de vulnérabilité indisponible ») sont normaux hors
>   ligne et sans effet sur les binaires.

---

## 2. Récupérer / mettre à jour le code

### 2.1 Poste de travail synchronisé avec chouette (cas nominal)

Tout le workspace vit dans `~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/` (sur
`chouette` : `/workspace/Prog/Simulateurs/NetBioDyn_Simulators/`). La synchro est un rsync miroir
avec avance de branches git et push.

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators
./sync_from_chouette.sh --push
```

Comportement :

- `NetBioDyn_Forever` (défaut `NF_BRANCH=main`, `NF_PUSH_BRANCH=main`), `Endless_Bloom` (`EB_BRANCH=main`),
  `NISMA` (`NISMA_BRANCH=solveurs`), `NetBioDyn_Design` : la branche attendue est vérifiée des deux
  côtés, l'arbre local doit être propre, puis fast-forward depuis `chouette` et push sur `origin`
  (sans `--push` : pas de push).
- **Branche de fonctionnalité** : donner les deux variables, sinon le script pousse `HEAD` dans
  `origin/main` :
  `NF_BRANCH=ma-branche NF_PUSH_BRANCH=ma-branche EB_BRANCH=main ./sync_from_chouette.sh --push`.
- **Dépôt local sale** : `git -C <dépôt> stash push -u -m "avant-sync"` puis relancer.
- **Hook `pre-push`** (local au PC, non synchronisé) : `.git/hooks/pre-push` refuse toute branche
  hors `ALLOWED="main mesure"`. Étendre la ligne (jamais supprimer le hook), par exemple
  `ALLOWED="main mesure integration_nisma"`, puis vérifier `grep ALLOWED .git/hooks/pre-push`.
- `.bugreport-local/` est exclu du rsync (secrets locaux, fichiers `600`). Le script sur chouette
  contient déjà l'exclusion ; sur une copie ancienne, forcer une fois :
  `RSYNC_EXTRA="--exclude=.bugreport-local" ./sync_from_chouette.sh --push`.

### 2.2 Installation neuve depuis GitHub

```bash
mkdir -p ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators
git clone https://github.com/nglade-gh/netbiodyn-forever.git Centyllion/NetBioDyn_Forever
git clone https://github.com/nglade-gh/NISMA.git NISMA
git -C NISMA checkout solveurs          # branche de travail NISMA
# optionnel, hors NISMA :
git clone https://github.com/nglade-gh/centyllion-app-EH.git Centyllion/Endless_Bloom
```

Les modèles de référence (`NetBioDyn_Models/`, dont `Old_Models/` lu par `ReactionTrajectoryTest`)
sont versionnés dans le dépôt **NetBioDyn Forever** : ils arrivent avec le clone ou le `git pull`,
aucune copie `scp` n'est nécessaire.

> 🤖 **ENCART IA — git et synchronisation**
>
> - Sur le PC : toujours vérifier `git status --short` avant `sync_from_chouette.sh`. Un arbre sale
>   fait échouer la synchro : stash (jamais `checkout --` ni `reset --hard` sans accord).
> - Sur `chouette` : ne jamais pousser ; ne pas laisser d'arbre sale (le script refuse la synchro
>   si `chouette` est sale). Committer proprement, message en français, puis laisser
>   l'utilisateur synchroniser depuis son PC.
> - Une synchro interrompue par une erreur de permission rsync ne copie pas tout : lire le message,
>   corriger (`RSYNC_EXTRA="--exclude=.bugreport-local"`), relancer, puis vérifier
>   `git -C <dépôt> status --short` et `git log --oneline -1`.
> - `NetBioDyn_Models/` est suivi par git dans le dépôt NF : la synchro le met à jour comme le
>   reste du dépôt. Un ancien dossier `NetBioDyn_Models/` resté à la racine du workspace est
>   ignoré par PAUL/NISMA (le dossier du dépôt NF est prioritaire).

---

## 3. Compiler

### 3.1 NISMA (service + tests)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/NISMA
DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1 dotnet build NISMA.sln
python3 NISMA_Ide/tests/verify_session.py      # 228 contrôles attendus
```

- Attendu : `Build succeeded`, 0 erreur (les 4 warnings `NU1900` hors ligne sont normaux).
- `verify_session.py` démarre `NISMA_Ide/bin/Debug/net8.0/nisma-ide.dll` sur un port libre avec
  des origines de test et exerce `session-config`, `POST/GET handoff`, refus d'origine, plafonds,
  CORS, usage unique et le plafond de 200 jetons. Il exige un build préalable.

### 3.2 NetBioDyn Forever (tests + bundle web)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/Centyllion
./test.sh NF        # suite noyau complète : 719 tests attendus
./build.sh NF       # :core:jvmTest + :web:jsBrowserProductionWebpack + :web:syncJs
```

- Si `Centyllion/test.sh` ou `Centyllion/build.sh` sont absents (dépôt seul), lancer les tâches
  Gradle directement depuis `Centyllion/NetBioDyn_Forever` (les scripts ne sont que des
  enveloppes `--offline` autour de ces commandes) :
  ```bash
  cd Centyllion/NetBioDyn_Forever
  ./gradlew --offline :core:jvmTest --console=plain
  ./gradlew --offline :core:jvmTest :web:jsBrowserProductionWebpack :web:syncJs --console=plain
  ```
- Le build écrit `Centyllion/NetBioDyn_Forever/web/webroot/js/centyllion/centyllion.js` et
  `web/webroot/version.json`. `web/webroot/nisma.json` n'est pas modifié par le build.
- **Premier build sur un poste** : si Gradle échoue sur `No cached version available for offline
  mode` (`kotlinx-serialization-json-jvm:1.6.3`, `kotlinx-serialization-core-jvm:1.6.3`,
  `uuid-jvm:0.8.2`, etc.), remplir le cache une fois en ligne :
  ```bash
  cd Centyllion/NetBioDyn_Forever
  ./gradlew :core:jvmTest --console=plain
  cd .. && ./test.sh NF && ./build.sh NF
  ```
- Options utiles : `./test.sh NF diff` (classes liées aux fichiers modifiés), `./test.sh NF classes
  PersistenceTest ActionTest`, `./build.sh NF :core:jvmTest` (tâches explicites).

### 3.3 NISMA — export statique (optionnel, à la place du service)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/NISMA
./publish_static.sh dist/static "http://localhost:8081"
```

- Produit `NISMA/dist/static/` : `index.html`, `app.css`, `app.js`, `nisma-wasm.js`,
  `_framework/` (runtime .NET + compilateur WASM), `data/examples.json`, `data/help.json`,
  `data/tutorials.json` + `data/tutorials/<id>.json`, `data/about.json`, `nisma-config.json`.
- Le 2ᵉ argument (ou `NISMA_ALLOWED_RETURN_ORIGINS`) est la liste des origines NetBioDyn autorisées
  à recevoir le modèle par `postMessage` (séparées par des virgules). En statique, pas de jeton.
- `publish_static.sh` publie d'abord `NISMA_Wasm` dans la TFM du SDK installé puis appelle
  `NISMA_Ide --export-static` avec le `_framework` de cette TFM ; un chemin relatif de destination
  est résolu depuis le répertoire d'appel. Sortie attendue :
  `== compilateur NISMA_Wasm (Release, browser-wasm, net10.0)` → `Export statique NISMA : …/NISMA/dist/static`
  → `OK export statique`.
- Mesures de référence (SDK 8, `net8.0`, 19 décembre 2026) : 4,9 Mo décompressés, 1,78 Mo gzip,
  démarrage WASM ≈ 0,37 s, compilation ≈ 0,9–1,2 s, sortie identique au CLI au SHA-256 sur les
  10 `scripts/*.ni`.
- Prérequis : workload `wasm-tools` du SDK ; détail des variantes dans `NISMA/NISMA_Ide/README.md`.

> 🤖 **ENCART IA — compilation**
>
> - Ne jamais conclure « ça compile » sans lire la fin du build et le code de sortie.
> - NF : `test.sh` et `build.sh` sont dans `Centyllion/`, pas dans le dépôt ; lancés depuis
>   `Centyllion/` avec `NF` (ou `EB`). Un test qui échoue doit être diagnostiqué, pas contourné.
> - Les erreurs Gradle `No cached version available for offline mode` se règlent par un passage en
>   ligne unique (`./gradlew … --console=plain`), pas en retirant `--offline` des scripts.
> - `publish_static.sh` échoue proprement si le bundle WASM manque ou si le workload requis n'est
>   pas installé : lire le message, ne pas fabriquer un `_framework` à la main.

---

## 4. Configurer

### 4.1 NetBioDyn Forever — `web/webroot/nisma.json`

```json
{"url": "http://localhost:5080/"}
```

- C'est la valeur livrée par défaut pour le développement local (commit `e2eae7ea`). En
  déploiement Forge + VirtuLab, la remplacer par l'URL publique de NISMA sur VirtuLab avec une
  barre finale (`https://virtulab.univ-brest.fr/nisma/`) ou par l'URL d'un export statique
  (`https://virtulab.univ-brest.fr/nisma-static/`). La barre finale compte : l'application
  construit ses appels `api/...` et le jeton en relatif à cette base.
- Fichier lu au chargement de la page (`GET /nisma.json`, `cache: no-store`) : aucun rebuild
  n'est nécessaire après édition sur le serveur, un rechargement de page suffit.
- Fichier absent, invalide (URL non absolue `http(s)://…`) ou `url` vide : le bouton **NISMA
  editor** reste visible en modes Avancé/Expert et son clic affiche la fenêtre
  « Cette fonctionnalité n'est pas encore active » ; aucun autre changement.
- Fichier suivi par Git : une modification locale apparaît dans `git status`. Pour un déploiement,
  c'est une configuration d'instance à conserver hors du dépôt ou à commiter explicitement.
  `sync_from_chouette.sh` local et l'archive de release (`tools/make_release_zip.py`,
  `Endless_Bloom/tools/version_deployment.py`) excluent `nisma.json` et `bugreport.json` :
  une mise à jour n'écrase pas la configuration existante.

### 4.2 NISMA service — origines autorisées

L'origine exacte de NetBioDyn doit figurer dans la liste des origines de retour :

```bash
export NISMA_ALLOWED_RETURN_ORIGINS="http://localhost:8081,https://netbiodyn.example"
```

ou par configuration (`appsettings.json` placé à côté du binaire / dans le `ContentRoot`, section
`Nisma:AllowedReturnOrigins`, sous forme de tableau) :

```json
{ "Nisma": { "AllowedReturnOrigins": ["http://localhost:8081", "https://netbiodyn.example"] } }
```

- La section de configuration est prioritaire ; la variable d'environnement est lue seulement si la
  section est absente ou vide.
- Format : `schéma://hôte[:port]`, origine seule (pas de chemin), séparateur virgule pour la
  variable, barre finale et casse tolérées. `localhost` ≠ `127.0.0.1` ; un port différent est une
  autre origine.
- Une origine absente : `POST /api/handoff` refuse le jeton et `GET /api/handoff/{id}` ne pose pas
  d'en-tête CORS ; de plus l'ouverture depuis NF n'affiche pas le bandeau lié (NISMA traite l'URL
  comme une ouverture autonome). Vérifier avec `curl -s http://localhost:5080/api/session-config`.
- Sans origine déclarée, l'usage autonome (URL nue, `/api/compile`) reste entièrement fonctionnel.

### 4.3 NISMA statique — origines figées au build

Les origines sont écrites dans `dist/static/nisma-config.json` par `publish_static.sh`
(2ᵉ argument ou `NISMA_ALLOWED_RETURN_ORIGINS`). Après tout changement d'origine ou de configuration :
relancer `./publish_static.sh dist/static "<origines>"` et redéployer le dossier.

### 4.4 Servir NetBioDyn

- **Développement** : `python3 serve.py` depuis `Centyllion/NetBioDyn_Forever` (port 8081,
  en-têtes `no-cache`, galerie locale).
- **Production** : publier `Centyllion/NetBioDyn_Forever/web/webroot/` (inclure `Gallery/`) par
  n'importe quel serveur statique ou en **GitLab Pages sur La Forge Éducation** (`public/`).
  `index.html` référence `/css/…` et `/js/…` **à la racine du domaine** : servir dans un
  sous-répertoire casse l'application. Sur La Forge, laisser l'option **Utiliser un domaine
  unique** cochée (URL racine `https://<projet>-<suffixe>.forge.apps.education.fr/`) ; la
  décocher place le site sous un chemin (`/<projet>/`) et casse ces chemins absolus. Mettre
  `Cache-Control: no-cache` sur `index.html`, les `.js`, `nisma.json`, `bugreport.json`,
  `version.json` quand le serveur le permet.
- Les polices d'icônes FontAwesome sont chargées depuis `use.fontawesome.com` (autoriser le domaine
  ou héberger localement).

### 4.5 NetBioDyn Forever — `web/webroot/bugreport.json`

Sur La Forge (statique sans PHP), le bouton **Signaler un bug** et le bouton **Admin** doivent
pointer vers le service hébergé sur VirtuLab. Créer `bugreport.json` à côté de `index.html`
(modèle : `web/webroot/bugreport.json.example`) :

```json
{
  "reportUrl": "https://virtulab.univ-brest.fr/<dossier>/report.php",
  "adminUrl": "https://virtulab.univ-brest.fr/<dossier>/admin.php"
}
```

- `reportUrl` et `adminUrl` sont **obligatoirement deux URLs absolues `http(s)://…`** ; ils
  sont lus au chargement (`GET /bugreport.json`). Fichier absent, JSON invalide ou l'une des
  deux URLs vide/non absolue : la fonctionnalité est inactive — **Signaler un bug** et
  **Admin** affichent « Cette fonctionnalité n'est pas encore active ». Aucun repli relatif
  n'est utilisé, même avec `serve.py`.
- Avant d'ouvrir la fenêtre de signalement ou la console, le client appelle
  `GET reportUrl?health=1` (sonde PHP : `200 {"ok":true,"service":"netbiodyn-bugreport"}`,
  avec `admins` configurés et dossier de stockage inscriptible ; `503` sinon, `403` si
  l'origine n'est pas autorisée). Si la sonde échoue ou dépasse 5 s, la même fenêtre
  « Cette fonctionnalité n'est pas encore active » s'affiche.
- Le `POST` JSON étant cross-origin, l'origine exacte de La Forge doit figurer dans
  `allowed_origins` (ou `BUGREPORT_ALLOWED_ORIGINS`) de la configuration PHP sur VirtuLab
  (`schéma://hôte[:port]`, sans chemin ni barre finale ; `localhost` ≠ `127.0.0.1`). Voir
  `Centyllion/ReadmeAdmin.md`. Côté client, un statut HTTP 0 (CORS bloqué ou réseau) affiche
  le message d'échec générique.
- Le bouton **Admin** ouvre `adminUrl` dans un nouvel onglet après la même sonde : la console
  est une page à part sur VirtuLab, sans dépendance à NF ni au backend Forge.
- Pour tester localement, créer un `bugreport.json` temporaire dans le webroot avec les URLs
  absolues du service local (`http://localhost:8081/report.php` et
  `http://localhost:8081/admin.php` quand `serve.py` sert le PHP local) ; sans ce fichier,
  la fonctionnalité reste volontairement inactive. Ne pas committer de configuration
  d'instance dans le dépôt (`.gitignore` couvre `bugreport.json`).

> 🤖 **ENCART IA — configuration et secrets**
>
> - Ne jamais coder une origine avec un chemin, un slash final ou un port supposé : copier l'origine
>   affichée par `location.origin` du site NF réel (`https://hôte[:port]`).
> - Ne pas mettre de secret dans `nisma.json`, `nisma-config.json`, `appsettings.json` ou les
>   journaux. Le service n'a ni compte ni cookie : l'autorité est l'allowlist + nonce + jeton
>   éphémère. Ne pas relâcher l'allowlist (`*`) pour « faire passer » un test.
> - Toute config modifiée doit être testée : `curl /api/session-config` (service) ou lecture de
>   `nisma-config.json` (statique), puis un parcours navigateur.

---

## 5. Lancer en développement

### 5.1 Service NISMA (port 5080)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/NISMA
DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1 \
NISMA_ALLOWED_RETURN_ORIGINS="http://localhost:8081" \
ASPNETCORE_URLS="http://localhost:5080" \
dotnet run --project NISMA_Ide --no-launch-profile
```

Contrôles (autre terminal) :

```bash
curl -s http://localhost:5080/api/health
curl -s http://localhost:5080/api/session-config      # mode service + origines + about
```

L'usage autonome (étudiant) est `http://localhost:5080/` sans paramètre. `dotnet run` depuis
`NISMA/` positionne le `ContentRoot` sur `NISMA_Ide/` : exemples et aide sont lus dans le dépôt
(`../scripts`, `../tutorials`, `../*.md`). Pour lancer le binaire déjà construit, se placer dans
`NISMA/NISMA_Ide` avant `dotnet bin/Debug/net8.0/nisma-ide.dll`.

### 5.2 NetBioDyn Forever (port 8081)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/Centyllion/NetBioDyn_Forever
python3 serve.py
```

Ouvrir `http://localhost:8081`, vérifier que le bouton **NISMA editor** est visible (sinon
`nisma.json` ou cache), cliquer : NISMA s'ouvre dans un onglet lié avec bandeau bleu et bouton
**Envoyer vers NetBioDyn**. Compiler, envoyer, confirmer le remplacement si un modèle non vide est
ouvert, vérifier le verrou (bandeau, **Back to the NISMA editor**, **Edit in NetBioDyn**, Nouveau/
Galerie/Import masqués, éditeurs en lecture seule, grille non dessinable, simulation et Save As
possibles).

Sans `bugreport.json`, **Signaler un bug** et **Admin** affichent « Cette fonctionnalité n'est
pas encore active ». Pour tester le backend PHP local de `serve.py`, créer un `bugreport.json`
temporaire dans le webroot avec les URLs absolues (`http://localhost:8081/report.php` et
`http://localhost:8081/admin.php`) : les e-mails (code 2FA, notifications) sont écrits dans
`web/.bugreport-local/mail.log` (voir §4.5).

### 5.3 Export statique NISMA (port 8080)

```bash
cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/NISMA
python3 -m http.server 8080 -d dist/static
```

Configurer alors `nisma.json` avec `{"url": "http://localhost:8080/"}` et lancer NetBioDyn comme en
5.2. En statique, l'envoi depuis NISMA n'aboutit que si NISMA a été ouvert par NetBioDyn
(`window.opener`) ; sinon message « envoi impossible en mode statique : rouvrez NISMA depuis
NetBioDyn ».

---

## 6. Déployer

La cible est : **NF statique sur La Forge Éducation** (pas de PHP, pas de base), **service PHP
+ console admin sur VirtuLab**, **NISMA sur VirtuLab**. La variante auto-hébergée reste
possible (§6.2 et §6.3). Les détails de comptes, 2FA et sécurité du service PHP sont dans
`Centyllion/ReadmeAdmin.md` (hors dépôt public).

### 6.1 Cible — NF sur La Forge, signalement + admin + NISMA sur VirtuLab

#### Pourquoi ce découpage — où sont stockés les bugs

- **La Forge Éducation ne peut pas héberger le service de bugs.** GitLab Pages ne sert que
  des fichiers statiques : aucun PHP, aucune exécution serveur, aucune écriture déclenchée
  par un formulaire. Le CI peut exécuter PHP au moment du build, pas à la requête ; le dépôt
  Git n'est mis à jour que par push/CI, jamais par un signalement utilisateur.
- **Les rapports ne sont pas stockés dans la Forge Éducation.** Un fichier statique ne reçoit
  pas de `POST`, et déposer dans le dépôt ou Pages des rapports contenant contact, modèle et
  user-agent exposerait des données personnelles. GitLab Issues pourrait servir de tracker,
  mais une SPA statique ne peut pas créer d'issue sans jeton API (secret exposé dans le JS,
  spam/abus) ni assurer 2FA, limite de débit et console d'administration : il faudrait un
  backend intermédiaire. Un export JSON de VirtuLab reste possible pour archiver ou recopier
  manuellement des résumés dans GitLab Issues, mais ce n'est pas le stockage opérationnel.
- **Tout le cycle des bugs se déroule sur VirtuLab.** Le front Forge lit `bugreport.json` et
  envoie un `POST` JSON à `report.php` sur VirtuLab ; le rapport est écrit en fichier JSON dans
  le dossier privé hors racine web (`reports/new/`, puis `reports/done/` après traitement),
  un e-mail part vers `notify`, et `admin.php` (page séparée, connexion 2FA par e-mail)
  permet lecture, recherche, export, marquage et suppression. Aucune donnée de bug n'est
  envoyée ni stockée sur la Forge.
- **Seule présence sur la Forge** : `public/bugreport.json` et `public/nisma.json`, qui ne
  contiennent que les URL publiques des services (aucun secret), versionnées avec le site.
- **Tests de déploiement sur chouette** : pour valider l'ensemble avant publication, NF et le
  service PHP avec sa configuration de test peuvent être déployés sur chouette (dossier privé,
  origine locale, `serve.py`/PHP) ; ces essais ne changent pas l'architecture de production
  décrite ci-dessous.

#### 6.1.1 Construire et publier NF sur La Forge Éducation

1. Construire le bundle web et vérifier `version.json` :

   ```bash
   cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/Centyllion
   ./build.sh NF                  # tests + bundle + syncJs + version.json (si présent)
   cat NetBioDyn_Forever/web/webroot/version.json
   ```

   Si `Centyllion/build.sh` est absent (dépôt seul) :
   ```bash
   cd Centyllion/NetBioDyn_Forever
   ./gradlew --offline :core:jvmTest :web:jsBrowserProductionWebpack :web:syncJs --console=plain
   cat web/webroot/version.json
   ```

2. Créer/récupérer un projet sur La Forge Éducation avec GitLab Pages (par exemple depuis le
   « Modèle de site HTML » de la Forge : un dépôt avec `.gitlab-ci.yml` et un dossier
   `public/`). Conserver le `.gitlab-ci.yml` fourni par le modèle. Remplacer le contenu de
   `public/` par celui de `web/webroot/` (inclure `Gallery/`, `css/`, `js/`, `font/`,
   `images/`, `help.html`, `version.json`, `nisma.json`) :

   ```bash
   # exemple depuis le dépôt Forge cloné (adapter le chemin)
   rsync -a --delete --exclude='.git' \
     --exclude='bugreport.json' --exclude='nisma.json' \
     Centyllion/NetBioDyn_Forever/web/webroot/ /chemin/forge-projet/public/
   ```

   Les `--exclude` sont volontaires : `public/bugreport.json` et `public/nisma.json`
   appartiennent à l'instance et ne doivent jamais être supprimés ni écrasés par une mise à
   jour. Les archives de release excluent aussi ces deux fichiers.

3. Écrire les deux configurations d'instance dans `public/` (elles ne contiennent aucun
   secret) :

   - `public/bugreport.json` :
     ```json
     {
       "reportUrl": "https://virtulab.univ-brest.fr/<dossier>/report.php",
       "adminUrl": "https://virtulab.univ-brest.fr/<dossier>/admin.php"
     }
     ```
   - `public/nisma.json` :
     ```json
     {"url": "https://virtulab.univ-brest.fr/nisma/"}
     ```
     (URL de NISMA sur VirtuLab, barre finale comprise ; voir §6.1.3.)

4. Committer et pousser sur le dépôt Forge ; laisser GitLab Pages déployer. Vérifier dans
   **Déploiement → Pages** que l'option **Utiliser un domaine unique** est cochée (URL à la
   racine du domaine, par exemple `https://projet-xxxx.forge.apps.education.fr/`). La
   décocher placerait le site sous `/<projet>/` et casserait les chemins absolus `/css/…` et
   `/js/…` de NF.

5. Vérifier après déploiement, depuis un navigateur ou `curl` :
   - `GET https://<forge>/` → 200, bundle JS chargé, pas de 404 sur `/css`, `/js`, `/version.json` ;
   - `GET https://<forge>/nisma.json` et `/bugreport.json` → 200 avec les URLs VirtuLab ;
   - `GET https://<forge>/Gallery/gallery.json` → 200 ;
   - bouton **Signaler un bug** visible ; bouton **Admin** ouvre l'URL VirtuLab (test complet
     en 6.1.4).

#### 6.1.2 Déployer le signalement + la console admin sur VirtuLab

1. Copier les scripts publics dans un dossier du site VirtuLab (par exemple
   `https://virtulab.univ-brest.fr/<dossier>/`) :

   ```bash
   rsync -av Centyllion/NetBioDyn_Forever/tools/bugreport/{common.php,report.php,admin.php,setup.php} \
     LOGIN@virtulab.univ-brest.fr:/chemin/du/site/<dossier>/
   ```

2. Créer un dossier privé **hors racine web** (0700), par exemple
   `/home/LOGIN/private/netbiodyn-bugreport`, et le déclarer dans `bugreport-config.php` à
   côté des scripts :

   ```php
   <?php
   return ['data_dir' => '/home/LOGIN/private/netbiodyn-bugreport'];
   ```

   (ou variable d'environnement `BUGREPORT_DATA_DIR`). Ne jamais placer ce dossier sous
   `public_html` ni le rendre lisible par le serveur web.

3. Initialiser `config.json` et le premier compte (sur le serveur en SSH, ou localement avec
   `--data` puis transfert SFTP sans commit) :

   ```bash
   cd /chemin/du/site/<dossier>
   php setup.php \
     --data=/home/LOGIN/private/netbiodyn-bugreport \
     --user=<identifiant> --email=<adresse> --name="<Prénom Nom>" \
     --allowed-origin=https://<forge-origin> \
     --mail-from=netbiodyn-bugs@virtulab.univ-brest.fr
   ```

   `allowed_origins` dans `config.json` doit contenir l'origine **exacte** de La Forge
   (`https://<forge>` sans chemin ni barre finale) ; `--allowed-origin` accepte une liste
   séparée par des virgules. Voir `Centyllion/ReadmeAdmin.md` pour les comptes, `mail_from`,
   `admin_url` et la compatibilité avec un `config.json` existant.

4. Vérifier le service et le CORS depuis le poste :

   ```bash
   curl -s -i -X OPTIONS https://virtulab.univ-brest.fr/<dossier>/report.php \
     -H 'Origin: https://<forge-origin>' -H 'Access-Control-Request-Method: POST'
   # attendu : 204 + Access-Control-Allow-Origin: https://<forge-origin> + Vary: Origin
   curl -s -i -X POST https://virtulab.univ-brest.fr/<dossier>/report.php \
     -H 'Origin: https://<forge-origin>' -H 'Content-Type: application/json' \
     --data '{"description":"test de déploiement"}'
   # attendu : 200 {"ok":true,"id":"..."}
   curl -s -i -X POST https://virtulab.univ-brest.fr/<dossier>/report.php \
     -H 'Origin: https://origine-non-autorisee.example' -H 'Content-Type: application/json' \
     --data '{"description":"refusé"}'
   # attendu : 403 {"ok":false,"error":"origin"} sans Access-Control-Allow-Origin
   curl -s -i https://virtulab.univ-brest.fr/<dossier>/admin.php | head
   ```

   Vérifier que `mail()` fonctionne (code 2FA reçu, notification à `notify`) ; sans transport
   e-mail, les rapports sont stockés mais la connexion à la console échoue. L'accès à
   `admin.php` exige identifiant + mot de passe + code à 6 chiffres (voir `ReadmeAdmin.md`).

#### 6.1.3 Déployer NISMA sur VirtuLab

Le client NISMA utilise des chemins relatifs (`api/compile`, `api/examples`, …) et NF construit
l'URL du jeton à partir de `nisma.json` : NISMA fonctionne donc à la racine d'un hôte comme
dans un sous-chemin `https://virtulab.univ-brest.fr/nisma/`.

**Option service ASP.NET Core (recommandée si VirtuLab autorise .NET 8 et un reverse proxy)** :

1. Conserver un clone du dépôt NISMA sur le serveur (les exemples, l'aide et les tutoriels
   sont lus dans l'arbre : `scripts/`, `tutorials/`, `GUIDE.md`, `LANGAGE.md`, `GLOSSAIRE.md`).
   Construire en Release **sans l'endpoint IA** pour la version publique VirtuLab
   (`NismaAssistant=false`, valeur par défaut) et lancer le binaire avec
   `ContentRoot = NISMA_Ide` :

   ```bash
   cd /opt/nisma/NISMA
   DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1 dotnet build NISMA.sln -c Release -p:NismaAssistant=false
   ```

   La construction publique ne compile aucune route `/api/assistant*` ; l'onglet Assistant
   reste masqué. Pour un déploiement **standalone personnel** avec assistant IA optionnel,
   utiliser `-p:NismaAssistant=true` et configurer `NISMA_ASSISTANT_URL`,
   `NISMA_ASSISTANT_MODEL` (et éventuellement `NISMA_ASSISTANT_API_KEY` côté serveur,
   jamais dans un fichier public) ; sans ces variables l'endpoint répond `available:false`.
   Voir `NISMA/NISMA_Ide/README.md` § « Assistant IA ».

   **Configuration déclarative sans démarrer PAUL** (agent externe, déploiement automatisé) :
   un fichier JSON décrit `assistant` et `mcpServers` ; `nisma-ide.dll --validate-config
   <fichier>` valide, puis `--apply-config <fichier>` écrit les réglages utilisateur (600)
   sans ouvrir de serveur. Schéma, clés `${VAR}`/`apiKeyFile`, précédence et exemple :
   `NISMA/docs/config-fichier.md` et `NISMA/paul.config.example.json`.

   ```ini
   # /etc/systemd/system/nisma.service
   [Unit]
   Description=NISMA — service de compilation
   After=network.target

   [Service]
   User=nisma
   WorkingDirectory=/opt/nisma/NISMA/NISMA_Ide
   ExecStart=/usr/bin/dotnet /opt/nisma/NISMA/NISMA_Ide/bin/Release/net8.0/nisma-ide.dll
   Environment=ASPNETCORE_URLS=http://127.0.0.1:5080
   Environment=NISMA_ALLOWED_RETURN_ORIGINS=https://<forge-origin>
   Restart=on-failure
   NoNewPrivileges=true
   PrivateTmp=true

   [Install]
   WantedBy=multi-user.target
   ```

   Mettre `https://<forge-origin>` (origine exacte de La Forge) dans
   `NISMA_ALLOWED_RETURN_ORIGINS` ; ajouter `http://localhost:8081` si un développement local
   doit aussi être accepté. Redémarrer et vérifier
   `curl -s http://127.0.0.1:5080/api/session-config`.

2. Reverse proxy HTTPS VirtuLab vers `127.0.0.1:5080`. Deux formes possibles :

   - **sous-domaine dédié** (`https://nisma.virtulab.univ-brest.fr/`) : proxy direct vers
     `http://127.0.0.1:5080` ;
   - **sous-chemin** (`https://virtulab.univ-brest.fr/nisma/`) : nginx doit **retirer le
     préfixe** (barre finale dans `proxy_pass`) :

     ```nginx
     location /nisma/ {
         proxy_pass http://127.0.0.1:5080/;
         proxy_set_header Host $host;
         proxy_set_header X-Forwarded-Proto $scheme;
     }
     ```

   Ne pas exposer `NISMA_Ide/bin`, ni `.git`, ni les fichiers de configuration ; ne pas mettre
   en cache les réponses API (`Cache-Control: no-store` est déjà posé par le service sur les
   fichiers et les jetons). Si le proxy ne retire pas le préfixe, `/nisma/api/...` répond 404 :
   c'est le symptôme d'un `location` sans barre finale ou d'une réécriture incomplète.

3. Renseigner `public/nisma.json` sur La Forge avec l'URL publique complète et sa barre finale
   (`https://virtulab.univ-brest.fr/nisma/`). Vérifier `GET /nisma/api/session-config`
   (mode `service`, l'origine Forge présente), puis le parcours lié (6.1.4).

**Option export statique NISMA (si VirtuLab n'héberge que du PHP/statique)** : sur le poste,
`./publish_static.sh dist/static "https://<forge-origin>"`, puis copier `dist/static/` dans
un dossier VirtuLab (`.../nisma/`) et pointer `nisma.json` vers son URL avec barre finale.
En statique, pas de `/api/handoff` ni de jeton : l'envoi vers NF passe uniquement par
`postMessage` (fonctionne entre origines dès que NISMA a été ouverte depuis NF et que
`nisma-config.json` autorise l'origine Forge). L'usage autonome et la compilation WASM
restent disponibles.

#### 6.1.4 Recette de bout en bout (Forge → VirtuLab)

1. Ouvrir `https://<forge>/` : NF se charge, le bouton **Signaler un bug** s'ouvre, le bouton
   **Admin** ouvre la console VirtuLab dans un nouvel onglet.
2. Envoyer un signalement depuis NF : dans l'onglet Réseau, le précontrôle `OPTIONS` puis le
   `POST` vers `https://virtulab.../<dossier>/report.php` répondent 204/200 avec
   `Access-Control-Allow-Origin: https://<forge-origin>` ; le rapport apparaît dans
   `admin.php` (après connexion 2FA) et la notification arrive si `mail()` est configuré.
   Un formulaire minimal (description seule) suffit ; joindre un modèle teste le stockage.
3. Ouvrir **NISMA editor** depuis NF : l'onglet NISMA (VirtuLab, éventuellement sous-chemin)
   affiche le bandeau « Session liée à NetBioDyn », compile (`api/compile`), et **Envoyer vers
   NetBioDyn** revient dans la fenêtre Forge (`postMessage`), avec repli jeton uniquement si
   NISMA est un service (pas en export statique). Le fragment `#source=` n'est pas envoyé au
   serveur.
4. Vérifier qu'aucun contenu mixte HTTP/HTTPS n'est demandé et que la console du navigateur ne
   montre ni erreur CORS ni 404 sur `/css`, `/js`, `/nisma.json`, `/bugreport.json`.

### 6.2 Variante — NF statique + NISMA service et bugreport sur un même hôte auto-hébergé

1. **Construire** NF (`./build.sh NF`) et NISMA. Pour un déploiement **standalone personnel**,
   construire NISMA avec l'endpoint IA optionnel :
   `dotnet build NISMA.sln -c Release -p:NismaAssistant=true` (sans les variables
   `NISMA_ASSISTANT_URL`/`NISMA_ASSISTANT_MODEL`, l'endpoint reste inactif et l'onglet
   Assistant masqué) ; pour une version publique sans aucun endpoint :
   `dotnet build NISMA.sln -c Release -p:NismaAssistant=false` (valeur par défaut).
2. **NF** : publier `web/webroot/` (avec `Gallery/` et `nisma.json` pointant vers l'URL publique
   NISMA) à la racine d'un domaine/sous-domaine HTTPS (nginx/Apache). Exemple nginx :

   ```nginx
   server {
       listen 443 ssl http2;
       server_name netbiodyn.example;
       root /srv/netbiodyn/webroot;
       location / { try_files $uri $uri/ /index.html; }
       location ~* \.(js|css|html|json)$ { add_header Cache-Control "no-cache"; }
   }
   ```

3. **NISMA** : même service que §6.1.3 (systemd + reverse proxy + `NISMA_ALLOWED_RETURN_ORIGINS`
   contenant l'origine exacte du NF personnel, que NISMA et NF soient sur la même machine ou
   non — par exemple `http://localhost:8081` ou `https://mon-nf.example`). Le `nisma.json` du
   NF personnel pointe vers l'URL publique de NISMA avec sa barre finale. L'assistant IA
   éventuel se configure côté serveur NISMA (`NISMA_ASSISTANT_URL`,
   `NISMA_ASSISTANT_MODEL`, éventuellement `NISMA_ASSISTANT_API_KEY`) ; voir
   `NISMA/NISMA_Ide/README.md` § « Assistant IA ».
4. **Signalement PHP** : déployer `tools/bugreport/` selon `ReadmeAdmin.md` (ou §6.1.2) sur le
   même hôte, avec un dossier privé hors racine web. Créer `bugreport.json` avec les URLs
   absolues (`https://…/report.php` et `https://…/admin.php`), même sur le même hôte : il n'y
   a plus de repli relatif. Déclarer l'origine exacte de NF dans `allowed_origins` et vérifier
   `GET reportUrl?health=1` avant d'annoncer la fonctionnalité active. Ce fichier et
   `nisma.json` sont des configurations d'instance à préserver lors des mises à jour (§6.4).

### 6.3 Co-déploiement sur le web statique — NetBioDyn Forever + PAUL/NISMA sur La Forge Éducation (sans aucun backend)

**C'est le scénario de référence quand les deux applications sont publiées sur La Forge
Éducation (GitLab Pages)** : deux sites statiques HTTPS, **aucun backend** (ni PHP, ni ASP.NET,
ni service applicatif), mais avec la **session liée PAUL ↔ NetBioDyn Forever au maximum de ce
que permet le statique**. Les deux dépôts sont concernés : `NISMA/INSTALL.md` et
`Centyllion/NetBioDyn_Forever/INSTALL.md` portent cette même section.

> ⚠️ **À retenir absolument** : sur La Forge, il n'y a **pas** de backend NISMA, donc **pas
> d'assistant IA dans PAUL**, pas de route `/api/assistant`, pas de `/api/handoff`, pas de clé
> d'API, pas d'écriture de projets sur le serveur, et pas de `report.php`/`admin.php` PHP. Ne
> déployez jamais ces éléments sur La Forge et ne promettez pas ces fonctions à l'utilisateur
> final. Ce qui reste possible et doit être configuré : consultation des projets/exemples
> exportés, compilation WASM dans le navigateur, ouverture de PAUL depuis NetBioDyn, retour du
> modèle compilé par `postMessage` (repli par fragment d'URL), apparence locale.

#### 6.3.1 Ce qui fonctionne et ce qui ne fonctionne pas

| Fonction | En statique sur La Forge | Détail / configuration |
|---|---|---|
| Ouvrir PAUL depuis NetBioDyn (bouton **NISMA editor**) | **Oui** | `web/webroot/nisma.json` (ou `public/nisma.json`) contient l'URL HTTPS absolue de PAUL avec barre finale ; `nisma-config.json` de PAUL autorise l'origine exacte de NF. |
| Compiler un script NISMA dans PAUL | **Oui** | Compilateur WASM `NISMA_Wasm` / `nisma-wasm.js` + `_framework/` : tourne dans le navigateur, aucun appel serveur. |
| Renvoyer le modèle compilé vers NetBioDyn | **Oui, au mieux du statique** | 1) `postMessage` vers `window.opener` (cas nominal) ; 2) si pas d'ouvrant / COOP : ouverture de l'URL NF avec fragment `#nisma-handoff=<base64url(...)>` (plafond 700 000 caractères côté PAUL, 1 000 000 côté NF) ; 3) sinon « Enregistrer sous » + import manuel du `.nbd2`. |
| Transfert par jeton `/api/handoff` | **Non** | Route inexistante sans backend ; c'est le repli n° 2 (fragment) qui s'applique en statique, pas le jeton. |
| Lire les projets et exemples PAUL | **Oui (lecture seule)** | Contenu figé à l'export : `data/projects.json`, `data/examples.json`, `data/help.json`, `data/filetypes.json`, `projects/<Id>/…`. Pour mettre à jour : réexporter et republier. |
| Modifier/créer/supprimer des fichiers ou dossiers, ajouter des ressources, liens URL, liens symboliques, enregistrer un `.ni`/`.md` | **Non** | Toutes les routes `/api/project…`, `/api/home…`, `/api/filetypes` sont absentes en statique ; l'interface masque/désactive les actions serveur et passe en lecture seule. |
| Réglages Home / Assistant IA / Types de fichiers | **Non modifiables** | Snapshot statique ; seuls les réglages d'apparence (thème, coloration, police, taille) restent modifiables localement (`localStorage`). |
| Assistant IA dans PAUL | **Non** | PAUL statique est construit sans `NismaAssistant` (pas de route `/api/assistant`, pas d'onglet Assistant, pas de clé d'API). Ne jamais saisir de clé dans un déploiement Forge. |
| Signalement de bug / console Admin | **Non sur La Forge** | `report.php`/`admin.php` et stockage privé ne peuvent pas tourner sur La Forge (Pages = statique). Sans backend de signalement, les boutons affichent « Cette fonctionnalité n'est pas encore active ». Un backend PHP séparé sur VirtuLab reste possible (§6.1.2) mais ce n'est plus un déploiement « sans backend ». |
| Transfert `localStorage` entre PAUL et NF | **Uniquement même origine** | Deux projets GitLab Pages distincts ont deux origines différentes (`https://projet-a…` ≠ `https://projet-b…`) : ce repli n'est pas utilisé entre eux ; le repli réel est le fragment d'URL. |
| Persistance multi-utilisateurs / base de données | **Non** | Aucune persistance serveur ; brouillon local au navigateur uniquement, effacé selon les règles du navigateur. |

#### 6.3.2 Configuration minimale et exacte (origines)

Noter les deux URLs **définitives** avant de construire :

- NF sur La Forge : `https://<projet-nf>-<suffixe>.forge.apps.education.fr/`
  → origine exacte (sans slash final) : `https://<projet-nf>-<suffixe>.forge.apps.education.fr`
- PAUL/NISMA sur La Forge : `https://<projet-nisma>-<suffixe>.forge.apps.education.fr/`
  → origine exacte : `https://<projet-nisma>-<suffixe>.forge.apps.education.fr`

Règles impératives :

1. **HTTPS des deux côtés** (une page HTTPS ne peut pas ouvrir/contacter utilement une URL HTTP ;
   et l'origine `http://…` ne correspondrait pas à `https://…` dans l'allowlist).
2. Sur La Forge, activer **« Utiliser un domaine unique »** pour chaque projet Pages (URL à la
   racine du sous-domaine). Sinon les chemins absolus et les URLs configurées ne correspondent
   plus. Les deux projets sont deux origines distinctes, c'est normal et prévu.
3. `public/nisma.json` côté NF : **une seule URL absolue**, avec **barre finale**, vers PAUL :
   ```json
   {"url": "https://<projet-nisma>-<suffixe>.forge.apps.education.fr/"}
   ```
   Ni commentaire, ni clé supplémentaire, ni URL relative, ni `localhost` en production.
4. `dist/static/nisma-config.json` côté PAUL (produit par `publish_static.sh`) doit contenir :
   ```json
   {
     "mode": "static",
     "backend": false,
     "allowedReturnOrigins": ["https://<projet-nf>-<suffixe>.forge.apps.education.fr"]
   }
   ```
   L'origine est comparée **caractère par caractère** (schéma, hôte, port ; sans slash final).
   `http://` ≠ `https://`, `www.` ≠ sans `www.`, un port différent ne passe pas. Pour ajouter
   plusieurs origines NF (test et production), les séparer par une virgule dans l'argument de
   `publish_static.sh`.
5. Ne jamais mettre `bugreport.json` pointant vers un backend inexistant, ni de secret, ni de
   clé d'API dans `public/`. Sans `bugreport.json`, les boutons de signalement/admin restent
   inactifs : comportement normal en Forge seule.
6. Conserver les fichiers d'instance `public/nisma.json` (et `public/bugreport.json` s'il existe
   pour un backend VirtuLab séparé) lors de chaque mise à jour : `rsync --delete` doit utiliser
   `--exclude='nisma.json' --exclude='bugreport.json'` (voir §6.4).
7. **PAUL statique n'a pas d'assistant** : ne pas lancer `publish_static.sh` en espérant une
   option IA ; le build statique est toujours sans backend. L'assistant (et la clé) n'existent
   que dans la version service locale (`-p:NismaAssistant=true`, hors Forge).

#### 6.3.3 Procédure pas à pas

1. **Déterminer les deux URLs Forge** (par exemple créer deux projets GitLab Pages sur La Forge,
   chacun avec `.gitlab-ci.yml` et dossier `public/` ; conserver le `.gitlab-ci.yml` du modèle).
   Exemple de noms : `nf-<suffixe>.forge.apps.education.fr` et
   `paul-<suffixe>.forge.apps.education.fr`. Vérifier que « Utiliser un domaine unique » est
   coché dans **Déploiement → Pages** pour les deux.
2. **Construire NetBioDyn Forever** :
   ```bash
   cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/Centyllion/NetBioDyn_Forever
   ./gradlew --offline :core:jvmTest :web:jsBrowserProductionWebpack :web:syncJs --console=plain
   # ou, si présent : cd ../ && ./build.sh NF
   cat web/webroot/version.json
   ```
   Copier le contenu de `web/webroot/` dans le dossier `public/` du dépôt Forge de NF, en
   **excluant** les fichiers d'instance :
   ```bash
   rsync -a --delete --exclude='.git' \
     --exclude='bugreport.json' --exclude='nisma.json' \
     Centyllion/NetBioDyn_Forever/web/webroot/ /chemin/depot-forge-nf/public/
   ```
   Écrire `public/nisma.json` avec l'URL HTTPS de PAUL (barre finale), committer et pousser sur
   le dépôt Forge de NF ; laisser GitLab Pages déployer.
3. **Construire PAUL/NISMA en statique** avec l'**origine exacte de NF** :
   ```bash
   cd ~/Datas/Documents/Prog/Simulateurs/NetBioDyn_Simulators/NISMA
   ./publish_static.sh dist/static "https://<projet-nf>-<suffixe>.forge.apps.education.fr"
   cat dist/static/nisma-config.json        # vérifier mode=static, backend=false, allowedReturnOrigins
   ```
   Copier **tout** `dist/static/` dans le dossier `public/` du dépôt Forge de PAUL (y compris
   `_framework/`, `nisma-wasm.js`, `data/`, `nisma-config.json`), committer et pousser.
   Ne pas copier `NISMA/dist/` entier : seul le dossier `static/` est le site.
4. **Mettre à jour `public/nisma.json` de NF** s'il avait été écrit avec une URL provisoire :
   l'URL finale de PAUL doit être identique à celle servie, barre finale comprise.
5. **Vérifier** selon la recette §6.3.4 avant d'annoncer le déploiement terminé.

#### 6.3.4 Liaison réelle entre les deux sites statiques (fonctionnement détaillé)

1. L'utilisateur ouvre NF sur `https://<projet-nf>…/` et clique **NISMA editor**. NF lit
   `nisma.json` et ouvre un nouvel onglet vers l'URL PAUL avec un identifiant de session et
   l'origine/URL de NF dans la requête :
   ```
   https://<projet-nisma>…/?from=netbiodyn&session=<nonce>&nf_origin=https%3A%2F%2F<projet-nf>…&nf_url=https%3A%2F%2F<projet-nf>…%2F#source=<base64url>
   ```
   Le fragment `#source=` (source éventuelle) n'est jamais envoyé au serveur ; PAUL le lit puis
   l'efface de l'URL.
2. PAUL vérifie que `nf_origin` figure exactement dans `allowedReturnOrigins` de son
   `nisma-config.json`. Si non : bandeau « Ouverture depuis NetBioDyn (…) refusée : ajoutez cette
   origine à NISMA_ALLOWED_RETURN_ORIGINS… » (en statique, corriger `allowedReturnOrigins` en
   reconstruisant l'export ou en éditant `nisma-config.json` puis en republiant). Si oui : bandeau
   de session liée, éditeur chargé, compilation possible.
3. L'utilisateur compile (Ctrl+Entrée) : le compilateur WASM produit le `.nbd2` localement,
   puis **Envoyer vers NetBioDyn** s'active.
4. Au clic **Envoyer vers NetBioDyn** :
   - **Cas nominal** : `window.opener.postMessage({type:"nisma:model",…}, nf_origin)` ; NF
     reçoit le modèle, demande confirmation si un modèle non vide est ouvert, charge le modèle et
     le source ; l'onglet PAUL se referme (ou revient à NF). Aucun appel serveur, aucun jeton.
   - **Repli 1 (même origine uniquement)** : si PAUL et NF partageaient la même origine (ce n'est
     pas le cas de deux projets Pages distincts), PAUL écrit dans `localStorage`
     (`nisma.handoff.<session>`) et ouvre NF avec `?from=nisma&handoff=local…`.
   - **Repli 2 (origines différentes, cas Forge standard)** : si `window.opener` est absent/fermé
     (bloqueur de fenêtres, COOP, onglet rouvert à la main avec la même URL liée), PAUL ouvre
     NF avec le modèle encodé en base64url dans le fragment :
     `https://<projet-nf>…/#nisma-handoff=<base64url(JSON {ok,nbd2,source,session})>`.
     Limite : **700 000 caractères** côté PAUL (le payload contient le `.nbd2` et le source) ;
     NF accepte jusqu'à 1 000 000 caractères puis efface le fragment après lecture.
   - **Repli 3** : si la popup est bloquée ou le payload dépasse la limite, PAUL affiche le
     message invitant à **« Enregistrer sous »** le `.nbd2` puis l'ouvrir dans NF (Nouveau /
     Importer).
5. **Ce qui n'existe pas en statique** : `/api/handoff` (jeton), `/api/assistant`,
   `/api/projects`, `/api/home`, `/api/filetypes`, toute écriture serveur. Toute erreur réseau
   vers ces chemins en statique est normale et ne doit pas être « corrigée » par un backend
   improvisé sur La Forge. Les échanges PAUL↔NF se limitent à `postMessage`, au fragment d'URL
   et au téléchargement local du `.nbd2`.

#### 6.3.5 Recette de vérification (à exécuter réellement)

```bash
# 1) Sites et fichiers statiques (remplacer les URLs)
curl -sI https://<projet-nf>.../ | head -1                 # 200
curl -s https://<projet-nf>.../nisma.json                  # {"url":"https://<projet-nisma>.../"}
curl -sI https://<projet-nf>.../js/centyllion/centyllion.js | head -1
curl -s https://<projet-nf>.../Gallery/gallery.json | head -c 120
curl -sI https://<projet-nisma>.../ | head -1              # 200
curl -s https://<projet-nisma>.../nisma-config.json        # mode=static, backend=false, allowedReturnOrigins exact
curl -sI https://<projet-nisma>.../nisma-wasm.js | head -1
curl -sI https://<projet-nisma>.../data/projects.json | head -1
curl -sI https://<projet-nisma>.../api/health | head -1    # 404 attendu : aucun backend
```

Parcours navigateur (Chrome/Chromium ou Firefox récent, HTTPS) :

- [ ] NF se charge sans 404 sur `/css`, `/js`, `/version.json`, `/nisma.json` ; le bouton
      **NISMA editor** est visible et ouvre PAUL dans un nouvel onglet.
- [ ] PAUL affiche le bandeau « Session liée à NetBioDyn » ; l'onglet **Projet** liste les
      projets/exemples exportés (`data/projects.json`) ; **aucun** bouton serveur (Créer,
      Ajouter, liens, liens symboliques, Enregistrer un fichier) n'est actif ; **pas d'onglet
      Assistant** dans les Réglages.
- [ ] Compiler un script court dans PAUL (compilation WASM locale, sans requête serveur) ;
      **Envoyer vers NetBioDyn** ramène le modèle dans NF (confirmation si modèle ouvert), et
      le modèle se charge/simule.
- [ ] Repli : si l'onglet PAUL est ouvert à la main avec la même URL liée (sans `window.opener`),
      **Envoyer vers NetBioDyn** ouvre NF avec `#nisma-handoff=…` et charge le modèle ; pour un
      modèle trop gros (> 700 000 caractères encodés), le message « Enregistrer sous » apparaît
      et le `.nbd2` téléchargé s'importe dans NF.
- [ ] Vérifier qu'aucune requête vers `/api/...` n'aboutit (à part 404 normaux) et qu'aucun
      contenu mixte HTTP n'est demandé.
- [ ] Depuis PAUL, les Réglages : seuls Styles/Apparence sont modifiables ; Home, Assistant IA
      et Types de fichiers sont indisponibles (message statique). Aucune clé d'API demandée.

#### 6.3.6 Erreurs fréquentes de ce co-déploiement

- **« Cette fonctionnalité n'est pas encore active » en cliquant NISMA editor** : `nisma.json`
  absent/illisible, URL relative, URL sans barre finale ou URL pas en HTTPS. Corriger
  `public/nisma.json` et redéployer NF.
- **Bandeau « Ouverture depuis NetBioDyn (…) refusée »** : l'origine exacte de NF n'est pas dans
  `allowedReturnOrigins` de PAUL (piège : `http` au lieu de `https`, `www.`, slash final, ancien
  export non republié). Reconstruire l'export avec l'origine exacte ou corriger
  `nisma-config.json`, republier PAUL.
- **Le clic Envoyer ouvre une erreur ou le message « envoi impossible en mode statique »** :
  popup bloquée, modèle > 700 000 caractères encodés (repli « Enregistrer sous »), ou page PAUL
  ouverte sans paramètres `from=netbiodyn&session=…&nf_origin=…&nf_url=…` (ne pas ouvrir l'URL
  nue de PAUL en croyant être lié). Vérifier `window.opener` et la console pour `postMessage` ;
  le repli par fragment doit fonctionner même avec `window.opener === null` si l'URL liée est
  correcte.
- **404 sur `_framework/`, `nisma-wasm.js`, `data/*.json` ou `nisma-config.json`** : copie
  partielle de `dist/static/` dans `public/`, ou site Page placé sous un sous-chemin alors que
  l'option « Utiliser un domaine unique » est décochée. Recopier tout `dist/static/` à la racine
  du site Pages.
- **L'assistant IA ou l'enregistrement de projets ne marche pas** : c'est normal en statique
  Forge (pas de backend). Ne pas ajouter de PHP/ASP.NET sur La Forge ; pour ces fonctions,
  passer au déploiement avec service NISMA et backend PHP (§6.1 ou §6.2).
- **Boutons Signaler un bug / Admin inactifs** : normal sans `bugreport.json` + backend PHP
  joignable ; La Forge ne peut pas héberger ce backend.
- **Mise à jour NF qui efface `nisma.json`** : utiliser `rsync` avec les `--exclude` ou préserver
  `public/nisma.json` ; sinon le bouton NISMA disparaît/« pas encore active ».

### 6.4 Fichiers préservés lors des mises à jour — récapitulatif

Ne jamais écraser ni supprimer les éléments suivants lors d'un build, d'une archive ou d'un
déploiement :

- `web/webroot/nisma.json` et `web/webroot/bugreport.json` (ainsi que `public/nisma.json` et
  `public/bugreport.json` sur La Forge) : configurations d'instance, développement local ou
  production. `build.sh`/`:web:syncJs` ne touchent pas à ces fichiers ; `sync_from_chouette.sh`
  les protège (`PRESERVE_LOCAL` par défaut = ces deux chemins) ; `tools/make_release_zip.py` et
  `Endless_Bloom/tools/version_deployment.py` les excluent des archives ; tout `rsync --delete`
  vers `public/` ou un webroot doit utiliser `--exclude='bugreport.json' --exclude='nisma.json'`.
- Sur La Forge, `public/bugreport.json` et `public/nisma.json` vivent dans le dépôt GitLab du
  site : une mise à jour de NF ne doit pas les effacer ni les remplacer par les valeurs de
  développement (`http://localhost:5080/`).
- Sur VirtuLab, le dossier privé du service PHP (`config.json`, `reports/`, `rate/`,
  `rate-login/`, `salt.txt`) et les `allowed_origins` configurés : sauvegarde datée avant toute
  mise à jour (`tar czf ...`), jamais dans la racine web ni dans une archive.
- Les secrets et données locales : `.bugreport-local/`, clés, jetons, `.env`, `certs/` ne sont
  jamais copiés, affichés ni commités.

Un fichier de configuration manquant côté NF ne doit pas être créé avec une URL inventée : la
fonctionnalité correspondante reste inactive (fenêtre « Cette fonctionnalité n'est pas encore
active ») tant que l'URL réelle n'est pas fournie et, pour le signalement, vérifiée par
`GET reportUrl?health=1`.

### 6.5 Mises à jour et retour arrière

- **Forge** : reconstruire NF, repousser `public/` ; GitLab Pages redéploie. Les fichiers
  `bugreport.json` et `nisma.json` de l'instance sont **conservés** : ne jamais les supprimer
  du dépôt Forge ni les écraser ; un `rsync --delete` doit les exclure
  (`--exclude='bugreport.json' --exclude='nisma.json'`), et les archives de release les
  omettent. `sync_from_chouette.sh` les préserve aussi côté poste local.
- **VirtuLab** : mise à jour des scripts PHP par rsync (ne pas écraser le dossier privé),
  redémarrage/rechargement de NISMA ; sauvegarder le dossier privé avant toute mise à jour
  (`tar czf ...`). Retour arrière : redéployer l'ancien `public/`/`admin.php`/binaire et
  restaurer la sauvegarde des données si nécessaire. Ne jamais réécrire l'historique partagé.
  Les données NF sont statiques (modèles `.nbd2` dans le navigateur ou la galerie) ; seul le
  service de signalement a des données à sauvegarder.

> 🤖 **ENCART IA — déploiement**
>
> - Vérifier **avant** d'annoncer une mise en service : `curl /api/health`, `curl
>   /api/session-config` (NISMA), chargement de l'URL Forge, `GET /bugreport.json` et
>   `/nisma.json`, précontrôle CORS `OPTIONS` et `POST` réel vers VirtuLab, bouton NISMA
>   visible, parcours navigateur complet. Un `systemctl start` réussi n'est pas une preuve de
>   fonctionnement.
> - L'URL dans `nisma.json` et l'origine dans `NISMA_ALLOWED_RETURN_ORIGINS` (ou
>   `nisma-config.json` en statique) sont un couple : changer l'une sans l'autre produit un
>   bouton muet ou un envoi refusé. De même, `bugreport.json` et `allowed_origins` côté PHP
>   sont un couple ; ne jamais mettre `*` dans les origines CORS.
> - NISMA doit être lancé avec `ContentRoot = NISMA_Ide` (WorkingDirectory ou `dotnet run
>   --project NISMA_Ide`) ; depuis un autre répertoire, aide/exemples sont vides et `wwwroot`
>   peut être introuvable. Derrière un sous-chemin, le proxy doit retirer le préfixe
>   (`proxy_pass http://127.0.0.1:5080/;`).
> - Ne pas exposer `NISMA_Ide/bin`, `.git`, ni le dossier privé `netbiodyn-bugreport` par le
>   serveur web ; ne pas servir NISMA sur un sous-chemin avec des chemins absolus NF.
> - Sur La Forge, le site doit rester sur un domaine unique à la racine (`/css`, `/js` absolus) ;
>   ne pas décocher « Utiliser un domaine unique » sans adapter `index.html`.
> - Signaler toute limite restante (ex. parcours navigateur manuel, pas de Playwright versionné,
>   `mail()` indisponible sur VirtuLab).

---

## 7. Vérification / recette minimale

```bash
# 1. NISMA
cd NISMA
DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1 dotnet build NISMA.sln        # 0 erreur
python3 NISMA_Ide/tests/verify_session.py                               # 228 contrôles

# 2. NF
cd ../Centyllion
./test.sh NF                                                            # 719 tests
./build.sh NF                                                           # bundle web

# 3. Export statique (optionnel)
cd ../NISMA
./publish_static.sh dist/static "http://localhost:8081"
# dossier NISMA/dist/static : index.html, app.js, nisma-wasm.js, _framework/, data/, nisma-config.json

# 4. Service PHP de signalement (local, si php est installé)
cd ../Centyllion/NetBioDyn_Forever
php -l tools/bugreport/common.php
php -l tools/bugreport/report.php
php -l tools/bugreport/admin.php
php -l tools/bugreport/setup.php
python3 tools/bugreport/tests/verify_cors.py                              # 13 contrôles CORS/stockage
```

Recette Forge + VirtuLab (après déploiement §6.1) :

1. `curl -s https://<forge>/nisma.json` et `/bugreport.json` → URLs VirtuLab ;
2. `curl -s -i -X OPTIONS https://virtulab.../<dossier>/report.php -H 'Origin: https://<forge>' -H 'Access-Control-Request-Method: POST'` → 204 + `Access-Control-Allow-Origin` exact ; un `POST` avec une origine non autorisée → 403 sans en-tête CORS ;
3. signalement depuis la page Forge → visible dans `admin.php` sur VirtuLab ;
4. bouton **Admin** → console VirtuLab ; bouton **NISMA editor** → session liée, compilation et envoi vers la fenêtre Forge (ou jeton en service) ;
5. `curl -s https://virtulab.../nisma/api/session-config` (ou `/api/session-config` à la racine) → `mode: service`, origine Forge présente.

Recette navigateur (service, après lancement §5) :

1. `http://localhost:8081` → bouton **NISMA editor** visible.
2. Clic → onglet NISMA lié : bandeau bleu, source pré-remplie si le modèle en porte une, bouton
   **Envoyer vers NetBioDyn** désactivé avant compilation.
3. Compiler : `1 agents · 2 comportements · …` ; cas d'erreur : ligne surlignée, onglet Problèmes.
4. Envoyer : si modèle non vide, confirmation « Replace the current model? » ; sinon réception
   directe. NF affiche le bandeau lié, Journal « NISMA model received. » ; Nouveau/Galerie/Import
   masqués, éditeurs et grille en lecture seule, simulation et Save As disponibles.
5. **Edit in NetBioDyn** → confirmation → éditeur déverrouillé ; modifier (ex. renommer un agent) ;
   clic sur **NISMA editor** → avertissement « NISMA source outdated ».
6. **Back to the NISMA editor** → source rechargée depuis le fragment ; fragment effacé de l'URL.
7. Repli jeton (fermer l'onglet NF ou ouvrir NISMA seule puis envoyer, service) : l'URL NF reçoit
   `from=nisma&handoff=…`, le jeton est consommé une fois, puis 404 au rejeu.

> 🤖 **ENCART IA — preuve de recette**
>
> - Les nombres attendus (719 tests NF, 228 contrôles NISMA) sont ceux de l'état de référence ;
>   si le compte diffère, lire le journal avant de conclure.
> - Un test navigateur réussi doit être décrit par ses observations réelles (texte du bandeau,
>   libellés, journal, absence/erreur du jeton) ; ne pas extrapoler.
> - Les parcours navigateur ne sont pas automatisés dans le dépôt (pas de Playwright versionné).

---

## 8. Dépannage

- **NuGet `NU1900`** au build NISMA : l'index de vulnérabilités est injoignable (hors ligne) ;
  sans effet. `Build succeeded` avec 4 warnings est normal dans ce cas.
- **Gradle `Could not download … No cached version available for offline mode`** (ex.
  `kotlinx-serialization-json-jvm:1.6.3`, `uuid-jvm:0.8.2`) : cache partiel ; lancer une fois en
  ligne `cd Centyllion/NetBioDyn_Forever && ./gradlew :core:jvmTest --console=plain`, puis
  `./test.sh NF`.
- **`NETSDK1147: wasm-tools-net8` (SDK 10)** : `publish_static.sh` choisit désormais la TFM du SDK
  (`net10.0`). Si tu forces net8.0 : `dotnet workload install wasm-tools-net8` puis
  `NISMA_WASM_TFM=net8.0 ./publish_static.sh dist/static "…"`.
- **`bundle WASM introuvable`** : publier `NISMA_Wasm` (`./publish_static.sh` le fait) ; l'export
  sans `--wasm` cherche la TFM publiée la plus récente avec un `dotnet.js`.
- **Export statique dans `NISMA_Ide/dist/static`** : ancien script (chemin relatif résolu depuis
  `NISMA_Ide` par `dotnet run`). Mettre à jour (`6580a24`+) ; le script absolutise la cible.
- **`ReactionTrajectoryTest` échoue sur `modele_complique_zombies.netbiodyn` (ou un autre)** :
  vérifier `git -C Centyllion/NetBioDyn_Forever status --short` et restaurer le fichier suivi avec
  `git -C Centyllion/NetBioDyn_Forever checkout -- NetBioDyn_Models/` (référence : modèle zombies
  `4035063fa04449a21cd218f90e1d9fd922e2410bb26fcd89e0daef7b2447ab47`, 31 720 octets).
- **`pre-push : REFUS — branches publiables : main mesure (pas <branche>)`** : éditer
  `.git/hooks/pre-push` du dépôt concerné (`ALLOWED="main mesure"` → ajouter la branche), garder le hook.
- **rsync `Permission denied` / code 23** : ancienne copie du script sans l'exclusion
  `.bugreport-local` ; relancer avec `RSYNC_EXTRA="--exclude=.bugreport-local"` puis laisser le
  rsync mettre le script à jour.
- **Bouton NISMA qui affiche « Cette fonctionnalité n'est pas encore active »** :
  `web/webroot/nisma.json` absent, JSON invalide ou `url` non absolue `http(s)://…` ; recharger,
  vérifier le JSON servi (`curl http://localhost:8081/nisma.json`).
- **Fenêtre « Cette fonctionnalité n'est pas encore active » pour le signalement** :
  `bugreport.json` absent/incomplet, URLs non absolues, sonde `GET reportUrl?health=1` en échec
  (CORS non autorisé, `admins` vide, stockage non inscriptible, backend arrêté) ; vérifier
  `GET https://<forge>/bugreport.json` ; vérifier que l'origine
  exacte de La Forge est dans `allowed_origins`/`BUGREPORT_ALLOWED_ORIGINS` sur VirtuLab et
  que le précontrôle `OPTIONS` répond 204 avec `Access-Control-Allow-Origin`. Un 403
  `{"ok":false,"error":"origin"}` confirme l'origine refusée ; `localhost` ≠ `127.0.0.1`,
  `http` ≠ `https`.
- **Page blanche / ressources 404 sur La Forge** : l'option « Utiliser un domaine unique »
  est décochée (site sous `/<projet>/` alors que `index.html` charge `/css` et `/js` à la
  racine), ou le dossier `public/` ne contient pas tout `web/webroot/` (`Gallery/`, `css/`,
  `js/`, `version.json`).
- **Administrateur bloqué à la connexion VirtuLab** : le code 2FA n'est pas envoyé — tester
  `mail()`/sendmail et `mail_from` (adresse du domaine) ; les rapports restent consultables
  dans le dossier privé. Vérifier aussi que `config.json` est dans le dossier privé déclaré
  par `bugreport-config.php`/`BUGREPORT_DATA_DIR`, lisible par PHP (0600) et que le dossier
  est inscriptible.
- **NISMA en sous-chemin VirtuLab : `/nisma/api/...` en 404** : le reverse proxy ne retire pas
  le préfixe ; utiliser `location /nisma/ { proxy_pass http://127.0.0.1:5080/; ... }` (barre
  finale) ou un sous-domaine dédié. Vérifier que `nisma.json` finit par `/` et que
  `NISMA_ALLOWED_RETURN_ORIGINS` contient l'origine exacte de La Forge.
- **NISMA ouvert mais pas de bandeau lié / pas de bouton d'envoi** : `nf_origin` n'est pas dans les
  origines autorisées (`GET /api/session-config`) ; en statique, vérifier `nisma-config.json`.
- **« envoi impossible en mode statique »** : NISMA statique ouvert sans `window.opener` ; rouvrir
  NISMA depuis NetBioDyn (`nisma.json` → URL statique) puis renvoyer.
- **Envoi refusé par jeton** : vérifier `Origin` côté serveur (pas d'en-tête CORS si origine hors
  allowlist), TTL 10 min, usage unique (`404` au rejeu), taille (nbd2 ≤ 5 Mo, source ≤ 1 Mo).
- **`git stash list` → « not a git repository »** : la racine `NetBioDyn_Simulators/` n'est pas un
  dépôt ; utiliser `git -C Centyllion/NetBioDyn_Forever stash list`.
- **Page blanche NF** : lire la console du navigateur (F12) ; une exception au chargement du bundle
  (ex. regex JS) donne une page blanche sans requête supplémentaire.

---

## 9. Encarts IA — résumé des pièges qui coûtent du temps

> 🤖 **ENCART IA — checklist avant de dire « terminé »**
>
> - [ ] État git vérifié dans chaque dépôt (`branch`, `log -1`, `status --short`) et mentionné.
> - [ ] `dotnet build NISMA.sln` : 0 erreur (NU1900 hors ligne expliqué si présent).
> - [ ] `python3 NISMA_Ide/tests/verify_session.py` : 228 contrôles.
> - [ ] `./test.sh NF` : 719 tests ; `./build.sh NF` vert.
> - [ ] Si export statique : `./publish_static.sh dist/static "<origines>"` vert, dossier complet,
>       `nisma-config.json` avec les bonnes origines.
> - [ ] `nisma.json` de NF cohérent avec l'URL NISMA (Forge→VirtuLab en production, ou local)
>       et origine correspondante dans NISMA (`NISMA_ALLOWED_RETURN_ORIGINS` ou `nisma-config.json`).
> - [ ] `bugreport.json` de NF cohérent avec les URLs VirtuLab (`report.php`, `admin.php`) et
>       origine exacte de La Forge dans `allowed_origins`/`BUGREPORT_ALLOWED_ORIGINS` du service PHP ;
>       précontrôle OPTIONS et POST testés.
> - [ ] Si déploiement Forge : `public/` contient tout `web/webroot/`, `.gitlab-ci.yml` conservé,
>       domaine unique coché ; si VirtuLab : dossier privé hors racine web, `php setup.php`/`config.json`,
>       `mail()` testé, NISMA derrière reverse proxy (préfixe retiré si sous-chemin).
> - [ ] Parcours navigateur complet observé (NF → NISMA → NF, verrou, déverrouillage, avertissement
>       source périmée).
> - [ ] Docs synchronisées : `INTEGRATION_NISMA.md`, `README.md`, `PROJECT_DOCUMENTATION.md`,
>       `help.html`, `NISMA_Ide/README.md`, `CONTINUATION.md`, `INSTALL.md`.
> - [ ] Rien de sensible dans les fichiers/modifications ; arbres git propres ; pas de push depuis
>       `chouette`.
> - [ ] Rapport court : faits, commandes, résultats réels, limites restantes.

> 🤖 **ENCART IA — en cas de blocage**
>
> Nommer l'obstacle exact (commande, code de sortie, message) et l'action minimale qui débloque.
> Ne pas répéter une commande en échec sans changer de stratégie ; ne pas fabriquer de résultat.
> Demander une décision uniquement si elle change l'action suivante ; sinon choisir l'option la
> plus sûre et l'annoncer explicitement.
