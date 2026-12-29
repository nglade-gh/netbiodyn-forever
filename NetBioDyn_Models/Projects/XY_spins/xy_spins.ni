# declare
model "XY spins — relaxation locale" description "Spins XY sur réseau : angle par agent, relaxation ODE vers ses voisins"
grid 60 60
update parallel
seed 1
property angle double 0
agent Spin [DeepSkyBlue] with angle 0

# model
Spin -> Spin when at step 1 ; set angle rand("double", "uniform", -3.14159, 3.14159)

# systems
system "Relaxation XY" ode euler dt 0.1 on agent Spin
  d(angle)/dt = sin(get("angle", 1, 0) - get("angle")) + sin(get("angle", -1, 0) - get("angle")) + sin(get("angle", 0, 1) - get("angle")) + sin(get("angle", 0, -1) - get("angle")) + sin(get("angle", 1, 1) - get("angle")) + sin(get("angle", 1, -1) - get("angle")) + sin(get("angle", -1, 1) - get("angle")) + sin(get("angle", -1, -1) - get("angle"))

# start
Spin in rect (0, 0)-(59, 59)
