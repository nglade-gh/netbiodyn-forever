// Démonstration de # systems : équations différentielles ciblant un agent,
// des variables globales ou des champs, et noyaux Lenia / SmoothLife.
# declare
model "Systèmes d'équations" description "ODE d'agent, oscillateur, champs couplés, noyaux Lenia et SmoothLife"
grid 32 32
seed 1
property v double 1.0
agent Cell [Lime] with v 1.0
field State [Orange]
field A [DodgerBlue]
field B [Crimson]
field Heat [Gold]
field Life [LimeGreen]

# variables
variable x double 1
variable y double 0

# systems
system "Décroissance" ode euler dt 0.5 on agent Cell
  d(v)/dt = -v

system "Oscillateur" ode euler dt 0.1 on variables
  d(x)/dt = y
  d(y)/dt = -x

system "Chaleur" edp euler dt 0.05 on field Heat
  d(Heat)/dt = 0.2 * laplacian(Heat)

system "Diffusion couplée" edp euler dt 0.05 on fields A, B
  initial A = 1.0
  d(A)/dt = 0.1 * laplacian(A) - 0.2 * A * B
  d(B)/dt = 0.1 * laplacian(B) + 0.2 * A * B
  initial B = 0.05

system "Lenia" kernel lenia dt 0.1 on field State radius 13 core polynomial rank 1 beta 1 mu 0.15 sigma 0.015
  initial State = 0.5 + 0.1 * sin(0.2 * x) * cos(0.2 * y)
system "SmoothLife" kernel smoothlife dt 0.1 on field Life inner 3 outer 9 birth 0.278 0.365 survival 0.267 0.445 alpha 0.028 0.147

# start
10 Cell random
