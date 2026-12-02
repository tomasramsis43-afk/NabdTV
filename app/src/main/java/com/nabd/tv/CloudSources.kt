package com.nabd.tv

import android.app.Activity
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t ->
        if (t.isSuccessful) c.resume(t.result)
        else c.resumeWithException(t.exception ?: IllegalStateException("Task failed"))
    }
}

/**
 * The viewer's saved sources, mirrored to Firestore under users/{uid}/sources/{sourceId}.
 * Firestore rules only let the signed-in owner read or write that path.
 */
object CloudSources {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun col() = GoogleAuth.user()?.uid?.let {
        FirebaseFirestore.getInstance().collection("users").document(it).collection("sources")
    }

    suspend fun push(repo: Repo): Result<Unit> = runCatching {
        val c = col() ?: return@runCatching
        val now = System.currentTimeMillis()
        repo.savedSources().forEach { s ->
            c.document(s.id).set(
                mapOf(
                    "name" to s.name, "kind" to s.kind, "address" to s.address, "user" to s.user,
                    "pass" to s.pass, "icon" to s.icon, "color" to s.color, "updatedAt" to now
                )
            ).await()
        }
    }

    /** Downloads the account's sources, saves the ones this device lacks, and returns all of them (newest first). */
    suspend fun pull(repo: Repo): Result<List<SavedSource>> = runCatching {
        val c = col() ?: return@runCatching emptyList<SavedSource>()
        val list = c.get().await().documents.mapNotNull { d ->
            val kind = d.getString("kind") ?: return@mapNotNull null
            val addr = d.getString("address") ?: return@mapNotNull null
            SavedSource(
                d.id, d.getString("name") ?: addr, kind, addr, d.getString("user") ?: "",
                d.getString("pass") ?: "", d.getString("icon") ?: "", (d.getLong("color") ?: 0L).toInt()
            ) to (d.getLong("updatedAt") ?: 0L)
        }.sortedByDescending { it.second }.map { it.first }
        list.forEach { repo.importSource(it) }
        list
    }

    fun pushLater(repo: Repo) { scope.launch { push(repo) } }

    fun deleteLater(id: String) {
        val c = col() ?: return
        scope.launch { runCatching { c.document(id).delete().await() } }
    }
}

/** Google sign-in, then merge this device's sources with the account's. On a fresh device the first cloud source is opened. */
suspend fun AppViewModel.signInWithGoogleAndSync(activity: Activity): Boolean {
    if (GoogleAuth.signIn(activity).isFailure) { say(tx(R.string.gauth_failed)); return false }
    val cloud = CloudSources.pull(repo).getOrDefault(emptyList())
    CloudSources.push(repo)
    if (repo.currentSourceId() == null) cloud.firstOrNull()?.let { switchSource(it) }
    return true
}
