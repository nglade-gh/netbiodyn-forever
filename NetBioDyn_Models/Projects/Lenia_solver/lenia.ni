// Lenia (continuous artificial life) — portage sur le système d'équations (noyau lenia).
// Modèle porté depuis le prototype Lenia_demo.nbd2.
# declare
model "Lenia (continuous artificial life)" description "Lenia (Bert Chan 2019) — champ scalaire continu [0,1], noyau radial normalisé, fonction de croissance gaussienne, intégration dt=0.1 (Orbium-like, R=13) ; système d'équations (noyau Lenia)"
grid 48 48
seed 1
field State [Lime] diff 0 life 0

# systems
system "Lenia (noyau)" kernel lenia dt 0.1 on field State radius 13 core polynomial rank 1 beta 1 growth gaussian mu 0.15 sigma 0.015
  initial State = max(max((1/(1+e^(0.7*((x-18)*(x-18)+(y-20)*(y-20)-36)*2))),(1/(1+e^(0.7*((x-32)*(x-32)+(y-26)*(y-26)-49)*2)))),(1/(1+e^(0.7*((x-22)*(x-22)+(y-34)*(y-34)-25)*2))))
