package app.grid.account

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential

/** Janela de contas do próprio Android. Devolve null quando a pessoa fecha sem escolher. */
suspend fun googleToken(a: Activity, clientId: String): String? = try {
    val c = CredentialManager.create(a).getCredential(a, GetCredentialRequest.Builder().addCredentialOption(GetSignInWithGoogleOption.Builder(clientId).build()).build()).credential
    if (c is CustomCredential && c.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) GoogleIdTokenCredential.createFrom(c.data).idToken else throw AccountError("O Google não devolveu a conta. Tente pelo e-mail")
} catch (e: GetCredentialCancellationException) { null
} catch (e: NoCredentialException) { throw AccountError("Este aparelho não tem uma conta Google. Use o e-mail")
} catch (e: GetCredentialException) { android.util.Log.w("PITDASH", "Google", e); throw AccountError("O Google não abriu neste aparelho. Tente pelo e-mail") }
