package velle.conditionsolver

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import velle.ShapeDecl

class LoadSpecTest {
    @Test
    fun `the orders example loads into a Model with shapes`() {
        val model = loadModel(File("../examples/orders/orders.velle"))
        val shapes = model.decls.filterIsInstance<ShapeDecl>()
        assertTrue(shapes.isNotEmpty(), "the orders spec declares at least one shape")
    }
}
