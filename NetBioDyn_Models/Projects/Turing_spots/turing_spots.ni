// Turing (Schnakenberg) — spots stationnaires sur grille 2D 100×100.
// Réaction-diffusion à deux champs U et V, intégrée par un système `field` (Euler explicite).
// Modèle de Schnakenberg a=0.1, b=0.9, Du=5e-4, Dv=1e-2, variables normalisées /5 pour rester
// dans [0,1] : U = u/5, V = v/5. Du = 0.5, Dv = 10, dt = 0.02, 100×100 torique.
# declare
model "Turing (spots stationnaires)" description "Réaction-diffusion de Turing (Schnakenberg normalisé) — deux champs U et V, grille 100×100, dt 0.02 ; formation de spots stationnaires"
grid 100 100
seed 1
field U [DodgerBlue] diff 0 life 0
field V [Crimson] diff 0 life 0

# variables
variable Du double 0.5
variable Dv double 10

# systems
system "Turing (Schnakenberg)" field euler dt 0.02 on fields U, V
  initial U = 0.2 + 0.01 * sin(0.37 * x + 0.51 * y + 0.3) * cos(0.29 * x - 0.43 * y)
  initial V = 0.18 + 0.01 * sin(0.73 * x + 0.17 * y + 0.3) * sin(0.53 * x - 0.61 * y)
  d(U)/dt = Du * laplacian(U) + 0.02 - U + 25 * U * U * V
  d(V)/dt = Dv * laplacian(V) + 0.18 - 25 * U * U * V
