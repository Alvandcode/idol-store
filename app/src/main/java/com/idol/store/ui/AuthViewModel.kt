package com.idol.store.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.idol.store.BuildConfig
import com.idol.store.R
import com.idol.store.data.AuthManager
import com.idol.store.data.DeviceFlowStart
import com.idol.store.data.ExchangeResult
import com.idol.store.data.UserRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AuthViewModel(application: Application) : AndroidViewModel(application) {

    /** وقتی true شد، MainActivity به استور می‌رود */
    var loggedIn by mutableStateOf(false)
        private set

    var busy by mutableStateOf(false)
    var polling by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var deviceCode by mutableStateOf<String?>(null)
    var verificationUri by mutableStateOf<String?>(null)

    private var flow: DeviceFlowStart? = null

    fun openVerificationPage() {
        val app = getApplication<Application>()
        try {
            app.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(verificationUri ?: "https://github.com/login/device"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    // ---------- ورود کاربر عادی با هویت GitHub ----------

    var registrationRequired by mutableStateOf(AuthManager.pendingGithubId(application) != null)
        private set
    var userGithubLogin by mutableStateOf(AuthManager.pendingUserLogin(application))
        private set

    fun resetRegistration() {
        error = null
        deviceCode = null
        verificationUri = null
        registrationRequired = AuthManager.pendingGithubId(getApplication()) != null
        userGithubLogin = AuthManager.pendingUserLogin(getApplication())
    }

    fun startUserDeviceFlow() {
        AuthManager.clearPendingUserSession(getApplication())
        registrationRequired = false
        userGithubLogin = null
        startDeviceFlow(forAdmin = false)
    }

    fun startDeviceFlow(forAdmin: Boolean = true) {
        busy = true
        error = null
        deviceCode = null
        verificationUri = null
        viewModelScope.launch {
            try {
                val start = AuthManager.startDeviceFlow(forAdmin)
                flow = start
                deviceCode = start.userCode
                verificationUri = start.verificationUri
                polling = true
                pollLoop(start, forAdmin)
            } catch (e: Exception) {
                error = AppErrors.message(getApplication(), e)
            } finally {
                busy = false
                polling = false
            }
        }
    }

    private suspend fun pollLoop(start: DeviceFlowStart, forAdmin: Boolean) {
        var interval = start.interval.coerceAtLeast(3).toLong()
        val deadline = System.currentTimeMillis() + 15 * 60 * 1000
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000)
            when (val result = AuthManager.exchangeDeviceCode(BuildConfig.GITHUB_CLIENT_ID, start.deviceCode)) {
                is ExchangeResult.Success -> {
                    try {
                        val user = AuthManager.validateToken(result.token)
                        if (forAdmin) {
                            AuthManager.saveSession(getApplication(), result.token, user.login, user.id, result.refreshToken, result.expiresInSeconds, result.refreshTokenExpiresInSeconds)
                            loggedIn = true
                        } else {
                            // Persist the token securely before the registry request. If the
                            // public catalog is temporarily unavailable, the user can retry
                            // the lookup without repeating Device Flow.
                            AuthManager.savePendingUserSession(getApplication(), result.token, user.login, user.id, result.refreshToken, result.expiresInSeconds, result.refreshTokenExpiresInSeconds)
                            userGithubLogin = user.login
                            registrationRequired = true
                            deviceCode = null
                            if (UserRegistry.isGithubRegistered(user.id)) {
                                if (AuthManager.promotePendingUserSession(getApplication())) {
                                    registrationRequired = false
                                    userGithubLogin = null
                                    loggedIn = true
                                } else {
                                    error = getApplication<Application>().getString(R.string.user_registration_session_missing)
                                }
                            }
                        }
                    } catch (e: Exception) {
                        error = AppErrors.message(getApplication(), e)
                    }
                    return
                }
                is ExchangeResult.Pending -> Unit
                is ExchangeResult.SlowDown -> interval += 5
                is ExchangeResult.Error -> {
                    error = result.message.ifBlank {
                        getApplication<Application>().getString(R.string.err_exchange_token)
                    }
                    return
                }
            }
        }
        error = getApplication<Application>().getString(R.string.login_code_expired)
    }

    /** Open an Issue as the same GitHub account used in Device Flow. */
    fun openGithubRegistrationIssue() {
        val context = getApplication<Application>()
        val login = AuthManager.pendingUserLogin(context) ?: return
        val id = AuthManager.pendingGithubId(context) ?: return
        val title = java.net.URLEncoder.encode("[register] Idol Store", "UTF-8")
        val bodyText = "Requested GitHub account ID: $id\nRequested GitHub login: $login"
        val body = java.net.URLEncoder.encode(bodyText, "UTF-8")
        val url = "https://github.com/${BuildConfig.REGISTRY_ISSUE_REPO}/issues/new?title=$title&body=$body"
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            error = AppErrors.message(context, e)
        }
    }

    /** Re-check users.json after the registration workflow closes the Issue. */
    fun checkGithubRegistration() {
        val context = getApplication<Application>()
        val id = AuthManager.pendingGithubId(context)
        if (id == null) {
            error = context.getString(R.string.user_registration_session_missing)
            return
        }
        busy = true
        error = null
        viewModelScope.launch {
            try {
                if (UserRegistry.isGithubRegistered(id)) {
                    if (AuthManager.promotePendingUserSession(context)) {
                        registrationRequired = false
                        userGithubLogin = null
                        loggedIn = true
                    }
                    else error = context.getString(R.string.user_registration_session_missing)
                } else {
                    error = context.getString(R.string.user_registration_not_ready)
                }
            } catch (e: Exception) {
                error = AppErrors.message(context, e)
            } finally {
                busy = false
            }
        }
    }

    fun loginWithToken(token: String) {
        if (token.isBlank()) {
            error = getApplication<Application>().getString(R.string.login_err_blank_token)
            return
        }
        busy = true
        error = null
        viewModelScope.launch {
            try {
                val user = AuthManager.validateToken(token.trim())
                AuthManager.saveSession(getApplication(), token.trim(), user.login, user.id)
                loggedIn = true
            } catch (e: Exception) {
                error = AppErrors.message(getApplication(), e)
            } finally {
                busy = false
            }
        }
    }

    // Legacy email + device-token login remains available for existing accounts.
    fun loginUser(email: String, token: String) {
        val app = getApplication<Application>()
        if (!UserRegistry.isValidEmail(email)) {
            error = app.getString(R.string.err_user_bad_email)
            return
        }
        if (token.isBlank()) {
            error = app.getString(R.string.err_user_invalid_token)
            return
        }
        busy = true
        error = null
        viewModelScope.launch {
            try {
                when (val result = UserRegistry.checkLogin(app, email, token)) {
                    is UserRegistry.AuthResult.Success -> {
                        AuthManager.saveUserSession(app, result.email)
                        loggedIn = true
                    }
                    UserRegistry.AuthResult.DeviceBoundToOtherEmail ->
                        error = app.getString(R.string.err_user_device_bound)
                    UserRegistry.AuthResult.EmailBoundToOtherDevice ->
                        error = app.getString(R.string.err_user_email_bound)
                    UserRegistry.AuthResult.InvalidToken ->
                        error = app.getString(R.string.err_user_invalid_token)
                    UserRegistry.AuthResult.NotRegistered ->
                        error = app.getString(R.string.err_user_not_registered)
                }
            } finally {
                busy = false
            }
        }
    }
}
