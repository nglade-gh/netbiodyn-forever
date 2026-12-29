// Jeu de la vie piloté par modificateurs : 500 agents semés au pas 9, bloc des naissances
// activé au pas 11, bloc des morts activé au pas 41, puis 200 agents de plus tous les 50 pas.
// Note : `every 50 steps` tombe aussi aux pas 50 et 100 ; le modèle d'origine ne renforçait
// qu'à partir du pas 150 (formule step%50==0 && step>100), non exprimable en déclencheur NISMA.
# declare
model "Game of Life using Modifiers" description "Jeu de la vie piloté par modificateurs : semis au pas 9, naissances activées au pas 11, morts au pas 41, renfort tous les 50 pas" 
grid 100 100
agent Agent [SpringGreen]

# modifiers
at step 1: deactivate naissance ; deactivate mort
at step 9: add 500 Agent in square (0,0)-(99,99)
at step 11: activate naissance
at step 41: activate mort
every 50 steps: add 200 Agent in square (0,0)-(99,99)

# model
## naissance
Agent spawns when finds 3 Agent

## mort
Agent dies when finds Agent < 2 or finds Agent > 3
