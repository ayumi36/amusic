package com.akirou.amusic

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/** Firebase Auth (Email + Google). Name shown in the app comes from [currentName]. */
object Auth {
    private val auth get() = FirebaseAuth.getInstance()

    fun currentName(): String? = auth.currentUser?.let { u ->
        u.displayName?.takeIf { it.isNotBlank() } ?: u.email?.takeIf { it.isNotBlank() }
    }

    fun signOut() = auth.signOut()

    suspend fun emailLogin(email: String, password: String) {
        val u = auth.signInWithEmailAndPassword(email, password).await().user
        saveProfile(u)
    }

    suspend fun emailSignUp(email: String, password: String) {
        val u = auth.createUserWithEmailAndPassword(email, password).await().user
        saveProfile(u)
    }

    /** Needs an Activity context (Compose LocalContext in MainActivity is one). */
    suspend fun google(ctx: Context) {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(ctx.getString(R.string.default_web_client_id))
            .build()
        val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
        val cred = CredentialManager.create(ctx).getCredential(ctx, request).credential
        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
            val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
            val u = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await().user
            saveProfile(u)
        } else {
            throw IllegalStateException("Unexpected Google credential")
        }
    }

    /** Fire-and-forget users/{uid} doc in the default Firestore database (does not block login). */
    private fun saveProfile(u: FirebaseUser?) {
        u ?: return
        runCatching {
            FirebaseFirestore.getInstance().collection("users").document(u.uid).set(
                mapOf(
                    "name" to (u.displayName ?: ""),
                    "email" to (u.email ?: ""),
                    "photo" to (u.photoUrl?.toString() ?: ""),
                    "lastLogin" to com.google.firebase.Timestamp.now(),
                ),
                SetOptions.merge(),
            )
        }
    }

    /** Human message for a failed login, or null when the user just cancelled. */
    fun message(e: Throwable): String? = when (e) {
        is GetCredentialCancellationException -> null
        is GetCredentialException -> "Google sign-in failed: ${e.message ?: e.type}"
        is FirebaseAuthWeakPasswordException -> "Password too weak (min 6 characters)"
        is FirebaseAuthUserCollisionException -> "This email already has an account. Try logging in."
        is FirebaseAuthInvalidUserException -> "No account with this email"
        is FirebaseAuthInvalidCredentialsException -> "Wrong email or password"
        is FirebaseAuthException -> e.message ?: "Login failed (${e.errorCode})"
        else -> e.message ?: "Something went wrong"
    }
}
