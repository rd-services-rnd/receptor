package receptor.core

import receptor.core.Ids
import java.security.SecureRandom

fun testIds(): Ids {
    val random = SecureRandom()
    return Ids(random::nextBytes, random::nextInt)
}
