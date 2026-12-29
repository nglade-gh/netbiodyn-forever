// Démo des labels @nom : des ensembles nommés qui traversent les sections.
// @init couvre le champ Signal et la mesure Proies ; @simu couvre une géométrie,
// un export, les modificateurs et les comportements. @special est un sous-label
// de @simu : « deactivate @simu without @special » éteint tout @simu sauf lui.
// Un modificateur lit aussi l'état d'un label : « @init is active » se teste comme
// une condition ordinaire. Les fermetures @end_nom sont conservées ; l'indentation
// seule suffirait aussi.
@init
  # declare
  model "Labels" description "Labels @nom : ensembles de comportements, mesures, modificateurs, géométries, exports et champs"
  grid 60 60
  seed 7
  property masse double 10.0
  agent Proie [Lime] with masse 5
  agent Predateur [Crimson] with masse 12
  field Signal [Orange]

  # variables
  variable phase double 0

  # measures
  ## Proies
    shape rect 0 0 59 59
    property proies count Proie
@end_init

@simu
  # geometries
  ## Zone
    shape rect 4 4 55 55
    target agent Predateur blocked

  # exports
  ## Suivi
    file "suivi_labels.csv"
    predicate "step % 10 == 0"
    column proies measure Proies proies

  # modifiers
  at step 1: activate @simu
  when @init is active everywhere: set(P, phase, 1)
  at step 20: deactivate @init
  at step 30: deactivate @simu without @special

  # model
  ## croissance
  Proie -> Proie when masse < 12 ; set masse masse + 1

  @special
    ## predation
    Predateur -> Predateur when finds Proie >= 1
  @end_special
@end_simu

# start
100 Proie random
5 Predateur random
