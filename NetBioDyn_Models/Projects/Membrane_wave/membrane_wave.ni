# declare
model "Membrane — onde mécanique amortie" description "Équation d'onde 2D amortie sur membrane : déplacement u et vitesse w, encodés autour de 0,5"
grid 100 100
update parallel
seed 1
agent Cell [Grey]
field u [DeepSkyBlue] diff 0 life 0
field w [Tomato] diff 0 life 0 opacity 40

# systems
system "Membrane amortie" edp euler dt 0.1 substeps 2 on fields u, w
  initial u = 0.5 + ((((x - 50) * (x - 50) + (y - 50) * (y - 50)) < 25) ? 0.1 : 0)
  initial w = 0.5
  d(u)/dt = 0.1 * (w - 0.5)
  d(w)/dt = 10 * laplacian(u) - 0.02 * (w - 0.5)
