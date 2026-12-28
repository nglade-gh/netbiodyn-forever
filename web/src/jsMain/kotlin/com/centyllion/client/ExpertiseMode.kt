package com.centyllion.client

/**
 * Niveau d'expertise de l'interface :
 *
 * - [Beginner] : agents, comportements et mesures ; les prédicats des comportements sont
 *   graphiques ;
 * - [Advanced] : ajoute les champs et les géométries (prédicats toujours graphiques) ;
 * - [Expert] : ajoute les modificateurs de simulation et toute la syntaxe des prédicats, des
 *   actions et des méta-actions.
 *
 * Les propriétés d'agent existent dans les trois modes. Le niveau ne change que l'accès à
 * l'interface : il ne modifie ni ne supprime jamais le contenu du modèle.
 */
enum class ExpertiseMode(val labelKey: String) {
    Beginner("Beginner"),
    Advanced("Advanced"),
    Expert("Expert");

    val showsVariables: Boolean get() = this != Beginner
    val showsFields: Boolean get() = this != Beginner
    val showsGeometries: Boolean get() = this != Beginner
    val showsExports: Boolean get() = this != Beginner
    val showsEquationSystems: Boolean get() = this != Beginner
    val showsModifiers: Boolean get() = this == Expert
    val showsGraphicalPredicates: Boolean get() = this != Expert
    /** Field thresholds belong to the graphical predicates, available with the fields (Advanced). */
    val showsFieldThresholds: Boolean get() = this == Advanced
    val showsExpertSyntax: Boolean get() = this == Expert
}
