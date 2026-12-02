package com.nabd.tv

import android.app.Activity
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/** Google sign-in through Credential Manager, exchanged for a Firebase Auth session. */
object GoogleAuth {
    fun user(): FirebaseUser? = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()

    suspend fun signIn(activity: Activity): Result<FirebaseUser> = runCatching {
        val option = GetSignInWithGoogleOption.Builder(activity.getString(R.string.default_web_client_id)).build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val cred = CredentialManager.create(activity).getCredential(activity, request).credential
        require(cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            "Unexpected credential type"
        }
        val idToken = GoogleIdTokenCredential.createFrom(cred.data).idToken
        val authCred = GoogleAuthProvider.getCredential(idToken, null)
        suspendCancellableCoroutine<FirebaseUser> { cont ->
            FirebaseAuth.getInstance().signInWithCredential(authCred).addOnCompleteListener { t ->
                val u = t.result?.user
                if (t.isSuccessful && u != null) cont.resume(u)
                else cont.resumeWithException(t.exception ?: IllegalStateException("Sign-in failed"))
            }
        }
    }

    suspend fun signOut(activity: Activity) {
        runCatching { FirebaseAuth.getInstance().signOut() }
        runCatching { CredentialManager.create(activity).clearCredentialState(ClearCredentialStateRequest()) }
    }
}
