// Exemple de tutoriel (méta-actions) : un type de cellule stable, un virus qui la contamine
// au contact, et un modificateur qui seme 50 virus au pas 10.
// Conversion de Exemple_Tuto_MetaActions.nbd2.
// Écart : le comportement « Kill » du modèle d'origine exprime le contact par une ligne de
// réaction (Virus -> Virus) sans formule ; NISMA l'exprime par la condition équivalente
// « finds Virus >= 1 » (formule count(1)>=1).
# declare
model "Modifiers" description "A grain and a behaviour, ready for a modifier"
grid 100 100
agent cell [Lime]
agent Virus [Crimson] mob 1

# modifiers
at step 10: add 50 Virus in square (10,10)-(20,20) ; deactivate self

# model
stay: cell -> cell
Kill: cell -> Virus when finds Virus >= 1
