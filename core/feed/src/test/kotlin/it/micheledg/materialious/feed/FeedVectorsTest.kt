package it.micheledg.materialious.feed

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Every golden vector of the TypeScript engine, run through the Kotlin port: order, ids and reasons exact, numbers within 1e-5. */
class FeedVectorsTest {
    private val dir: File = File(javaClass.getResource("/feed-vectors")!!.toURI())
    private val files = dir.listFiles { f -> f.name.endsWith(".json") }!!.sortedBy { it.name }

    private fun assertClose(actual: JsonElement?, expected: JsonElement, path: String) {
        when {
            expected is JsonPrimitive && !expected.isString && expected.doubleOrNull != null && actual is JsonPrimitive && !actual.isString ->
                assertTrue("$path: ${actual.content} != ${expected.content}", Math.abs(actual.doubleOrNull!! - expected.doubleOrNull!!) <= 1e-5)
            expected is JsonArray -> {
                assertTrue("$path: not an array (got $actual)", actual is JsonArray)
                actual as JsonArray
                assertEquals("$path: length", expected.size, actual.size)
                expected.forEachIndexed { i, e -> assertClose(actual[i], e, "$path[$i]") }
            }
            expected is JsonObject -> {
                assertTrue("$path: not an object (got $actual)", actual is JsonObject)
                actual as JsonObject
                assertEquals("$path: keys", expected.keys.sorted(), actual.keys.sorted())
                for (k in expected.keys) assertClose(actual[k], expected.getValue(k), "$path.$k")
            }
            else -> assertEquals(path, expected, actual)
        }
    }

    @Test fun there_are_at_least_17_vectors() = assertTrue("${files.size} vectors", files.size >= 17)

    @Test fun the_channel_order_vectors_are_all_there() = assertEquals(9, files.count { it.name.startsWith("subs-order-") })

    @Test fun the_home_vectors_are_all_there() = assertEquals(6, files.count { it.name.startsWith("home-") })

    @Test fun the_quality_and_feedback_vectors_are_all_there() {
        assertEquals(6, files.count { it.name.startsWith("quality-") })
        assertEquals(3, files.count { it.name.startsWith("not-interested-") })
    }

    @Test fun every_vector_matches() {
        val failures = ArrayList<String>()
        for (f in files) {
            val v = Json.parseToJsonElement(f.readText()) as JsonObject
            try {
                assertClose(VectorRunner.run(v.getValue("case") as JsonObject), v.getValue("expected"), "$")
            } catch (e: Throwable) {
                failures.add("${f.name}: ${e.message?.take(300)}")
            }
        }
        assertTrue("vector failures:\n" + failures.joinToString("\n"), failures.isEmpty())
    }
}

/** The comparison itself must fail on a real difference, or the vector test proves nothing. */
class VectorComparisonTest {
    private fun run(actualJson: String, expectedJson: String) {
        val t = FeedVectorsTest()
        val m = FeedVectorsTest::class.java.getDeclaredMethod("assertClose", JsonElement::class.java, JsonElement::class.java, String::class.java)
        m.isAccessible = true
        try {
            m.invoke(t, Json.parseToJsonElement(actualJson), Json.parseToJsonElement(expectedJson), "$")
        } catch (e: java.lang.reflect.InvocationTargetException) { throw e.targetException }
    }

    @Test fun `numbers within the tolerance match`() = run("""{"a":[1.000001]}""", """{"a":[1]}""")
    @Test(expected = AssertionError::class) fun `a different number fails`() = run("""{"a":[1.01]}""", """{"a":[1]}""")
    @Test(expected = AssertionError::class) fun `a different order fails`() = run("""["x","y"]""", """["y","x"]""")
    @Test(expected = AssertionError::class) fun `a missing key fails`() = run("""{"a":1}""", """{"a":1,"b":2}""")
}
