# Dictyostelium hybrid v2 — slug auto-organisé

Modèle hybride agent / champs : des amibes chimiotactiques s'agrègent sous l'effet de vagues de
cAMP, se différencient en prestalk et prespore **par la densité locale**, puis culminent en tige
et spores. Aucun temps de phase ni direction de migration n'est imposé : le déclenchement vient
d'une mesure de densité intégrée, et la motilité d'un champ cAMP entretenu par le cœur prestalk.

```mermaid
flowchart TD
    A["Amibes isolées (chimiotaxie cAMP)"] --> B["agrégats compacts"]
    B --> C{"mean(agg) > seuilAgreg ?"}
    C -- non --> A
    C -- oui --> D["phase slug : différenciation par densité"]
    D --> E["cœur dense → prestalk / couronne → prespore"]
    E --> F["cœur prestalk : source de cAMP, biais pacemaker"]
    F --> G{"mean(agg) > seuilCulm ?"}
    G -- non --> E
    G -- oui --> H["culmination : tige + spores"]
```

| Élément | Rôle |
|---|---|
| `dens` | densité locale (voisins 3×3), EDO d'agent |
| `agg` | intégrateur lent de `dens` (constante de temps ~400 pas) |
| `fate`, `stage` | destin et stade, EDO mises à jour par la différenciation |
| modificateurs | deux seuils seulement, sur `measure("Agregation","densite")` = `mean(agg)` |
| champ `cAMP` | vagues entretenues par l'oscillateur FHN `act`/`rep` |
| comportements 4–7 | prestalk, prespore, tige, spores |

## Références

- Siegert F., Weijer C. J. (1992). Three-dimensional scroll waves organize *Dictyostelium* slugs.
- Dormann D., Vasiev B., Weijer C. J. (2001). The control of chemotactic cell movement during
  *Dictyostelium* morphogenesis.
- Vasiev B., Weijer C. J. (1999). Modeling chemotactic cell sorting during *Dictyostelium*
  aggregation.
- Vasiev B., Weijer C. J. (2003). Modelling of *Dictyostelium discoideum* slug migration.
- Savill N. J., Hogeweg P. (1997). Modelling morphogenesis: from single cells to crawling slugs.
- Weijer C. J. (2004). *Dictyostelium* morphogenesis.

## Limite connue

La différenciation et la culmination émergent ; la migration collective du slug n'émerge pas
(aucune action atomique de poussée dans le moteur). Détail dans `NISMA/docs/dictyostelium-slug.md`.
