package velle.conditionsolver

import java.io.File
import velle.Model
import velle.Parser

/** Reads a Velle spec from a file, parses the text into declarations, and resolves the declarations into a Model. */
fun loadModel(specFile: File): Model {
    val specText = specFile.readText()
    val declarations = Parser.parse(specText)
    return Model(declarations)
}
