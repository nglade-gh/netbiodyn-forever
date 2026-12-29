# declare
model "Ising — croissance de domaines" description "Ising zéro température (majorité 8 voisins) : deux types de spins, domaines qui grossissent"
grid 100 100
update parallel
seed 1
agent Up [Crimson]
agent Down [DeepSkyBlue]

# model
## croissance des domaines
Up -> Down when finds Up < 4
Down -> Up when finds Down < 4

# start
5000 Up random
5000 Down random
