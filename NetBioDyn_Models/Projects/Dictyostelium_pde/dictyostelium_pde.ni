// Dictyostelium discoideum — version EDP continue (référence du notebook 14).
// Trois variables du modèle de Savill & Hogeweg (1997) / Morpheus M0034 :
// densité n, cAMP extracellulaire, réfractoriness décalée pour rester dans [0,1]
// (r = 4*Refr - 0,5), plus le champ fixe des pacemakers.
# declare
model "Dictyostelium — EDP continue" description "Référence EDP continue : cAMP, réfractoriness et densité n, chimiotaxie par l'opérateur chemotaxis"
grid 100 100
update parallel
seed 1
field cAMP [HotPink] diff 0 life 0
field Refr [DodgerBlue] diff 0 life 0
field n [Green] diff 0 life 0
field Pace [Gold] diff 0 life 0

# systems
system "Dictyostelium (EDP continue)" edp euler dt 0.025 substeps 2 on fields cAMP, Refr, n, Pace
  initial cAMP = 0
  initial Refr = 0.125
  initial n = 0.3
  initial Pace = (((x - 50) * (x - 50) + (y - 50) * (y - 50) < 9) ? 0.5 : (((x - 25) * (x - 25) + (y - 30) * (y - 30) < 9) ? 0.5 : 0))
  d(cAMP)/dt = 0.0625 * laplacian(cAMP) + n * (0.5 - ((cAMP < 0.0065) ? 20 * cAMP : ((cAMP < 0.841) ? 0.15 - 3 * cAMP : 15 * (cAMP - 1))) - 4 * Refr)
  d(Refr)/dt = n * ((cAMP < 0.0065) ? 0.5 : ((cAMP < 0.841) ? 0.0589 : 0.5)) * (0.875 * cAMP - 0.25 * Pace + 0.125 - Refr)
  d(n)/dt = 0.00125 * laplacian(n) + chemotaxis(n, cAMP, 0.625, 2.8)
  d(Pace)/dt = 0
