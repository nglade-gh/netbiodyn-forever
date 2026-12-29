// SmoothLife (continuous game of life) — portage sur le système d'équations (noyau smoothlife).
// Modèle porté depuis le prototype SmoothLife_demo.nbd2.
# declare
model "SmoothLife (continuous game of life)" description "SmoothLife (Rafler 2011) — champ scalaire continu, noyau disque/anneau, transition sigmoïde ; système d'équations (noyau SmoothLife)"
grid 40 40
seed 1
field State [Lime] diff 0 life 0

# systems
system "SmoothLife (noyau)" kernel smoothlife dt 1 on field State inner 3 outer 9 birth 0.278 0.365 survival 0.267 0.445 alpha 0.028 0.147
  initial State = max(max(max((1/(1+e^(0.8*((x-11)*(x-11)+(y-12)*(y-12)-64)))),(1/(1+e^(0.8*((x-28)*(x-28)+(y-18)*(y-18)-81))))),(1/(1+e^(0.8*((x-20)*(x-20)+(y-29)*(y-29)-64))))),(1/(1+e^(0.8*((x-6)*(x-6)+(y-30)*(y-30)-36)))))
