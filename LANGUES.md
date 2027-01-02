# Langues de l'interface et de l'aide NetBioDyn

L'interface propose dix langues : anglais 🇬🇧, français 🇫🇷, italien 🇮🇹, allemand 🇩🇪,
espagnol 🇪🇸, portugais 🇵🇹, arabe 🇸🇦 (texte droite à gauche, interface LTR), chinois simplifié 🇨🇳,
japonais 🇯🇵 et coréen 🇰🇷. Le choix est mémorisé dans `localStorage` (`netbiodynLanguage`)
et recharge l'interface en conservant le modèle et le niveau d'expertise en cours.

## Modules de langue JSON

Les traductions sont des **fichiers JSON externes** dans `web/webroot/langues/` :

- `index.json` : liste des langues (code, libellé, drapeau, direction) ;
- `<code>.json` : module d'une langue ;
- `_template.json` : modèle complet à télécharger (interface + aide), en français.

Un module contient :

```json
{
  "schema": 1,
  "kind": "netbiodyn-language",
  "source": "fr-FR",
  "code": "it-IT",
  "label": "Italiano",
  "flag": "🇮🇹",
  "direction": "ltr",
  "author": "",
  "version": "1.0",
  "interface": { "Save": "Salva" },
  "help": {
    "title": "NetBioDyn — Aiuto",
    "heading": "NetBioDyn — Aiuto",
    "subtitle": "…",
    "nav": "<a href=\"#intro\">…</a>",
    "main": "<section>…</section>"
  },
  "tutorials": { "Create a simple bacterias simulation": "Crea una semplice simulazione di batteri" }
}
```

- `interface` : clés i18n stables (leur valeur française d'origine est conservée dans le
  catalogue de travail) ; les valeurs sont injectées dans `Locales` via
  `tools/generate_langues.py` qui génère `core/.../i18n/GeneratedLocales.kt`.
- `help` : aide complète traduite (titre, en-tête, sommaire et corps HTML). `web/webroot/help.js`
  charge le module de la langue active et remplace le contenu de `help.html` ; le sélecteur de
  la page d'aide utilise le même `netbiodynLanguage`.
- `tutorials` : textes des tutoriels interactifs (titres, étapes, introductions, conclusions)
  indexés par la clé i18n utilisée dans le code des tutoriels ; ils sont fusionnés avec
  `interface` par `tools/generate_langues.py`. Le parcours (sélecteurs et validations) reste dans
  le code Kotlin ; seuls les textes sont modulaires. Les noms d'agents et de propriétés créés par
  les tutoriels (`Proie`, `Prédateur`, `masse`, etc.) restent identiques dans toutes les langues
  pour correspondre au modèle construit.
- Le bouton 📄 du sélecteur de langue et de la page d'aide télécharge `langues/_template.json`.
- **Les commandes NetBioDyn** (prédicats, actions, formules), **le langage NISMA** et les clés
  JSON `.nbd2` restent en anglais ; seuls l'interface, l'aide et les tutoriels sont traduits.

### Régénérer le code Kotlin

```bash
python3 tools/generate_langues.py
./gradlew --offline :core:jvmTest :web:compileKotlinJs
```

`GeneratedLocales.kt` est généré : ne pas l'éditer à la main. Le test `LocalesTest` vérifie les
dix langues, les codes, les libellés, les drapeaux et `isRtl`.

## Créer et proposer une langue

1. Télécharger `langues/_template.json` depuis l'interface (📄) ou la page d'aide.
2. Renommer le fichier avec le code de la langue (par exemple `nl-NL.json`), renseigner `code`,
   `label`, `flag`, `direction`, `author` et `version`.
3. Traduire les valeurs de `interface` et les champs `help` sans modifier les clés.
4. Proposer le module sur le forum **La Forge Edu** aux mainteneurs (Pascal Ballet et
   Nicolas Glade), qui vérifient et intègrent le fichier dans `langues/` et `index.json`.
