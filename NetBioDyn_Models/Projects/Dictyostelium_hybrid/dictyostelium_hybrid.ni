// Dictyostelium discoideum — centres pulsatiles, relais et ondes spirales.
//
// Modèle hybride : chaque amibe porte un oscillateur excitable FitzHugh-Nagumo (act, rep)
// avec une entrée logarithmique du cAMP extracellulaire (Noorbakhsh et al., Phys. Rev. E 91,
// 062711, 2015 ; Sgro et al., Mol. Syst. Biol. 11, 779, 2015). La sécrétion de cAMP est un
// événement pulsatile de la cellule active (act > 0) ; le cAMP diffuse et est dégradé, avec
// une dégradation supplémentaire liée à la présence cellulaire (phosphodiestérase membranaire,
// Vidal-Henriquez & Gholami, arXiv:1812.08061, 2018).
//
// L'hétérogénéité développementale initiale (propriété dev, lue dans le gain d'entrée)
// reproduit la désynchronisation des cellules sur la voie de développement de Lauzeral,
// Halloy & Goldbeter (PNAS 94, 9153, 1997) : un amas d'amibes plus avancées (dev > 0.5)
// devient un centre pulsatile ; le reste du champ, excitable, relaie les ondes ; un îlot
// moins excitable (dev < 0.5) casse les fronts et déclenche une spirale. Aucun champ
// pacemaker ni sécrétion imposée : les centres émergent du couplage entre amibes.
//
// L'amibe ne se déplace que sur le front montant du cAMP (rep <= 0), ce qui évite le
// paradoxe du dos de l'onde (Vidal-Henriquez & Gholami 2018) ; la chimiotaxie est lente
// (probabilité 0.04 par pas et par direction) pour laisser les ondes s'organiser avant
// l'agrégation.
# declare
model "Dictyostelium — centres pulsatiles et ondes de cAMP" description "Amibes excitables FHN avec hétérogénéité développementale : centres pulsatiles, relais, spirales et agrégation chimiotactique vers les centres"
grid 80 80
update parallel
seed 1
property act double -1.3
property rep double -0.6
agent Amibe [Orange] with act -1.3, rep -0.6
field cAMP [HotPink] diff 0 life 0
field devMap [Grey] diff 0 life 0 opacity 0

# model
## chimiotaxie lente vers le gradient de cAMP, sur le front montant (rep <= 0)
Amibe -> Amibe when rep <= 0 and cAMP at (1, 0) > cAMP and cAMP at (1, 0) >= cAMP at (-1, 0) and cAMP at (1, 0) >= cAMP at (0, -1) and cAMP at (1, 0) >= cAMP at (0, 1) p 0.04 ; move right
Amibe -> Amibe when rep <= 0 and cAMP at (-1, 0) > cAMP and cAMP at (-1, 0) > cAMP at (1, 0) and cAMP at (-1, 0) >= cAMP at (0, -1) and cAMP at (-1, 0) >= cAMP at (0, 1) p 0.04 ; move left
Amibe -> Amibe when rep <= 0 and cAMP at (0, -1) > cAMP and cAMP at (0, -1) > cAMP at (1, 0) and cAMP at (0, -1) > cAMP at (-1, 0) and cAMP at (0, -1) >= cAMP at (0, 1) p 0.04 ; move up
Amibe -> Amibe when rep <= 0 and cAMP at (0, 1) > cAMP and cAMP at (0, 1) > cAMP at (1, 0) and cAMP at (0, 1) > cAMP at (-1, 0) and cAMP at (0, 1) > cAMP at (0, -1) p 0.04 ; move down

# systems
// Signal extracellulaire et carte statique d'hétérogénéité développementale (devMap, invisible)
system "cAMP et hétérogénéité développementale" edp euler dt 0.05 substeps 8 on fields cAMP, devMap
  initial cAMP = 0
  initial devMap = 0.5 + 0.45 * max(0, 1 - (((x - 27.2) * (x - 27.2) + (y - 30.4) * (y - 30.4)) / 92.16)) - 0.35 * max(0, 1 - (((x - 46.4) * (x - 46.4) + (y - 32) * (y - 32)) / 77.44)) + 0.05 * (rand("double", "uniform", -0.5, 0.5))
  d(cAMP)/dt = 3 * laplacian(cAMP) - 2 * cAMP - 0.2 * cAMP * (agent(x, y) >= 0 ? 1 : 0) + (agent(x, y) >= 0 ? (0.05 + 1.0 * (get("act") > 0 ? 1 : 0)) : 0)
  d(devMap)/dt = 0

// Circuit excitable de chaque amibe : entrée logarithmique du cAMP, gain modulé par la carte développementale
system "Oscillateur FHN des amibes" ode euler dt 0.05 substeps 8 on agent Amibe
  d(act)/dt = act - act * act * act / 3 - rep + max(0.1, 1 + 4 * (field(1) - 0.5)) * (0.5 * ln(1 + field(0) / 0.02))
  d(rep)/dt = 0.2 * (act - 0.5 * rep + 1)

# start
3840 Amibe random
