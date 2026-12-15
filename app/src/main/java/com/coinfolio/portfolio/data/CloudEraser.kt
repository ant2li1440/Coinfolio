package com.coinfolio.portfolio.data

import com.google.firebase.FirebaseException
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import java.io.IOException
import kotlinx.coroutines.tasks.await

/** The documents of the cloud by path, as the server has them: what deleting an account reads and deletes. */
interface CloudTree {
    /**
     * The ids of the documents in the collection at [path] ("users/u/portfolios"), as the server has them now;
     * throws [IOException] when the server can't be read.
     */
    suspend fun ids(path: String): List<String>

    /**
     * Deletes the documents at [paths] ("users/u/purchases/p1") in their order; returns once the server has, or
     * throws [IOException].
     */
    suspend fun delete(paths: List<String>)
}

/**
 * The collections an account keeps its records in, in its main portfolio (users/{uid}/…) and in each other one
 * (users/{uid}/portfolios/{pid}/…): every one firestore.rules lets the account write.
 */
internal val RECORD_COLLECTIONS = listOf("purchases", "assets", "otherAssets", "balanceOperations")

/** The other portfolios of an account: users/{uid}/portfolios/{pid}. */
internal const val PORTFOLIOS = "portfolios"

/**
 * Erases everything an account keeps in the cloud: the records of its main portfolio, then each other portfolio's
 * records and the portfolio itself. Every collection is read before the first delete, so a failed read leaves the
 * account whole; a delete that fails part-way leaves the rest, and erasing again finishes it.
 */
class CloudEraser(private val tree: CloudTree) {
    suspend fun erase(uid: String) {
        val user = "users/$uid"
        val books = tree.ids("$user/$PORTFOLIOS").map { "$user/$PORTFOLIOS/$it" }
        val records = (listOf(user) + books).flatMap { base ->
            RECORD_COLLECTIONS.flatMap { name -> tree.ids("$base/$name").map { "$base/$name/$it" } }
        }
        tree.delete(records + books)
    }
}

/** At most this many deletes go to the server in one batch (Firestore takes up to 500). */
private const val BATCH = 450

/**
 * [CloudTree] over Firestore. Reads come from the server only, as documents not yet in the phone's copy would
 * otherwise be missed; deletes go in batches, each waited for until the server has it.
 */
class FirestoreTree(private val database: () -> FirebaseFirestore) : CloudTree {
    override suspend fun ids(path: String): List<String> = firestore {
        database().collection(path).get(Source.SERVER).await().documents.map { it.id }
    }

    override suspend fun delete(paths: List<String>) = firestore {
        for (chunk in paths.chunked(BATCH)) {
            val batch = database().batch()
            for (path in chunk) batch.delete(database().document(path))
            batch.commit().await()
        }
    }

    /** [action], with a refusal from Firebase passed on as the [IOException] a [CloudTree] throws. */
    private suspend fun <T> firestore(action: suspend () -> T): T = try {
        action()
    } catch (e: FirebaseException) {
        throw IOException(e.localizedMessage, e)
    }
}
