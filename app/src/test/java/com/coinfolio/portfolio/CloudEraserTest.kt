package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CloudEraser
import com.coinfolio.portfolio.data.CloudTree
import com.coinfolio.portfolio.data.PORTFOLIOS
import com.coinfolio.portfolio.data.RECORD_COLLECTIONS
import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Erasing an account's cloud: every collection the rules let it write, all read first, the portfolios last. */
class CloudEraserTest {
    /** A cloud of document ids by collection path; what was read and deleted, in order, in [log]. */
    private class Tree(private val docs: Map<String, List<String>>, private val failing: String? = null) : CloudTree {
        val log = mutableListOf<String>()

        override suspend fun ids(path: String): List<String> {
            log += "read $path"
            if (path == failing) throw IOException("offline")
            return docs[path].orEmpty()
        }

        override suspend fun delete(paths: List<String>) {
            paths.forEach { log += "delete $it" }
        }

        val deleted: List<String> get() = log.filter { it.startsWith("delete ") }.map { it.removePrefix("delete ") }
    }

    @Test fun everyRecordOfEveryPortfolioGoesAndThenThePortfolios() {
        val tree = Tree(
            mapOf(
                "users/u/purchases" to listOf("p1", "p2"),
                "users/u/assets" to listOf("bitcoin"),
                "users/u/otherAssets" to listOf("cash"),
                "users/u/balanceOperations" to listOf("o1"),
                "users/u/portfolios" to listOf("b1", "b2"),
                "users/u/portfolios/b1/purchases" to listOf("q1"),
                "users/u/portfolios/b2/otherAssets" to listOf("x1"),
                "users/other/purchases" to listOf("not-this-account"),
            ),
        )

        runBlocking { CloudEraser(tree).erase("u") }

        assertEquals(
            listOf(
                "users/u/purchases/p1", "users/u/purchases/p2", "users/u/assets/bitcoin", "users/u/otherAssets/cash",
                "users/u/balanceOperations/o1", "users/u/portfolios/b1/purchases/q1",
                "users/u/portfolios/b2/otherAssets/x1", "users/u/portfolios/b1", "users/u/portfolios/b2",
            ),
            tree.deleted,
        )
        val firstDelete = tree.log.indexOfFirst { it.startsWith("delete") }
        assertTrue(
            "Every read comes before the first delete",
            tree.log.drop(firstDelete).all { it.startsWith("delete") },
        )
        // The portfolios, four collections of the main portfolio and four of each other one.
        assertEquals(1 + 4 + 2 * 4, tree.log.count { it.startsWith("read") })
    }

    @Test fun aFailedReadDeletesNothing() {
        val tree = Tree(
            mapOf("users/u/portfolios" to listOf("b1"), "users/u/purchases" to listOf("p1")),
            failing = "users/u/portfolios/b1/assets",
        )

        val error = runCatching { runBlocking { CloudEraser(tree).erase("u") } }.exceptionOrNull()

        assertTrue("The failure is passed on: $error", error is IOException)
        assertEquals(emptyList<String>(), tree.deleted)
    }

    @Test fun anEmptyAccountHasNothingToDelete() {
        val tree = Tree(emptyMap())

        runBlocking { CloudEraser(tree).erase("u") }

        assertEquals(emptyList<String>(), tree.deleted)
    }

    /** Should firestore.rules let an account write a new collection, erasing it has to be added too. */
    @Test fun everyCollectionTheRulesLetAnAccountWriteIsErased() {
        val rules = listOf(File("../firebase/firestore.rules"), File("firebase/firestore.rules"))
            .first { it.exists() }.readText()
        fun matched(pattern: String) = Regex(pattern).findAll(rules).map { it.groupValues[1] }.toSet()

        val main = matched("""match /users/\{uid\}/(\w+)/\{\w+\} \{""")
        val inPortfolios = matched("""match /users/\{uid\}/portfolios/\{pid\}/(\w+)/\{\w+\} \{""")

        assertEquals(RECORD_COLLECTIONS.toSet() + PORTFOLIOS, main)
        assertEquals(RECORD_COLLECTIONS.toSet(), inPortfolios)
        assertEquals("Nothing else under users/{uid}", 0, Regex("""match /users/\{uid\} \{""").findAll(rules).count())
    }
}
