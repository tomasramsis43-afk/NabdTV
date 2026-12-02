package com.nabd.tv

import android.app.Activity
import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Optional Google account: the user's backup JSON (favourites, watch progress, language and skip-intro preferences; never the PIN or
 * provider credentials) follows them to every device. Fully automatic, there is no "sync" button:
 *  - foreground: download and merge (newest progress wins, see [Store.importBackup]);
 *  - any change to history / favourites: upload at most once every [PUSH_EVERY_MS];
 *  - leaving the app: upload immediately.
 * Everything is a no-op when the build has no Firebase config (app/google-services.json) or nobody is signed in.
 */
object AccountSync {
    private const val PUSH_EVERY_MS = 20_000L
    private const val MAX_DOC_CHARS = 900_000          // Firestore documents are limited to 1 MiB
    private const val PREFS = "nabd_account"

    private lateinit var app: Application
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null
    @Volatile private var applying = false              // true while a downloaded backup is merged, so the merge is not echoed back
    @Volatile private var pulled = false                // never upload before the first download, or this device could overwrite newer cloud data
    @Volatile private var lastPushed = ""

    /** True when this build has Firebase configured; the Settings row is hidden otherwise. */
    var available by mutableStateOf(false); private set
    var email by mutableStateOf<String?>(null); private set

    fun init(a: Application) {
        app = a
        available = runCatching { FirebaseApp.getApps(a).isNotEmpty() }.getOrDefault(false)
        if (available) email = runCatching { FirebaseAuth.getInstance().currentUser?.email }.getOrNull()
    }

    private fun uid(): String? = if (!available) null else runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()
    private fun prefs() = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun doc(uid: String, profileId: String) = FirebaseFirestore.getInstance()
        .collection("users").document(uid).collection("profiles").document(profileId)

    /** Returns null on success (or when the user simply closed the sheet), otherwise a short message to show. */
    suspend fun signIn(activity: Activity): String? {
        val res = activity.resources.getIdentifier("default_web_client_id", "string", activity.packageName)
        if (!available || res == 0) return "Google sign-in is not set up in this build"
        return try {
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(GetSignInWithGoogleOption.Builder(activity.getString(res)).build()).build()
            val cred = CredentialManager.create(activity).getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                val r = FirebaseAuth.getInstance().signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                email = r.user?.email
                pulled = false
                null
            } else "Unsupported sign-in result"
        } catch (e: GetCredentialCancellationException) {
            null
        } catch (e: Exception) {
            Diag.note("AccountSync.signIn", e)
            "Sign-in failed. Check the connection and Google Play services on this device."
        }
    }

    fun signOut(store: Store) {
        pushNow(store)                                   // last upload while still signed in
        scope.launch {
            runCatching { FirebaseAuth.getInstance().signOut() }
            runCatching { CredentialManager.create(app).clearCredentialState(ClearCredentialStateRequest()) }
            withContext(Dispatchers.Main) { email = null }
            pulled = false; lastPushed = ""
        }
    }

    /** Download and merge. [onMerged] runs on the main thread, only when the cloud copy was newer than what this device last saw. */
    fun pull(store: Store, onMerged: () -> Unit) {
        val uid = uid() ?: return
        scope.launch {
            try {
                val pid = withContext(Dispatchers.Main) { store.currentProfile.id }
                val snap = withTimeout(20_000) { doc(uid, pid).get().await() }
                val seenKey = "seen_${uid}_$pid"
                val remoteAt = snap.getLong("updatedAt") ?: 0L
                val text = snap.getString("backup").orEmpty()
                if (text.isNotEmpty() && remoteAt > prefs().getLong(seenKey, 0L)) {
                    val ok = withContext(Dispatchers.Main) {
                        applying = true
                        try { store.importBackup(text) } finally { applying = false }
                    }
                    if (ok) {
                        prefs().edit().putLong(seenKey, remoteAt).apply()
                        withContext(Dispatchers.Main) { onMerged() }
                    }
                }
                pulled = true
                // First time on this account/device: upload what only exists locally (history made before signing in).
                if (!prefs().getBoolean("up_${uid}_$pid", false)) push(store)
            } catch (e: Exception) {
                Diag.note("AccountSync.pull", e)         // offline etc.: the next foreground tries again
            }
        }
    }

    /** Called by [Store] whenever history or favourites change. Uploads are throttled, not debounced, so steady playback still syncs. */
    fun changed(@Suppress("UNUSED_PARAMETER") store: Store) {
        if (applying || !available || pending?.isActive == true || uid() == null) return
        pending = scope.launch { delay(PUSH_EVERY_MS); push(store) }
    }

    fun pushNow(store: Store) {
        if (!available || uid() == null) return
        pending?.cancel()
        scope.launch { push(store) }
    }

    private suspend fun push(store: Store) {
        val uid = uid() ?: return
        if (!pulled) return
        try {
            val (pid, text) = withContext(Dispatchers.Main) { store.currentProfile.id to store.exportBackup() }
            if (text.length > MAX_DOC_CHARS) { Diag.note("AccountSync.push", RuntimeException("backup too large: ${text.length}")); return }
            if (text == lastPushed) return
            val now = System.currentTimeMillis()
            // On a timeout the write stays in Firestore's offline queue and is delivered when the connection returns.
            withTimeout(15_000) { doc(uid, pid).set(mapOf("backup" to text, "updatedAt" to now, "v" to 2)).await() }
            lastPushed = text
            prefs().edit().putLong("seen_${uid}_$pid", now).putBoolean("up_${uid}_$pid", true).apply()
        } catch (e: Exception) {
            Diag.note("AccountSync.push", e)
        }
    }
}
