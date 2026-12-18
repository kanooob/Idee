package com.example.nostr

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.MutableContextWrapper
import androidx.credentials.CreatePasswordRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPasswordOption
import androidx.credentials.PasswordCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import kotlinx.coroutines.CancellationException

sealed interface PasswordSaveOutcome {
    data object Saved : PasswordSaveOutcome
    data object Cancelled : PasswordSaveOutcome
    data class Unavailable(val reason: String) : PasswordSaveOutcome
}

sealed interface PasswordLoadOutcome {
    data class Loaded(val pseudo: String, val keySecret: String) : PasswordLoadOutcome
    data object Cancelled : PasswordLoadOutcome
    data class Failed(val reason: String) : PasswordLoadOutcome
}

object PasswordManagerHelper {

    private tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    suspend fun saveNostrKey(
        context: Context,
        pseudo: String,
        nsecKey: String,
    ): PasswordSaveOutcome {
        val activity = context.findActivity()
            ?: return PasswordSaveOutcome.Unavailable("Activité introuvable")
        val credentialManager = CredentialManager.create(activity)
        val request = CreatePasswordRequest(
            id = pseudo.ifBlank { "Mes Idée" },
            password = nsecKey,
        )
        return try {
            credentialManager.createCredential(
                context = MutableContextWrapper(activity),
                request = request,
            )
            PasswordSaveOutcome.Saved
        } catch (e: CancellationException) {
            throw e
        } catch (_: CreateCredentialCancellationException) {
            PasswordSaveOutcome.Cancelled
        } catch (e: CreateCredentialException) {
            PasswordSaveOutcome.Unavailable(e.errorMessage?.toString() ?: "Gestionnaire indisponible")
        } catch (e: Exception) {
            PasswordSaveOutcome.Unavailable(e.message ?: "Erreur lors de la sauvegarde")
        }
    }

    suspend fun loadNostrKey(context: Context): PasswordLoadOutcome {
        val activity = context.findActivity()
            ?: return PasswordLoadOutcome.Failed("Activité introuvable")
        val credentialManager = CredentialManager.create(activity)
        val request = GetCredentialRequest(
            credentialOptions = listOf(GetPasswordOption()),
        )
        return try {
            val response = credentialManager.getCredential(
                context = MutableContextWrapper(activity),
                request = request,
            )
            val cred = response.credential
            if (cred is PasswordCredential) {
                PasswordLoadOutcome.Loaded(
                    pseudo = cred.id,
                    keySecret = cred.password,
                )
            } else {
                PasswordLoadOutcome.Failed("Aucune clé mot de passe trouvée")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: GetCredentialCancellationException) {
            PasswordLoadOutcome.Cancelled
        } catch (e: GetCredentialException) {
            PasswordLoadOutcome.Failed(e.errorMessage?.toString() ?: "Aucune clé enregistrée")
        } catch (e: Exception) {
            PasswordLoadOutcome.Failed(e.message ?: "Impossible de récupérer la clé")
        }
    }
}
