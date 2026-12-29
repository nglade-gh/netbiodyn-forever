// Démonstration de la nature « Champ » : une équation de taux ajoutée à
// l'évolution intégrée du champ (diffusion, production, demi-vie). La formule
// historique d'un champ y est déplacée sous la forme (formule) - current, dt 1.

# declare
model "Champ : onde glissante" description "Formule de champ promue en système d'équations de nature Champ"
grid 40 40
seed 1
field Wave [Orange] diff 0.2 life 10

# systems
system "Formule du champ" formula euler dt 1 on field Wave
  initial Wave = 0.2
  d(Wave)/dt = 0.5 + 0.5 * sin(0.2 * x + 0.1 * step) - current
