package dev.guardian.ide.auth

import com.intellij.credentialStore.CredentialAttributes
import com.intellij.credentialStore.Credentials
import com.intellij.credentialStore.generateServiceName
import com.intellij.ide.passwordSafe.PasswordSafe
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service

/**
 * Stores the NVIDIA API key in the IDE's secure
 * PasswordSafe — never in plain settings files.
 */
@Service(Service.Level.APP)
class CredentialsService {

    private val attributes =
        CredentialAttributes(generateServiceName("Code Guardian", "nvidia-token"))

    fun getToken(): String? =
        PasswordSafe.instance.getPassword(attributes)?.takeIf { it.isNotBlank() }

    fun setToken(token: String?) {
        val creds = if (token.isNullOrBlank()) null else Credentials(null, token)
        PasswordSafe.instance.set(attributes, creds)
    }

    fun isAuthenticated(): Boolean = getToken() != null

    companion object {
        fun getInstance(): CredentialsService = service()
    }
}
