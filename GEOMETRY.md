# Géométries — frontières éditables et conditions aux limites

Document de conception — décisions du 15 décembre 2026, simplifié le 16 décembre 2026. Statut :
implémenté en NF et EB (noyau, modificateurs, éditeur, superposition, aide).
Vocabulaire : **géométrie** (anglais `Geometry`) = l'élément de modèle, visible dans l'explorateur ;
**masque** = ses formes (`shapes`) ; **cibles** = sa table de conditions (`targets`) ; **paroi** = la
condition aux limites elle-même, comme aujourd'hui sur les côtés de la grille.

## 1. Principe

Aujourd'hui les parois n'existent qu'aux bords de la grille, par élément (`Grain`/`Behaviour` :
ouvert/fermé ; `Field` : `NEUMANN`/`TORIC`/`DIRICHLET` + valeur par côté). Une **géométrie** ajoute
des parois **n'importe où dans la grille** : un **masque de cases** et **une seule table de cibles**
valable pour tout ce masque.

**Décisions** (validées) :

1. **L'élément de modèle est la `Geometry`** : un masque et une table de cibles, pas de subdivision
   par forme ni par « boundary ». Une géométrie définit un seul comportement pour les agents et un
   seul pour les champs, appliqué à l'ensemble du masque ; la table garde des cibles par type
   d'agent et par champ, pour donner des comportements différents aux agents ou aux champs dans une
   même géométrie.
2. **Cases épaisses** : le masque est un ensemble de formes comme ceux des mesures (point, ligne,
   stencil, rectangle, cercle, Add/Sub, ordre), `MeasureShape` réutilisé. Pas d'arêtes de cases :
   une case-frontière n'appartient plus au domaine.
3. **Conditions** : celles des parois existantes. Agents : `fermé` (défaut) / `ouvert`. Champs :
   `N` (aucun flux, défaut) / `T` (transparent) / `D` (valeur imposée).
4. **Lettre d'activation** : `G`, pour la géométrie. `Set(G, id, ON|OFF)` et `IsActive(G, id)`.
5. **Cibles nommées explicitement** : ce qui n'est pas nommé reçoit la règle par défaut,
   **imperméable pour tout, des deux côtés**.
6. **Plusieurs géométries** : pour des conditions différentes selon l'endroit ou le type, on pose
   plusieurs géométries. Quand deux géométries actives se recouvrent avec des conditions
   différentes, **la plus basse dans l'explorateur l'emporte** ; un avertissement au diagnostic
   signale le recouvrement.
