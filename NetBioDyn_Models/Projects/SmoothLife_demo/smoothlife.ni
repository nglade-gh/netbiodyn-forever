// SmoothLife (continuous game of life) — conversion de SmoothLife_demo.nbd2.
// Le prototype porte un champ « State » défini par une formule explicite (moyennes sur un
// disque/anneau, transition sigmoïde) ; le langage NISMA n'accepte pas de formule de champ.
// Le modèle est donc converti en système d'équations à noyau « smoothlife » de mêmes
// paramètres (inner 3, outer 9, birth 0.278 0.365, survival 0.267 0.445, alpha 0.028 0.147,
// dt 1) et même condition initiale, comme SmoothLife_solver.
// Écarts : champ sans la clé « formula », description de champ absente, settings sans
// customWidth/customHeight (width/height émis à la place).
# declare
model "SmoothLife (continuous game of life)" description "SmoothLife (Rafler 2011) — champ scalaire continu, noyau disque/anneau, transition sigmoïde"
grid 40 40
seed 1
field State [Lime] diff 0 life 0

# systems
system "SmoothLife (noyau)" kernel smoothlife dt 1 on field State inner 3 outer 9 birth 0.278 0.365 survival 0.267 0.445 alpha 0.028 0.147
  initial State = max(max(max((1/(1+e^(0.8*((x-11)*(x-11)+(y-12)*(y-12)-64)))),(1/(1+e^(0.8*((x-28)*(x-28)+(y-18)*(y-18)-81))))),(1/(1+e^(0.8*((x-20)*(x-20)+(y-29)*(y-29)-64))))),(1/(1+e^(0.8*((x-6)*(x-6)+(y-30)*(y-30)-36)))))
