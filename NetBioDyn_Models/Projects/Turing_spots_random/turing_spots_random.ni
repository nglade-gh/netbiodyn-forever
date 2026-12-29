// Turing (Schnakenberg) — spots stationnaires à partir d'un état initial aléatoire (100×100).
// Même modèle que Turing_spots, mais les champs U et V démarrent aléatoirement.
# declare
model "Turing (spots stationnaires)" description "Réaction-diffusion de Turing (Schnakenberg normalisé) — deux champs U et V, grille 100×100, dt 0.02 ; initialisation aléatoire des champs ; formation de spots stationnaires"
grid 100 100
seed 1
field U [DodgerBlue] diff 0 life 0
field V [Crimson] diff 0 life 0

# variables
variable Du double 0.5
variable Dv double 10

# systems
system "Turing (Schnakenberg)" field euler dt 0.02 on fields U, V
  initial U = 0.2 + 0.1 * rand()
  initial V = 0.18 + 0.1 * rand()
  d(U)/dt = Du * laplacian(U) + 0.02 - U + 25 * U * U * V
  d(V)/dt = Dv * laplacian(V) + 0.18 - 25 * U * U * V
