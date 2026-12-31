# Règles de contribution — branches protégées et pull requests

Les branches **`main` de NetBioDyn Forever** et **`master` de NISMA** sont
protégées (rulesets GitHub : mises à jour et suppressions restreintes, pas de
force-push ; seul l'administrateur du dépôt peut les contourner).

Un collaborateur extérieur (humain ou IA extérieure) **peut** :

- créer une branche dont le nom n'est **pas** `main` (NetBioDyn Forever) ou
  `master` (NISMA) ;
- commiter et pousser sur cette branche ;
- ouvrir ensuite une **pull request** vers `main` (NetBioDyn Forever) ou
  `master` (NISMA).

Il **ne peut pas** pousser directement sur `main`/`master`, ni y fusionner :
seul Nicolas Glade peut le faire.

Flux de travail :

```bash
git switch -c ma-feature
# ... commits ...
git push -u origin ma-feature
# ouvrir une pull request vers main (NetBioDyn Forever) ou master (NISMA)
```

Pour le **langage NISMA** (mode legacy), voir également
`NISMA/NOTICE-LANGAGE.md` : une proposition sur une branche et une pull request
reste possible, mais aucune modification du langage ne doit être fusionnée sans
l'accord explicite de Nicolas Glade.
