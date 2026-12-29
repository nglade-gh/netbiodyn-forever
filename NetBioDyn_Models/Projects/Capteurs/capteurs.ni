// Mesures, géométrie et export — démonstration des sections # measures, # geometries, # exports.
# declare
model "Capteurs et export" description "Zone de mesure, mur et suivi CSV"
grid 30 30
seed 3
property masse 20
agent Proie [Lime] with masse 20
agent Predateur [Crimson] mob 0.5
field IL2 [SkyBlue] diff 0.3 life 4 dirs 8

# measures
## Zone
description "zone centrale"
shape circle 15 15 8
shape rect 12 12 18 18 mode sub
shape rect 0 0 5 5 outline
property proies count Proie
property masse_totale sum masse
property surface area
cadence 2

## Predateurs
shape point 3 3
property preds density Predateur

# geometries
## Mur
shape line 5 5 20 0
target agent Proie blocked
target agent Predateur open
target agent all blocked predicate "get(\"masse\")>10"
target field IL2 dirichlet 0.5
target field all neumann predicate "field(0)>0"

# exports
## Suivi
file "suivi.csv"
separator semicolon
decimal comma
predicate "step % 2 == 0"
column pas step
column total total_agents
column proies agent_count Proie
column x position_x Predateur
column y agent_position_y
column masse agent_property masse sum Proie
column zone measure Zone proies
column champ field IL2 mean
column libre formula number "step * 2"
column bool formula boolean "true"

# modifiers
every 5 steps: add 2 Proie in square (2,2)-(5,5)
at step 3: capture

# model
## croissance
Proie spawns when finds Proie >= 2

# start
30 Proie random
