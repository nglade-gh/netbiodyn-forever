// Machine de Turing — réunir tous les TRUE à gauche de la bande.
//
// Bande : la ligne y = 1, 24 agents Bande, un seul type, propriété booléenne valeur
// (TRUE / FALSE). La bande n'est pas torique : les quatre parois de Bande et de Tete
// sont fermées (attribut walls).
// Tête : un agent Tete sur la ligne y = 0, propriété texte etat : "a" (balayage vers
// la droite, aucun échange dans ce tour), "b" (balayage, au moins un échange),
// "c" (retour vers la gauche), "d" (terminé).
//
// Programme : tri à bulles sur une ligne. La tête parcourt la bande de gauche à droite
// et, sur chaque paire (x-1, x) égale à FALSE,TRUE, échange les deux valeurs : les
// TRUE remontent d'une case vers la gauche à chaque tour. Arrivée en x = 23, elle
// fait demi-tour (move left) s'il y a eu un échange dans le tour ; sinon la bande est
// triée : la tête passe dans l'état "d", pose la variable globale fini, et le
// modificateur éteint alors le bloc machine puis se désactive lui-même. La tête revient jusqu'à x = 0 en état "c"
// pour commencer le tour suivant. Tous les TRUE finissent réunis à gauche (x = 0..k).
//
// État initial : la ligne y = 1 est remplie en une instruction (« Bande in rect
// (0, 1)-(23, 1) », coins inclus) ; tous les Bande ont valeur = FALSE (défaut du type) et
// la règle du bloc depart, limitée à step == 1, tire valeur au hasard pour chaque case
// (rand, loi de Bernoulli p = 0,4, flux de la case : la graine du modèle rend le tirage
// reproductible).
// Un seul type d'agent porte donc l'alphabet à deux symboles par sa propriété valeur :
// pour la voir dans l'application, choisir valeur dans la liste « Propriété » de la
// barre d'affichage (la couleur ne distingue qu'un type).
# declare
model "Machine de Turing" description "Une tete lit une bande d'agents Bande et rassemble les TRUE a gauche"
grid 24 3
update sequential
seed 1
property valeur bool false
property etat string "a"
agent Bande [SteelBlue] with valeur false walls
agent Tete [Crimson] with etat "a" walls

# variables
variable fini bool false

# modifiers
when get(P, fini) is true everywhere: deactivate machine ; deactivate self

# model
## depart
Bande -> Bande when step == 1 ; set valeur rand("bool", "bernoulli", 0.4)

## machine
Tete -> Tete when (etat is "a" or etat is "b") and x == 0 ; move right
Tete -> Tete when (etat is "a" or etat is "b") and x > 0 and x < 23 and valeur at (-1, 1) is false and valeur at (0, 1) is true ; set etat "b" ; set valeur at (-1, 1) true ; set valeur at (0, 1) false ; move right
Tete -> Tete when (etat is "a" or etat is "b") and x > 0 and x < 23 and (valeur at (-1, 1) is true or valeur at (0, 1) is false) ; move right
Tete -> Tete when (etat is "a" or etat is "b") and x == 23 and valeur at (-1, 1) is false and valeur at (0, 1) is true ; set etat "c" ; set valeur at (-1, 1) true ; set valeur at (0, 1) false ; move left
Tete -> Tete when etat is "b" and x == 23 and (valeur at (-1, 1) is true or valeur at (0, 1) is false) ; set etat "c" ; move left
Tete -> Tete when etat is "a" and x == 23 and (valeur at (-1, 1) is true or valeur at (0, 1) is false) ; set etat "d" ; set(P, fini, true)
Tete -> Tete when etat is "c" and x > 0 ; move left
Tete -> Tete when etat is "c" and x == 0 ; set etat "a" ; move right

# start
Tete in (0, 0)
Bande in rect (0, 1)-(23, 1)
