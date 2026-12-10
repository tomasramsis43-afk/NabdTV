package com.nabd.tv

import android.app.Activity
import androidx.lifecycle.viewModelScope
import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnCompleteListener { t ->
        if (t.isSuccessful) c.resume(t.result)
        else c.resumeWithException(t.exception ?: IllegalStateException("Task failed"))
    }
}

/**
 * The viewer's saved sources, mirrored to Firestore under users/{uid}/sources/{docId}, end-to-end encrypted.
 *
 * Each document is { v: 2, data: <AES-GCM blob>, updatedAt }. The key comes from a sync passphrase that never leaves the
 * device (see [SyncCrypto]), so the Firebase project only ever holds ciphertext. Documents written by the first version
 * (plain fields, password included) are read once, re-uploaded encrypted and deleted.
 * Firestore rules (firestore.rules) only let the signed-in owner touch that path, and only in the encrypted shape.
 */
object CloudSources {
    class NotSignedIn : Exception("Not signed in")
    class NoPassphrase : Exception("No sync passphrase on this device")

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private const val PASS_PREF = "sync_pass"

    @Volatile private var cached: Triple<String, String, SyncCrypto.Keys>? = null

    private fun col(uid: String): CollectionReference =
        FirebaseFirestore.getInstance().collection("users").document(uid).collection("sources")

    /* ── passphrase (kept on the device only, encrypted with the device key) ── */

    fun hasPassphrase(repo: Repo): Boolean = passphrase(repo) != null

    private fun passphrase(repo: Repo): String? =
        repo.prefs.getString(PASS_PREF, null)?.let { Secret.decOrNull(it) }?.takeIf { it.isNotEmpty() }

    fun setPassphrase(repo: Repo, p: String) {
        val e = Secret.encOrNull(p) ?: throw Secret.SecretException("Could not protect the sync passphrase")
        repo.prefs.edit().putString(PASS_PREF, e).apply()
        cached = null
    }

    fun clearPassphrase(repo: Repo) {
        repo.prefs.edit().remove(PASS_PREF).apply()
        cached = null
    }

    private fun keys(uid: String, pass: String): SyncCrypto.Keys {
        cached?.let { (u, p, k) -> if (u == uid && p == pass) return k }
        return SyncCrypto.derive(pass, uid).also { cached = Triple(uid, pass, it) }
    }

    /* ── sync ── */

    /** Pulls, merges (newest change wins, deletions are kept), and uploads what changed. Returns the merged list. */
    suspend fun sync(repo: Repo): Result<List<SavedSource>> = withContext(Dispatchers.IO) {
        runCatching { lock.withLock { syncLocked(repo) } }
            .onFailure { if (it !is SyncCrypto.WrongKey && it !is NoPassphrase && it !is NotSignedIn) Diag.note("CloudSources.sync", it) }
    }

    private suspend fun syncLocked(repo: Repo): List<SavedSource> {
        val uid = GoogleAuth.user()?.uid ?: throw NotSignedIn()
        val pass = passphrase(repo) ?: throw NoPassphrase()
        val keys = keys(uid, pass)
        val c = col(uid)
        val docs = c.get().await().documents

        val remote = mutableMapOf<String, SavedSource>()       // by local source id
        val legacy = mutableListOf<String>()                    // plain v1 documents to remove after re-upload
        var opened = 0
        var unreadable = 0
        for (d in docs) {
            val data = d.getString("data")
            if (data == null) { legacyDoc(d)?.let { remote.putIfAbsent(it.id, it) }; legacy += d.id; continue }
            try {
                SourceSync.fromPayload(SyncCrypto.open(keys, data, d.id))?.let { remote[it.id] = it; opened++ }
            } catch (_: SyncCrypto.WrongKey) { unreadable++ }
        }
        // Nothing opens with this passphrase: it is not the one the account uses. Change nothing, locally or remotely.
        if (unreadable > 0 && opened == 0) throw SyncCrypto.WrongKey()

        val gone = repo.deletedSourceIds()
        val local = repo.savedSources()
        val merged = SourceSync.merge(local, remote.values.toList(), gone)
        if (merged != local) repo.writeSources(merged)

        for (s in merged) {
            if (remote[s.id] == s && s.id !in legacy.toSet()) continue      // already up to date in the account
            val id = SyncCrypto.docId(keys, s.id)
            c.document(id).set(mapOf("v" to 2L, "data" to SyncCrypto.seal(keys, SourceSync.toPayload(s), id), "updatedAt" to s.updatedAt)).await()
        }
        for (id in gone) c.document(SyncCrypto.docId(keys, id)).delete().await()
        for (id in legacy) c.document(id).delete().await()
        repo.clearDeletedSourceIds(gone)
        return merged
    }

