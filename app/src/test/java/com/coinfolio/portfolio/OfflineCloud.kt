@file:JvmName("OfflineCloud")

package com.coinfolio.portfolio

import com.coinfolio.portfolio.data.CloudRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import org.mockito.Mockito.RETURNS_DEEP_STUBS
import org.mockito.Mockito.mock

/**
 * The cloud of account [uid] for a test that only needs one to be open: no one is signed in to it, and its database is
 * a stand-in, so it reads and writes nothing. A CloudRepository on the real Firestore (CloudRepository(uid)) would
 * start Firestore's client as soon as it names a collection; that client goes on opening its database on a thread of
 * its own after the test is over, in the context of an application Robolectric has let go of, and it fails a later
 * test there (Firestore's "Internal error"), or loads Robolectric's native graphics at the same moment as that test
 * and leaves them unloaded for the rest of the run.
 */
fun offlineCloud(uid: String): CloudRepository =
    CloudRepository(uid, mock(FirebaseAuth::class.java), mock(FirebaseFirestore::class.java, RETURNS_DEEP_STUBS))
