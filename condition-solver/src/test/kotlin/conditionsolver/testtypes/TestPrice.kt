package conditionsolver.testtypes

import java.math.BigDecimal
import velle.ext.Literals
import velle.ext.Ordered
import velle.ext.Samples
import velle.ext.VelleType

/** An amount in whole cents, the value of the test type [TestPrice]. */
data class WholeCents(val cents: Long)

/**
 * The extension type `conditiontest.Price`: an amount in whole cents, ordered by the cents, and read from a number constant. The type has no
 * operators, so the tableau may compare a field of the type only with a constant or another field of the type.
 */
class TestPrice : VelleType<WholeCents>, Ordered<WholeCents> {
    override val name = "Price"
    override val namespace = "conditiontest"
    override val kotlinClass = WholeCents::class
    override val literals = Literals<WholeCents>(fromNumber = { number -> WholeCents(number.movePointRight(2).longValueExact()) })
    override fun canonical(value: WholeCents): String = BigDecimal(value.cents).movePointLeft(2).toPlainString()
    override val ordering: Comparator<WholeCents> = compareBy { price -> price.cents }
    override val operators: List<velle.ext.Operator<*, *, *>> = emptyList()
    override val samples = Samples(sample = WholeCents(1250), kotlinSource = { price -> "conditionsolver.testtypes.WholeCents(${price.cents})" })
}
