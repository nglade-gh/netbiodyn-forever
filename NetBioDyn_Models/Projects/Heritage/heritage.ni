// Héritage partiel — un descendant reçoit les caractères de son parent, et peut en refuser.
// Base porte deux tags (Active, Mobile) et deux propriétés (masse, energie).
// Sleek garde masse (redéfinie à 5) mais refuse Mobile et energie.
// Dormant refuse le tag Active ; Frozen refuse le comportement du bloc « croissance ».
# declare
model "Heritage partiel" description "Tags et proprietes transmis, puis retires"
grid 40 40
seed 3

tag Active
tag Mobile

property masse 20
property energie 100

abstract Cell
agent Base is Cell with Active, Mobile, masse 20, energie 100
agent Sleek is Base with masse 5 without Mobile, energie
agent Dormant is Base without Active
agent Frozen is Base without croissance

# model
## croissance
Cell -> Sleek when finds Base >= 2

## activation
Active -> Dormant when finds Base >= 1

# start
100 Base random
