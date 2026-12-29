# declare
model "Gaz sur réseau — exclusion" description "Gaz de particules dures sur réseau : marche aléatoire avec exclusion stérique (une particule par case)"
grid 80 80
update parallel
seed 1
agent Particle [Teal]

# model
## diffusion avec exclusion
Particle -> Particle p 0.25 ; move right
Particle -> Particle p 0.25 ; move left
Particle -> Particle p 0.25 ; move up
Particle -> Particle p 0.25 ; move down

# start
1600 Particle random
