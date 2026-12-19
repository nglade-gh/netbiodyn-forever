# INSTALL — installer, compiler, configurer, lancer et déployer NetBioDyn Forever + NISMA

Document opérationnel pour la pile **NetBioDyn Forever** (SPA statique Kotlin/JS) et **NISMA**
(service ASP.NET de compilation NISMA, ou export statique WASM), avec la session liée entre les
deux. Il s'adresse à un humain comme à une IA qui doit exécuter l'installation complète.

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

État de référence (19 décembre 2026 ; à revérifier par `git log`) :

- `Centyllion/NetBioDyn_Forever` — branche `main`, intégration NISMA fusionnée (`5ec4a2a1`), config
  locale `nisma.json` (`e2eae7ea`) ; 664 tests noyau.
- `NISMA` — branche `master` (`6580a24`) ; service, tests `verify_session.py`, export statique.
- `Centyllion/Endless_Bloom` — branche `main` (`ea373a752`), hors périmètre NISMA.
- Dépôts : NF `https://github.com/nglade-gh/netbiodyn-forever.git`, NISMA
  `https://github.com/nglade-gh/NISMA.git`, EB `https://github.com/nglade-gh/centyllion-app-EH.git`.

---

## 0. Architecture en une page

```
NetBioDyn Forever (statique, web/webroot)            NISMA (ASP.NET, NISMA_Ide)
  bouton « NISMA editor » (si nisma.json url)  ──►   http://localhost:5080/  (service)
  aperçu verrouillé, réception postMessage/jeton      ou export statique WASM (publish_static.sh)
        ▲                                                   │
        └──────────── modèle compilé + source .ni ◄────────┘
```

- **NF** : SPA statique (`web/webroot`, bundle `js/centyllion/centyllion.js`). Aucun backend
  d'exécution en production ; `serve.py` n'est qu'un serveur de développement.
- **NISMA** a trois usages (détail : `Centyllion/NetBioDyn_Forever/INTEGRATION_NISMA.md`) :
  1. **lié à NetBioDyn** — session liée sans authentification (nonce par onglet, source dans le
     fragment `#source=`, retour par `postMessage`, repli par jeton `/api/handoff` en service) ;
  2. **autonome sur serveur** — même service, URL nue, utilisable sans NetBioDyn (étudiants) ;
  3. **statique (option)** — dossier autonome sans serveur applicatif, compilation par
     `NISMA_Wasm` (WebAssembly .NET 8/9/10), données JSON générées à l'export ; session liée par
     `postMessage` uniquement.
- **Aucune authentification** : la confiance repose sur l'origine allowlistée côté NISMA, le nonce
  d'onglet et le caractère éphémère du jeton (mémoire, TTL 10 min, usage unique).

---

## 1. Prérequis

| Outil | Version / rôle | Vérification |
|---|---|---|
| Linux (Ubuntu testée) + shell POSIX | | `uname -a` |
| Git | clone, branches, hooks | `git --version` |
| Python 3 | `serve.py`, tests `verify_session.py`, `http.server` | `python3 --version` (≥ 3.10) |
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
  `NISMA` (`NISMA_BRANCH=master`), `NetBioDyn_Design` : la branche attendue est vérifiée des deux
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
git -C NISMA checkout master            # branche de travail NISMA
# optionnel, hors NISMA :
git clone https://github.com/nglade-gh/centyllion-app-EH.git Centyllion/Endless_Bloom
```

Les modèles de référence ne sont pas dans un dépôt git : copier `NetBioDyn_Models/` depuis une
machine de confiance (il sert `ReactionTrajectoryTest`, 8 fichiers `.netbiodyn`). Sans ce dossier,
le test se termine sans échec (il s'ignore) mais la non-régression n'est pas vérifiée.

```bash
scp -r chouette:Documents/Prog/Simulateurs/NetBioDyn_Simulators/NetBioDyn_Models/. NetBioDyn_Models/
```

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
> - Les modèles de `NetBioDyn_Models/` ne sont jamais écrasés par la synchro (`--ignore-existing`) :
>   une copie locale ancienne peut faire échouer `ReactionTrajectoryTest` (voir §8).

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
./test.sh NF        # suite noyau complète : 664 tests attendus
./build.sh NF       # :core:jvmTest + :web:jsBrowserProductionWebpack + :web:syncJs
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

- C'est la valeur livrée par défaut (commit `e2eae7ea`). Remplacer par l'URL publique de NISMA en
  déploiement (`https://nisma.example/`) ou par l'URL de l'export statique
  (`http://localhost:8080/`).
