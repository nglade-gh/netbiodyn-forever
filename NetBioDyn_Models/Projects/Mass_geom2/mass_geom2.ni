// Démo fondée sur MASS_geom2 (Galerie de NetBioDyn Forever) : deux agents massifs,
// trois capteurs, deux géométries dont les cibles agents lisent la propriété masse
// (prédicats masse >= 15 et masse >= 20), et un export CSV toutes les 10 étapes.
//
// Les règles de masse montrent le nouveau vocabulaire des propriétés d'agent :
// prédicat sur la propriété (masse >= 30, masse < 25) et action d'écriture
// (set masse masse / 2). Les proies grossissent, les prédateurs gagnent de la masse
// au voisinage d'une proie puis se divisent en perdant la moitié de leur masse ;
// une proie mûre (masse >= 25) meurt au voisinage d'un prédateur.
# declare
model "MASS_geom2" description "Proies et prédateurs massifs : capteurs, géométries à prédicat de masse, export"
grid 100 100
seed 12
property masse double 20.0
agent Proie [Lime] with masse 10 mob 0.8
agent Predateur [Crimson] with masse 20 mob 1

# measures
## Mesure masses
shape circle 49 53 19
shape rect 40 70 59 72 mode sub
property mesure_masses sum masse

## Mesure predateurs
shape circle 49 53 19
shape rect 40 70 59 72 mode sub
property mesure_predateurs count Predateur

## Mesure Age moyen
shape circle 49 53 19
shape rect 40 70 59 72 mode sub
property age_moyen mean age

# geometries
## Géométrie_Cell
shape rect 29 30 69 69
shape circle 49 53 19 mode sub
target agent Proie blocked predicate "get(\"masse\")>=15"
target agent Predateur blocked

## Géométrie_Mb
shape line 38 70 22 0
target agent Proie blocked predicate "get(\"masse\")>=20"
target agent Predateur blocked

# exports
## Export de données
file "export_0.csv"
predicate "step%10==0"
column Proies agent_count Proie
column Predateurs agent_count Predateur
column Masses agent_property masse sum
column ageAt_15_15 formula number "ageAt(15,15)"

# model
## croissance
Proie -> Proie when masse < 25 ; set masse masse + 1

## predation
Predateur -> Predateur when masse < 30 and finds Proie >= 1 ; set masse masse + 2

## mort
Proie dies when masse >= 25 and finds Predateur >= 1

## division
Predateur -> Predateur when masse >= 30 ; set masse masse / 2

# start
70 Proie random
8 Predateur random
