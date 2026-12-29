// Lenia (continuous artificial life) — conversion de Lenia_demo.nbd2.
// Le prototype porte un champ « State » défini par une formule explicite (convolution
// pré-calculée sur un disque de rayon 13, fonction de croissance gaussienne) ; le langage
// NISMA n'accepte pas de formule de champ. Le modèle est donc converti en système d'équations
// à noyau « lenia » de mêmes paramètres (radius 13, core polynomial, rank 1, beta 1, growth
// gaussian, mu 0.15, sigma 0.015, dt 0.1) et même condition initiale, comme Lenia_solver.
// Écarts : champ sans la clé « formula », description de champ absente, settings sans
// customWidth/customHeight (width/height émis à la place).
# declare
model "Lenia (continuous artificial life)" description "Lenia (Bert Chan 2019) — champ scalaire continu [0,1], noyau radial normalisé, fonction de croissance gaussienne, intégration dt=0.1 (Orbium-like, R=13)"
grid 48 48
seed 1
field State [Lime] diff 0 life 0

# systems
system "Lenia (noyau)" kernel lenia dt 0.1 on field State radius 13 core polynomial rank 1 beta 1 growth gaussian mu 0.15 sigma 0.015
  initial State = max(max((1/(1+e^(0.7*((x-18)*(x-18)+(y-20)*(y-20)-36)*2))),(1/(1+e^(0.7*((x-32)*(x-32)+(y-26)*(y-26)-49)*2)))),(1/(1+e^(0.7*((x-22)*(x-22)+(y-34)*(y-34)-25)*2))))