- Fichier lu au chargement de la page (`GET nisma.json`, `cache: no-store`) : aucun rebuild n'est
  nécessaire après édition, un rechargement de page suffit.
- Fichier absent, vide ou `url` vide → bouton **NISMA editor** masqué et aucun autre changement.
- Fichier suivi par Git : une modification locale apparaît dans `git status`. Pour un déploiement,
  c'est une configuration d'instance à conserver hors du dépôt ou à commiter explicitement.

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
  n'importe quel serveur statique. `index.html` référence `/css/…` et `/js/…` **à la racine du
  domaine** : servir dans un sous-répertoire casse l'application ; utiliser un sous-domaine dédié.
  Mettre `Cache-Control: no-cache` sur `index.html`, les `.js`, `nisma.json`, `version.json`.
- Les polices d'icônes FontAwesome sont chargées depuis `use.fontawesome.com` (autoriser le domaine
  ou héberger localement).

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

### 6.1 Option A — NF statique + NISMA service (déploiement recommandé)

1. **Construire** NF (`./build.sh NF`) et NISMA (`dotnet build NISMA.sln -c Release`).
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

3. **NISMA** : conserver un clone du dépôt sur le serveur (les exemples, l'aide et les tutoriels
   sont lus dans l'arbre : `scripts/`, `tutorials/`, `GUIDE.md`, `LANGAGE.md`, `GLOSSAIRE.md`).
   Construire en Release, puis lancer le binaire avec `ContentRoot = NISMA_Ide` :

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
   Environment=NISMA_ALLOWED_RETURN_ORIGINS=https://netbiodyn.example
   Restart=on-failure
   NoNewPrivileges=true
   PrivateTmp=true

   [Install]
   WantedBy=multi-user.target
   ```

   ```bash
   sudo systemctl daemon-reload && sudo systemctl enable --now nisma
   curl -s http://127.0.0.1:5080/api/session-config
   ```

4. **Reverse proxy NISMA** (HTTPS) vers `127.0.0.1:5080` sur `nisma.example` (transmettre `Origin`,
   ne pas mettre en cache ; le service pose déjà `Cache-Control: no-store` sur ses fichiers et
   `Vary: Origin` sur les réponses de jeton).
5. **Origines** : `nisma.json` pointe vers `https://nisma.example/` ; `NISMA_ALLOWED_RETURN_ORIGINS`
   contient `https://netbiodyn.example` (et `http://localhost:8081` si dev sur le même serveur).
6. **Vérifier après déploiement** :
   - `curl -s https://nisma.example/api/session-config` : `mode: service`, origine NF présente ;
   - chargement de `https://netbiodyn.example/` : bouton **NISMA editor** visible ;
   - parcours complet compilation → envoi → verrou ; texte source absent des journaux serveur
     (fragment `#source=` jamais envoyé) ; jeton consommé une seule fois.

### 6.2 Option B — NF statique + NISMA statique (sans serveur applicatif NISMA)

1. `./publish_static.sh dist/static "https://netbiodyn.example"` (origines NF définitives).
2. Copier `dist/static/` sur un hébergement statique (nginx/Apache ; racine ou sous-répertoire, les
   chemins de NISMA sont relatifs). Servir avec `Cache-Control: no-cache` au moins sur
   `index.html`, `app.js`, `nisma-wasm.js`, `nisma-config.json`, `data/*.json` ; `_framework/`
   peut être mis en cache avec des en-têtes longs.
3. `nisma.json` de NF : URL publique de ce dossier. Vérifier HTTPS des deux côtés.
4. En statique : pas de `/api/handoff` (pas de jeton), pas de limite de débit serveur ; le
   compilateur tourne dans le navigateur (WASM ~ 4,6 Mo à télécharger une fois).
5. Limites connues : pas de mesure centralisée des usages ; portabilité navigateur WASM (Chrome/
   Firefox/Edge récents) ; serveur web requis pour `fetch` des JSON (ouverture `file://` non
   supportée).

### 6.3 Mises à jour et retour arrière

- Mise à jour : `git pull --ff-only` (ou synchro `sync_from_chouette.sh`) sur le serveur, rebuild,
  redéploiement du dossier statique et redémarrage du service NISMA ; vérifier les tests et le
  parcours navigateur.
- Retour arrière : redéployer l'ancien dossier `webroot`/`dist/static` et redémarrer l'ancien
  binaire (conserver la version précédente du Répertoire de Release) ; ne jamais réécrire
  l'historique partagé. Les données sont statiques (modèles `.nbd2` dans le navigateur ou la
  galerie), aucun schéma de base à migrer.