7. **Éditable à l'exécution** : `Set(G, id, ON|OFF)` pour éteindre/allumer ; `SetBoundary(G, id,
   champ, Mode[, valeur])` pour changer l'état d'un champ en cours de route.

## 2. Les objets

```
Geometry(
  id: Int = 0,
  name: String = "",
  description: String = "" (non encodée si vide),
  enabled: Boolean = true,
  shapes: List<MeasureShape> = emptyList(),   // le masque, repli ordonné Add/Sub
  targets: List<BoundaryTarget> = emptyList(),// table de conditions pour tout le masque
)
```

- `Geometry.label` : le nom, ou à défaut « Geometry $id » (comme les mesures).
- `BoundaryTarget` : union typée, encodée avec un discriminant `type` :
  - `agent` : `grain: Int?` (null ou absent = tous les types) + `open: Boolean = false` ;
  - `field` : `field: Int?` (null ou absent = tous les champs) + `mode: "n"|"t"|"d"` +
    `value: Double?` (pour `d`).
- Règles de précédence dans la table : la dernière cible nommée qui correspond l'emporte (un
  `field: null` puis `field: 2` en `D` : le champ 2 est en Dirichlet, les autres en défaut).
- Pas de cibles nommées = géométrie imperméable pour tout (cas courant : un mur).
- `enabled` est porté par la géométrie (toute la géométrie s'éteint d'un coup).
- Ancienne forme (`boundaries`, 15 décembre 2026) : lue et migrée au chargement — voir §5 ;
  `LegacyBoundary` ne sert qu'à cela.

## 3. Sémantique du masque

- Le masque est le repli ordonné des formes (`shapes`), comme celui d'une mesure : `ADD` pose la
  case, `SUB` la retire — un disque en retrait perce un trou dans un rectangle plein.
- `MeasureShape.Rect` et `MeasureShape.Circle` portent un drapeau `fill` : la forme est pleine, ou
  réduite à son contour (l'anneau du disque), comme dans la barre de dessin (`rectangleRows`,
  `circleRows`). La clé `fill` est absente du fichier quand la forme est pleine : un modèle écrit
  avant le drapeau garde son sens. L'éditeur crée les formes **vides** (`fill = false`).
- Le simulateur replie les géométries actives dans l'ordre (la dernière de la liste l'emporte case
  par case) puis les formes de chacune : une forme `SUB` retire la case du total, y compris d'une
  géométrie précédente.
- Une case-frontière est **infranchissable pour un type fermé** : un agent de ce type ne peut ni
  y entrer ni en sortir — le déplacement spontané (réaction vers une case vide voisine), `Move`,
  `Add`, `AddRect`, `AddCircle`, collage `Paste` et `AsAgent` la refusent. Un agent qui s'y
  trouve déjà **n'est pas retiré** : il y reste immobile tant que la frontière lui est fermée
  (aucun avertissement, il reste un agent comme les autres pour `count(...)` et les champs).
- Un type **`ouvert`** passe : il entre sur la case-frontière, y séjourne et en sort librement.
- Les champs voient la case-frontière comme une paroi (§ ci-dessous) ; ils ne s'y produisent ni ne
  s'y atténuent.
- **Champs** : quatre arêtes par case-frontière.
  - `N` : aucun flux entre la case-frontière et ses voisines ;
  - `T` : la case se comporte comme une case ordinaire (le champ la traverse) ;
  - `D(valeur)` : la case est un **ghost** maintenu à `valeur` à la fin de chaque pas ; le flux
    qu'elle émet vers ses voisines reste réglé par leur propre état, et une case `T` voisine reçoit
    ce flux normalement.
- **Géométries et parois de grille** se superposent : une géométrie qui touche le bord ne change
  rien au côté, elle ajoute ses cases.
- **Rewind** : la géométrie n'a pas d'état d'exécution à restaurer (hors `enabled`, remis à sa valeur
  du modèle comme les autres cibles). `reset()` n'a donc rien de plus à faire pour elle.

## 4. Exécution et ordre

- Posées au début de la simulation (après les parois de bord), actives dès le premier pas.
- Une géométrie éteinte rend ses cases ordinaires ; ses voisins redeviennent accessibles.
- Un changement de condition par `SetBoundary(G, ...)` prend effet au pas suivant (il modifie la
  table effective, pas le masque) ; il s'applique au champ nommé sur la géométrie, pour toutes ses
  cases (`champ = -1` : tous les champs).
- **Priorité** : un seul état effectif par case ; entre deux géométries qui se recouvrent, **la plus
  basse dans l'explorateur** (la dernière de la liste) l'emporte ; `Set(G, ...)` n'en change pas la
  priorité.

## 5. Modèle de fichier (`.nbd2`)

Clé facultative `geometries`, absente si vide (comme `measures`) :

```json
"geometries": [
  { "id": 0, "name": "Membrane",
    "shapes": [ { "type": "line", "x": 50, "y": 0, "w": 0, "h": 99 } ],
    "targets": [ { "type": "agent", "grain": 0, "open": true },
                 { "type": "field", "field": 1, "mode": "d", "value": 0.5 } ] }
]
```

Ancien format (la liste `boundaries`, 15 décembre 2026) : lu et migré au chargement — les formes des
boundaries sont mises à la suite dans `shapes`, leurs cibles à la suite dans `targets` (la règle
« la dernière nommée l'emporte » garde la priorité de la dernière boundary). La clé `boundaries`
n'est jamais écrite.

## 6. Interface

- **Explorateur** : section **Géométries** (EN *Geometries*) dans le modèle, visible en mode normal
  comme les mesures ; ligne = nom, résumé (« 2 shapes · 1 target »), croix de suppression.
- **Éditeur** : nom, description, commutateur `Active` ; puis le **masque** — une liste de formes
  (type, champs `x, y, w, h, r`, mode Add/Sub, interrupteur `Fill` pour le rectangle et le cercle —
  vide par défaut —, monter/descendre, aperçu du masque) ; puis les **conditions aux limites** — la
  table de cibles (lignes `agent` : type ou tous, fermé/ouvert ; `field` : champ ou tous, N/T/D +
  valeur), ajout et suppression ; diagnostic.
- **Vue de simulation** : liste **Géométrie** dans la barre d'affichage, superposant le masque de la
  géométrie choisie (teinte distincte de celle des mesures), et d'elle seule ; son entrée **All**
  teint les cases-frontières de toutes les géométries actives à la fois (même teinte).
- Aide contextuelle de l'éditeur, `help.html` §12, `README` §4.12.

## 7. Validation et diagnostic

- géométrie sans forme : avertissement (« cette géométrie n'a pas de forme ») ;
- stencil illisible ; cercle de rayon < 1 (mêmes règles que les mesures) ;
- cible `agent`/`field` citant un identifiant inexistant : erreur ;
- `field` en `D` sans valeur : erreur ; valeur sur un mode non `D` : erreur ;
- recouvrement de deux géométries actives aux conditions différentes : avertissement (la plus basse
  dans l'explorateur l'emporte).

## 8. Performance

- Drapeau `hasGeometry` : modèles sans géométrie → aucun changement, aucun test supplémentaire dans
  les boucles chaudes (parois de bord comme aujourd'hui).
- Avec géométries : un `IntArray` par case (index de la géométrie effective, -1 sinon) consulté dans
  le mouvement et dans la diffusion des champs ; un test d'index par direction et par case. La table
  est recalculée quand une forme change ou qu'une géométrie est allumée/éteinte, pas à chaque pas.
- Coût à mesurer avant/après sur un modèle 100 × 100 avec une géométrie.

## 9. Plan par étapes

1. Noyau : `Geometry`/`BoundaryTarget`, masque, sémantique agents et champs, sérialisation,
   diagnostic ; tests (paroi fermée, Dirichlet, transparent, géométrie éteinte, ordre de
   recouvrement).
2. Modificateurs : `Set(G, id, ON|OFF)`, `IsActive(G, id)`, `SetBoundary(G, id, champ, Mode[, valeur])`.
3. Éditeur (masque + cibles), section explorateur, aperçu et superposition ; aide et `help.html`.
4. Portage EB.

## 10. Hors périmètre pour l'instant

- Arêtes d'épaisseur nulle entre deux cases (une interface fine) — laissé pour plus tard.
- Perméabilité partielle (au lieu de bloquer/passer) sur une case-frontière.
- Réaction chimique à la paroi (transformation d'un agent qui touche le bord) — exprimable par un
  comportement, pas par la géométrie.
