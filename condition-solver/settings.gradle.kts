rootProject.name = "velle-condition-solver"

// The Velle repository, included as a build of its own. Gradle builds Velle's `:compiler` module
// from the checkout at ../velle and puts it on this project's classpath in place of the
// dependency `velle:compiler`, so every change on Velle's main is picked up at the next build.
includeBuild("../velle")