> 🤖 **ENCART IA — déploiement**
>
> - Vérifier **avant** d'annoncer une mise en service : `curl /api/health`, `curl
>   /api/session-config`, chargement de l'URL NF, bouton NISMA visible, test navigateur complet.
>   Un `systemctl start` réussi n'est pas une preuve de fonctionnement.
> - L'URL dans `nisma.json` et l'origine dans `NISMA_ALLOWED_RETURN_ORIGINS` sont un couple :
>   changer l'une sans l'autre produit un bouton muet ou un envoi refusé (côté NF ou côté jeton).
> - NISMA doit être lancé avec `ContentRoot = NISMA_Ide` (WorkingDirectory ou `dotnet run
>   --project NISMA_Ide`) ; depuis un autre répertoire, aide/exemples sont vides et `wwwroot`
>   peut être introuvable.
> - Ne pas exposer `NISMA_Ide/bin` ni `.git` par le serveur web ; ne pas servir NISMA sur un
>   sous-chemin avec des chemins absolus NF.
> - Signaler toute limite restante (ex. parcours navigateur manuel, pas de Playwright versionné).

---

## 7. Vérification / recette minimale

```bash
# 1. NISMA
cd NISMA
DOTNET_SYSTEM_GLOBALIZATION_INVARIANT=1 dotnet build NISMA.sln        # 0 erreur
python3 NISMA_Ide/tests/verify_session.py                               # 228 contrôles

# 2. NF
cd ../Centyllion
./test.sh NF                                                            # 664 tests
./build.sh NF                                                           # bundle web

# 3. Export statique (optionnel)
cd ../NISMA
./publish_static.sh dist/static "http://localhost:8081"
# dossier NISMA/dist/static : index.html, app.js, nisma-wasm.js, _framework/, data/, nisma-config.json
```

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
> - Les nombres attendus (664 tests NF, 228 contrôles NISMA) sont ceux de l'état de référence ;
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
  copie locale ancienne dans `NetBioDyn_Models/` (jamais écrasée par la synchro). Comparer
  `sha256sum` avec la référence (modèle zombies : `4035063fa04449a21cd218f90e1d9fd922e2410bb26fcd89e0daef7b2447ab47`,
  31 720 octets) puis copier depuis `chouette` : `scp chouette:Documents/Prog/Simulateurs/NetBioDyn_Simulators/NetBioDyn_Models/<fichier> NetBioDyn_Models/`.
- **`pre-push : REFUS — branches publiables : main mesure (pas <branche>)`** : éditer
  `.git/hooks/pre-push` du dépôt concerné (`ALLOWED="main mesure"` → ajouter la branche), garder le hook.
- **rsync `Permission denied` / code 23** : ancienne copie du script sans l'exclusion
  `.bugreport-local` ; relancer avec `RSYNC_EXTRA="--exclude=.bugreport-local"` puis laisser le
  rsync mettre le script à jour.
- **Bouton NISMA absent** : `web/webroot/nisma.json` absent/vide ou `url` vide, ou cache du
  navigateur ; recharger, vérifier le JSON servi (`curl http://localhost:8081/nisma.json`).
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
> - [ ] `./test.sh NF` : 664 tests ; `./build.sh NF` vert.
> - [ ] Si export statique : `./publish_static.sh dist/static "<origines>"` vert, dossier complet,
>       `nisma-config.json` avec les bonnes origines.
> - [ ] `nisma.json` de NF cohérent avec l'URL NISMA (service 5080 ou statique 8080) et origine
>       correspondante dans NISMA.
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
