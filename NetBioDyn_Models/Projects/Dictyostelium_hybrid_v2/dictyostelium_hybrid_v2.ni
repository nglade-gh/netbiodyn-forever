// Dictyostelium discoideum — version 2 : zoom spatial sur le modèle hybride (dx = 0.5).
//
// Référence (version 1) : grille 80×80, pas de grille dx = 1, 3840 amibes (densité 0.6
// par case de référence), diffusion cAMP D = 3, dégradation locale 0.2, sécrétion
// 0.05 + 1.0 si act > 0, chimiotaxie p = 0.04.
//
// Version 2 : même grille de résolution 100×100, mais chaque case vaut dx = 0.5 en unités
// de la version 1. La fenêtre physique couverte est donc 50×50 unités de référence,
// soit [12, 62] × [6, 56] : un zoom 2× centré sur l'amas avancé et l'îlot moins
// excitable. La densité physique est conservée (0.6 amibe par unité de référence²) :
// 0.6 × 50² = 1500 amibes, soit 15 % des cases fines (au lieu de 60 %).
//
// Rescaling systématique (dx = 0.5, dx² = 0.25) :
//   - laplacien : D_lattice = D_phys / dx² = 3 / 0.25 = 12 ;
//   - termes locaux par case occupée (dégradation membranaire et sécrétion), qui
//     représentent une quantité par unité d'aire : facteur 1/dx² = 4 (0.8 et 0.2 + 4.0) ;
//   - dégradation libre -2 cAMP : volume, inchangée ;
//   - EDO FHN locale (act, rep) : temps physique inchangé, dt 0.05 × 8 sous-pas = 0.4 ;
//   - champ cAMP : dt 0.016 × 25 sous-pas = 0.4, avec D_lattice·dt = 0.192 < 0.25
//     (stabilité explicite 5 points en 2D) ;
//   - chimiotaxie : même vitesse physique, donc p = 0.04 / dx = 0.08 par pas et par
//     direction ; le déplacement reste d'une case fine (dx = 0.5) par événement ;
//   - carte devMap : centres et rayons de la version 1 ramenés dans la fenêtre zoomée :
//     amas avancé (30.4, 48.8), rayon 19.2 cases ; îlot (68.8, 52.0), rayon 17.6 cases.
# declare
model "Dictyostelium hybride v2 — zoom dx=0.5 (1500 amibes)" description "Zoom 2× du modèle hybride Dictyostelium : grille 100×100, dx = 0.5, densité physique conservée (1500 amibes, 15 % de cases occupées) pour observer la migration des amibes"
grid 100 100
update parallel
seed 1
property act double -1.3
property rep double -0.6
agent Amibe [Orange] with act -1.3, rep -0.6
field cAMP [HotPink] diff 0 life 0
field devMap [Grey] diff 0 life 0 opacity 0

# model
## chimiotaxie lente vers le gradient de cAMP, sur le front montant (rep <= 0)
Amibe -> Amibe when rep <= 0 and cAMP at (1, 0) > cAMP and cAMP at (1, 0) >= cAMP at (-1, 0) and cAMP at (1, 0) >= cAMP at (0, -1) and cAMP at (1, 0) >= cAMP at (0, 1) p 0.08 ; move right
Amibe -> Amibe when rep <= 0 and cAMP at (-1, 0) > cAMP and cAMP at (-1, 0) > cAMP at (1, 0) and cAMP at (-1, 0) >= cAMP at (0, -1) and cAMP at (-1, 0) >= cAMP at (0, 1) p 0.08 ; move left
Amibe -> Amibe when rep <= 0 and cAMP at (0, -1) > cAMP and cAMP at (0, -1) > cAMP at (1, 0) and cAMP at (0, -1) > cAMP at (-1, 0) and cAMP at (0, -1) >= cAMP at (0, 1) p 0.08 ; move up
Amibe -> Amibe when rep <= 0 and cAMP at (0, 1) > cAMP and cAMP at (0, 1) > cAMP at (1, 0) and cAMP at (0, 1) > cAMP at (-1, 0) and cAMP at (0, 1) > cAMP at (0, -1) p 0.08 ; move down

# systems
// Signal extracellulaire et carte statique d'hétérogénéité développementale (devMap, invisible)
system "cAMP et hétérogénéité développementale (zoom dx=0.5)" edp euler dt 0.016 substeps 25 on fields cAMP, devMap
  initial cAMP = 0
  initial devMap = 0.5 + 0.45 * max(0, 1 - (((x - 30.4) * (x - 30.4) + (y - 48.8) * (y - 48.8)) / 368.64)) - 0.35 * max(0, 1 - (((x - 68.8) * (x - 68.8) + (y - 52) * (y - 52)) / 309.76)) + 0.05 * (rand("double", "uniform", -0.5, 0.5))
  d(cAMP)/dt = 12 * laplacian(cAMP) - 2 * cAMP - 0.8 * cAMP * (agent(x, y) >= 0 ? 1 : 0) + (agent(x, y) >= 0 ? (0.2 + 4.0 * (get("act") > 0 ? 1 : 0)) : 0)
  d(devMap)/dt = 0

// Circuit excitable de chaque amibe : entrée logarithmique du cAMP, gain modulé par la carte développementale
system "Oscillateur FHN des amibes (zoom dx=0.5)" ode euler dt 0.05 substeps 8 on agent Amibe
  d(act)/dt = act - act * act * act / 3 - rep + max(0.1, 1 + 4 * (field(1) - 0.5)) * (0.5 * ln(1 + field(0) / 0.02))
  d(rep)/dt = 0.2 * (act - 0.5 * rep + 1)

# start
1500 Amibe random
