package com.akirou.amusic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Base64
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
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

    private const val BACKEND = "https://amusic-backend.onrender.com"

    fun signOut() = auth.signOut()

    fun photoUrl(): String? = auth.currentUser?.photoUrl?.toString()

    /**
     * One 1024px WebP is stored; each view asks ImageKit for the size it needs (px = target size in pixels).
     * Non-ImageKit URLs (e.g. a Google account photo) are returned unchanged.
     */
    fun dpUrl(url: String?, px: Int): String? {
        if (url.isNullOrBlank()) return null
        // Google account photos come as ...=s96-c (96px); ask for the size we need instead
        if (url.contains("googleusercontent.com")) {
            val base = url.replace(Regex("=s\\d+(-c)?$"), "")
            return "$base=s$px-c"
        }
        if (!url.contains("imagekit.io") || url.contains("?")) return url
        return "$url?tr=w-$px,h-$px,c-at_max,q-80,f-webp"
    }

    fun email(): String? = auth.currentUser?.email

    fun usesPassword(): Boolean = auth.currentUser?.providerData?.any { it.providerId == "password" } == true

    fun signInMethod(): String = when {
        usesPassword() -> "Email & password"
        auth.currentUser?.providerData?.any { it.providerId == "google.com" } == true -> "Google"
        else -> "Email code"
    }

    suspend fun updateName(name: String) {
        val user = auth.currentUser ?: throw IllegalStateException("Not signed in")
        user.updateProfile(UserProfileChangeRequest.Builder().setDisplayName(name).build()).await()
        runCatching {
            FirebaseFirestore.getInstance().collection("users").document(user.uid)
                .set(mapOf("name" to name), SetOptions.merge())
        }
    }

    suspend fun sendReset(email: String) {
        auth.sendPasswordResetEmail(email).await()
    }

    /**
     * Uploads the adjusted WebP (from [cropToWebp]) through amusic-backend (ImageKit),
     * saves the URL on the Firebase profile + users/{uid} in Firestore, then deletes the previous upload. Returns the new URL.
     */
    suspend fun uploadPhoto(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        val user = auth.currentUser ?: throw IllegalStateException("Not signed in")
        val token = user.getIdToken(false).await().token ?: throw IllegalStateException("No auth token")
        val dataUrl = "data:image/webp;base64," + Base64.encodeToString(bytes, Base64.NO_WRAP)
        val res = post(
            "$BACKEND/upload-image", token,
            JSONObject().put("image", dataUrl).put("fileName", "dp_${System.currentTimeMillis()}.webp"),
        )
        val url = res.getString("url")
        val fileId = res.getString("fileId")
        val doc = FirebaseFirestore.getInstance().collection("users").document(user.uid)
        val oldId = runCatching { doc.get().await().getString("photoFileId") }.getOrNull()
        user.updateProfile(UserProfileChangeRequest.Builder().setPhotoUri(Uri.parse(url)).build()).await()
        runCatching { doc.set(mapOf("photo" to url, "photoFileId" to fileId), SetOptions.merge()).await() }
        if (!oldId.isNullOrBlank() && oldId != fileId) {
            runCatching { post("$BACKEND/delete-image", token, JSONObject().put("fileId", oldId)) }
        }
        url
    }

    /** Decodes a picked image (EXIF-rotated), downscaled so its longest side is at most [maxSide]. */
    fun loadBitmap(ctx: Context, uri: Uri, maxSide: Int = 2048): Bitmap {
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        return ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            dec.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val m = maxOf(info.size.width, info.size.height)
            if (m > maxSide) {
                val s = maxSide.toFloat() / m
                dec.setTargetSize((info.size.width * s).toInt().coerceAtLeast(1), (info.size.height * s).toInt().coerceAtLeast(1))
            }
        }
    }

    /** Crops the square (cx, cy, size in bitmap pixels), scales it to at most 1024x1024 and encodes lossy WebP. */
    fun cropToWebp(bmp: Bitmap, cx: Int, cy: Int, size: Int): ByteArray {
        val s = size.coerceIn(1, minOf(bmp.width, bmp.height))
        val x = cx.coerceIn(0, bmp.width - s)
        val y = cy.coerceIn(0, bmp.height - s)
        var sq = Bitmap.createBitmap(bmp, x, y, s, s)
        if (s > 1024) sq = Bitmap.createScaledBitmap(sq, 1024, 1024, true)
        val out = ByteArrayOutputStream()
        @Suppress("DEPRECATION")
        val fmt = if (android.os.Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.WEBP
        sq.compress(fmt, 85, out)
        return out.toByteArray()
    }

    private fun post(url: String, token: String?, body: JSONObject): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 60_000 // Render free tier may need a cold start
            c.readTimeout = 60_000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException(runCatching { JSONObject(text).getString("error") }.getOrDefault("Server error $code"))
            }
            return JSONObject(text)
        } finally {
            c.disconnect()
        }
    }

    /** Asks amusic-backend to mail a 6-digit login code. */
    suspend fun sendCode(email: String) {
        withContext(Dispatchers.IO) { post("$BACKEND/auth/send-code", null, JSONObject().put("email", email)) }
    }

    /** Trades the mailed code for a Firebase custom token and signs in with it. */
    suspend fun codeLogin(email: String, code: String) {
        val res = withContext(Dispatchers.IO) {
            post("$BACKEND/auth/verify-code", null, JSONObject().put("email", email).put("code", code))
        }
        val u = auth.signInWithCustomToken(res.getString("token")).await().user
        saveProfile(u)
    }

    /** Needs an Activity context (Compose LocalContext in MainActivity is one). */
    suspend fun google(ctx: Context) {
        // the "Sign in with Google" dialog, not the bottom sheet of GetGoogleIdOption
        val option = GetSignInWithGoogleOption.Builder(ctx.getString(R.string.default_web_client_id)).build()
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
        is java.net.SocketTimeoutException -> "The server took too long. Try again."
        is java.io.IOException, is com.google.firebase.FirebaseNetworkException -> "No internet connection. Check it and try again."
        is GetCredentialException -> "Google sign-in failed: ${e.message ?: e.type}"
        is FirebaseAuthWeakPasswordException -> "Password too weak (min 6 characters)"
        is FirebaseAuthUserCollisionException -> "This email already has an account. Try logging in."
        is FirebaseAuthInvalidUserException -> "No account with this email"
        is FirebaseAuthInvalidCredentialsException -> "Wrong email or password"
        is FirebaseAuthException -> e.message ?: "Login failed (${e.errorCode})"
        else -> e.message ?: "Something went wrong"
    }
}
