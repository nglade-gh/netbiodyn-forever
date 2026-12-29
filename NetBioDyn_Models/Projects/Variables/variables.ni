// Variables globales et matrices — démonstration de # variables,
// des propriétés typées (vecteurs, matrices) et des accès get(P, nom) / set(P, nom, valeur).
# declare
model "Variables et matrices" description "Seuil global, matrice de rotation et propriétés typées"
grid 20 20
seed 5
property position vector2 [0, 0]
property rotation matrix2 [[1, 0], [0, 1]]
property gain double 1.0
agent Proie [Lime] with position (2, 3), rotation ((0, 1), (-1, 0)), gain 2
agent Predateur [Crimson] mob 0.5

# variables
variable seuil double 2.5
variable actif bool true
variable etiquette string "cellule"
variable cible vector2 (4, 5)
variable direction vector3 [1, 0, -1]
variable orientation matrix2 ((0, -1), (1, 0))
variable repere matrix3 [[1, 0, 0], [0, 1, 0], [0, 0, 1]]
variable taille uint 3
variable offset int -1
variable force positiveDouble 0.5

# modifiers
every 5 steps: set(P, seuil, get(P, seuil) + 0.5)
when get(P, seuil) > 3 everywhere: set(P, actif, false)
when get(P, actif) is true everywhere: pause

# model
## croissance
Proie spawns when finds Proie >= 2 and get(P, seuil) > 1
Proie dies when get(P, actif) is true

## mutation
Proie -> Predateur when get(P, seuil) > 2 ; set(P, seuil, 0)

# start
10 Proie random