    /** A document written by the first (unencrypted) version of the sync. */
    private fun legacyDoc(d: DocumentSnapshot): SavedSource? {
        val kind = d.getString("kind")?.takeIf { it == "xtream" || it == "m3u" } ?: return null
        val addr = d.getString("address")?.takeIf { it.isNotBlank() } ?: return null
        return SavedSource(
            d.id, d.getString("name") ?: addr, kind, addr, d.getString("user") ?: "", d.getString("pass") ?: "",
            d.getString("icon") ?: "", (d.getLong("color") ?: 0L).toInt().coerceIn(0, SOURCE_DOTS.size - 1), d.getLong("updatedAt") ?: 0L
        )
    }

    /**
     * Switches the account to a new passphrase: the data is first read with the current one, then every document is
     * written again under the new key and the old documents are removed.
     */
    suspend fun changePassphrase(repo: Repo, newPass: String): Result<List<SavedSource>> = withContext(Dispatchers.IO) {
        runCatching {
            lock.withLock {
                val uid = GoogleAuth.user()?.uid ?: throw NotSignedIn()
                syncLocked(repo)                                   // proves the current passphrase and merges first
                val old = col(uid).get().await().documents.map { it.id }
                setPassphrase(repo, newPass)
                val keys = keys(uid, newPass)
                val c = col(uid)
                val fresh = repo.savedSources().map { s ->
                    val id = SyncCrypto.docId(keys, s.id)
                    c.document(id).set(mapOf("v" to 2L, "data" to SyncCrypto.seal(keys, SourceSync.toPayload(s), id), "updatedAt" to s.updatedAt)).await()
                    id
                }.toSet()
                for (id in old) if (id !in fresh) c.document(id).delete().await()
                repo.savedSources()
            }
        }.onFailure { if (it !is SyncCrypto.WrongKey) Diag.note("CloudSources.changePassphrase", it) }
    }

    /** Background sync after a local change; does nothing when signed out or before a passphrase is set. */
    fun pushLater(repo: Repo) {
        if (GoogleAuth.user() == null || !hasPassphrase(repo)) return
        scope.launch { sync(repo) }
    }
}

/* ───────── view-model side: sign-in, passphrase prompts, messages ───────── */

/** Google sign-in, then the encrypted sync. The first time on a device the viewer is asked for the sync passphrase. */
suspend fun AppViewModel.signInWithGoogleAndSync(activity: Activity): Boolean {
    if (GoogleAuth.signIn(activity).isFailure) { say(tx(R.string.gauth_failed)); return false }
    if (CloudSources.hasPassphrase(repo)) syncAccount() else askSyncPassphrase()
    return true
}

suspend fun AppViewModel.signOutGoogle(activity: Activity) {
    GoogleAuth.signOut(activity)
    CloudSources.clearPassphrase(repo)
}

/** Asks for the sync passphrase ([change] = replace the one the account uses now). */
fun AppViewModel.askSyncPassphrase(change: Boolean = false) {
    prompt = PromptRequest(
        tx(if (change) R.string.sync_pass_change else R.string.sync_pass_title), "", secret = true,
        hint = tx(R.string.sync_pass_hint, SyncCrypto.MIN_PASSPHRASE)
    ) { raw ->
        val p = raw.trim()
        if (p.length < SyncCrypto.MIN_PASSPHRASE) say(tx(R.string.sync_pass_short, SyncCrypto.MIN_PASSPHRASE))
        else viewModelScope.launch {
            if (change) {
                CloudSources.changePassphrase(repo, p)
                    .onSuccess { say(tx(R.string.sync_pass_changed)) }
                    .onFailure { reportSyncFailure(it) }
            } else {
                runCatching { CloudSources.setPassphrase(repo, p) }
                    .onSuccess { syncAccount() }
                    .onFailure { say(tx(R.string.sync_failed)) }
            }
        }
    }
}

/** Runs the sync now and tells the viewer how it went. On a fresh device the first synced provider is opened. */
suspend fun AppViewModel.syncAccount(): Boolean {
    syncBusy = true
    val r = try { CloudSources.sync(repo) } finally { syncBusy = false }
    r.onSuccess { list ->
        if (repo.currentSourceId() == null) list.firstOrNull()?.let { switchSource(it) }
        say(tx(R.string.sync_done, list.size))
    }.onFailure { reportSyncFailure(it) }
    return r.isSuccess
}

private fun AppViewModel.reportSyncFailure(e: Throwable) = when (e) {
    is SyncCrypto.WrongKey -> { CloudSources.clearPassphrase(repo); say(tx(R.string.sync_wrong_pass)) }
    is CloudSources.NoPassphrase -> askSyncPassphrase()
    is CloudSources.NotSignedIn -> say(tx(R.string.gauth_failed))
    else -> say(tx(R.string.sync_failed))
}
