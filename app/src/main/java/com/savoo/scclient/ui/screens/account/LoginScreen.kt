package com.savoo.scclient.ui.screens.account

import com.savoo.scclient.ui.navigation.aboveDock
import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.savoo.scclient.R
import kotlinx.coroutines.delay

private const val SIGN_IN_URL = "https://soundcloud.com/signin"
private const val AUTO_LOGIN_TIMEOUT_MS = 45_000L
private const val FILL_POLL_INTERVAL_MS = 700L
private const val LOG_TAG = "ResonaLogin"

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoginScreen(
    onTokenReceived: (String) -> Unit,
    onCookiesReceived: (String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isSigningIn by remember { mutableStateOf(false) }
    var attemptId by remember { mutableStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showBrowser by remember { mutableStateOf(false) }
    var browserStartUrl by remember { mutableStateOf(SIGN_IN_URL) }

    if (showBrowser) {
        OAuthWebViewScreen(
            startUrl = browserStartUrl,
            onTokenReceived = onTokenReceived,
            onCookiesReceived = onCookiesReceived,
            onCancel = { showBrowser = false },
        )
        return
    }

    Box(Modifier.fillMaxSize()) {
        if (isSigningIn) {
            key(attemptId) {
                HiddenAutoLoginWebView(
                    email = email,
                    password = password,
                    onTokenReceived = { token ->
                        isSigningIn = false
                        onTokenReceived(token)
                    },
                    onCookiesReceived = onCookiesReceived,
                    onFailed = {
                        isSigningIn = false
                        errorMessage = null
                        browserStartUrl = SIGN_IN_URL
                        showBrowser = true
                    },
                    onCredentialsRejected = { message ->
                        isSigningIn = false
                        errorMessage = message
                    },
                )
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        ) {
        val availableHeight = maxHeight
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = availableHeight)
                .aboveDock()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                Icons.Filled.Person,
                contentDescription = null,
                modifier = Modifier.size(64.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                stringResource(R.string.account_sign_in_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                stringResource(R.string.account_sign_in_desc),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.height(28.dp))

            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text(stringResource(R.string.login_email_label)) },
                leadingIcon = { Icon(Icons.Filled.Mail, contentDescription = null) },
                singleLine = true,
                enabled = !isSigningIn,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Email),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text(stringResource(R.string.login_password_label)) },
                leadingIcon = { Icon(Icons.Filled.Lock, contentDescription = null) },
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            if (passwordVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = null,
                        )
                    }
                },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                singleLine = true,
                enabled = !isSigningIn,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            errorMessage?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(20.dp))

            Button(
                onClick = {
                    errorMessage = null
                    attemptId++
                    isSigningIn = true
                },
                enabled = !isSigningIn && email.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSigningIn) {
                    LoadingIndicator(modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.login_signing_in))
                } else {
                    Text(stringResource(R.string.login_sign_in_button))
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                HorizontalDivider(modifier = Modifier.weight(1f))
                Text(
                    stringResource(R.string.login_or_continue_with),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                HorizontalDivider(modifier = Modifier.weight(1f))
            }
            Spacer(Modifier.height(16.dp))

            OutlinedButton(
                onClick = { browserStartUrl = SIGN_IN_URL; showBrowser = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.login_continue_google))
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { browserStartUrl = SIGN_IN_URL; showBrowser = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.login_continue_facebook))
            }

            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { browserStartUrl = SIGN_IN_URL; showBrowser = true }) {
                Text(stringResource(R.string.login_trouble_use_browser))
            }
        }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HiddenAutoLoginWebView(
    email: String,
    password: String,
    onTokenReceived: (String) -> Unit,
    onCookiesReceived: (String) -> Unit,
    onFailed: () -> Unit,
    onCredentialsRejected: (String) -> Unit,
) {
    var succeeded by remember { mutableStateOf(false) }
    val cancelled = remember { booleanArrayOf(false) }
    val capture = remember {
        WebViewTokenCapture(
            onTokenCaptured = { token ->
                if (!cancelled[0] && !succeeded) {
                    succeeded = true
                    onTokenReceived(token)
                }
            },
            onCookiesCaptured = { cookies -> if (!cancelled[0] && !succeeded) onCookiesReceived(cookies) },
        )
    }

    LaunchedEffect(Unit) {
        delay(AUTO_LOGIN_TIMEOUT_MS)
        if (!succeeded) onFailed()
    }

    DisposableEffect(Unit) { onDispose { cancelled[0] = true } }

    AndroidView(
        modifier = Modifier.fillMaxSize().background(Color.Transparent),
        factory = { context ->
            WebView(context).apply {
                configureSoundCloudLogin()
                alpha = 0f
                webViewClient = capture.newClient {
                    if (!cancelled[0] && !succeeded) {
                        succeeded = true
                        onFailed()
                    }
                }
                loadUrl(SIGN_IN_URL)
                schedulePolledFill(
                    email = email,
                    password = password,
                    cancelled = cancelled,
                    isDone = { succeeded },
                    onCredentialsRejected = { message ->
                        succeeded = true
                        onCredentialsRejected(message)
                    },
                    onChallengeDetected = {
                        succeeded = true
                        onFailed()
                    },
                )
            }
        },
        onRelease = { it.destroy() },
    )
}

private fun WebView.schedulePolledFill(
    email: String,
    password: String,
    cancelled: BooleanArray,
    isDone: () -> Boolean,
    onCredentialsRejected: (String) -> Unit,
    onChallengeDetected: () -> Unit,
) {
    val fillJs = buildFillScript(email, password)
    lateinit var tick: () -> Unit
    tick = letTick@{
        if (!cancelled[0] && !isDone()) {
            if (!isSoundCloudWebPage(url?.let(Uri::parse))) {
                postDelayed({ tick() }, FILL_POLL_INTERVAL_MS)
                return@letTick
            }
            evaluateJavascript(fillJs) { rawResult ->
                if (cancelled[0] || isDone()) return@evaluateJavascript
                val result = rawResult?.removeSurrounding("\"")?.replace("\\\"", "\"").orEmpty()
                com.savoo.scclient.debug.DebugLog.log(LOG_TAG, "fill attempt result: $result")
                when {
                    result.startsWith("error_detected:") ->
                        onCredentialsRejected(result.removePrefix("error_detected:"))
                    result.startsWith("challenge_detected:") ->
                        onChallengeDetected()
                }
            }
            postDelayed({ tick() }, FILL_POLL_INTERVAL_MS)
        }
    }
    postDelayed({ tick() }, FILL_POLL_INTERVAL_MS)
}

private fun jsString(value: String): String {
    val escaped = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r")
    return "\"$escaped\""
}

private fun buildFillScript(email: String, password: String): String = """
    (function() {
        try {
            var state = window.__resonaAutoLogin || (window.__resonaAutoLogin = {
                emailClickedAt: 0,
                passwordClickedAt: 0
            });
            function isVisible(el) {
                if (!el || !el.isConnected) return false;
                var node = el;
                while (node && node.nodeType === 1) {
                    if (node.hasAttribute('hidden') ||
                        node.getAttribute('aria-hidden') === 'true' ||
                        (node.className && typeof node.className === 'string' &&
                         /(^|\s)form-element-wrapper--hidden(\s|$)/.test(node.className))) return false;
                    var s = window.getComputedStyle(node);
                    if (s) {
                        if (s.display === 'none' || s.visibility === 'hidden' || s.visibility === 'collapse') return false;
                        var op = parseFloat(s.opacity || '1');
                        if (!isNaN(op) && op <= 0) return false;
                    }
                    node = node.parentElement;
                }
                var r = el.getBoundingClientRect();
                return r.width > 1 && r.height > 1;
            }
            function setNativeValue(el, value) {
                el.focus();
                var proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
                var desc = Object.getOwnPropertyDescriptor(proto, 'value');
                if (desc && desc.set) { desc.set.call(el, value); } else { el.value = value; }
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
            }
            function isEnabled(el) {
                return !!el && !el.disabled && el.getAttribute('disabled') === null &&
                    el.getAttribute('aria-disabled') !== 'true' &&
                    !(el.className && typeof el.className === 'string' &&
                      /(^|\s)(disabled|is-disabled)(\s|$)/.test(el.className));
            }
            function findSubmit(scope, preferredId) {
                if (preferredId) {
                    var exact = document.getElementById(preferredId);
                    if (exact && isVisible(exact)) return isEnabled(exact) ? exact : 'disabled';
                }
                var root = scope || document;
                var selectors = ['button[type="submit"]', 'input[type="submit"]', 'button', '[role="button"]'];
                for (var s = 0; s < selectors.length; s++) {
                    var els = root.querySelectorAll(selectors[s]);
                    for (var i = 0; i < els.length; i++) {
                        var el = els[i];
                        if (!isVisible(el)) continue;
                        var txt = (el.innerText || el.value || el.textContent || '').trim();
                        if (!/continue|next|sign\s*in|log\s*in|submit/i.test(txt)) continue;
                        if (/google|facebook|apple|twitter/i.test(txt)) continue;
                        return isEnabled(el) ? el : 'disabled';
                    }
                }
                return null;
            }
            function findEmailInput() {
                var byId = document.getElementById('sign_in_up_email');
                if (byId && isVisible(byId)) return byId;
                var sels = [
                    'input[autocomplete="username" i]',
                    'input[type="email" i]',
                    'input[name="email" i]',
                    'input[name*="email" i]',
                    'input[id*="email" i]'
                ];
                for (var s = 0; s < sels.length; s++) {
                    var els = document.querySelectorAll(sels[s]);
                    for (var i = 0; i < els.length; i++) {
                        if (els[i].type !== 'hidden' && isVisible(els[i])) return els[i];
                    }
                }
                return null;
            }
            function isHiddenPassword(el) {
                if (el.id === 'hidden_password_field') return true;
                if (el.closest('.form-element-wrapper--hidden, [hidden], [aria-hidden="true"]')) return true;
                return false;
            }
            function findPasswordInput() {
                var byId = document.getElementById('enter_password_field');
                if (byId && isVisible(byId) && !isHiddenPassword(byId)) return byId;
                var sels = ['input[type="password" i]', 'input[name="password" i]', 'input[autocomplete="current-password" i]'];
                for (var s = 0; s < sels.length; s++) {
                    var els = document.querySelectorAll(sels[s]);
                    for (var i = 0; i < els.length; i++) {
                        if (isVisible(els[i]) && !isHiddenPassword(els[i])) return els[i];
                    }
                }
                return null;
            }
            function findByText(selector, re) {
                var els = document.querySelectorAll(selector);
                for (var i = 0; i < els.length; i++) {
                    var t = (els[i].innerText || els[i].textContent || '').trim();
                    if (re.test(t) && isVisible(els[i]) && isEnabled(els[i])) return els[i];
                }
                return null;
            }
            function visibleError() {
                var els = document.querySelectorAll('p.validation-error, .wl-error-text, [role="alert"]');
                var seen = {};
                for (var i = 0; i < els.length; i++) {
                    if (!isVisible(els[i])) continue;
                    var t = (els[i].innerText || els[i].textContent || '').replace(/\s+/g, ' ').trim();
                    if (t && t.length < 300 && !seen[t]) { seen[t] = true; return t; }
                }
                return null;
            }

            if (location.hostname.indexOf('captcha-delivery.com') !== -1) {
                return 'challenge_detected:captcha';
            }
            var challenge = document.querySelector(
                'iframe[src*="captcha" i], iframe[src*="hcaptcha" i], iframe[title*="captcha" i], ' +
                'iframe[src*="datadome" i], .g-recaptcha, [data-hcaptcha-widget-id], [class*="challenge" i]'
            );
            if (challenge && isVisible(challenge)) return 'challenge_detected:captcha';

            var errorText = visibleError();
            if (errorText) return 'error_detected:' + errorText;

            var passInput = findPasswordInput();
            if (passInput) {
                if (passInput.value !== ${jsString(password)}) {
                    setNativeValue(passInput, ${jsString(password)});
                    return 'password_step:filled_waiting';
                }
                var form = passInput.closest('form') || passInput.parentElement;
                var passBtn = findSubmit(form, 'enter_password_submit');
                if (passBtn === 'disabled' || !passBtn) {
                    if (!state.passwordClickedAt) {
                        passInput.dispatchEvent(new Event('input', { bubbles: true }));
                    }
                    return 'password_step:waiting_submit';
                }
                var now = Date.now();
                if (state.passwordClickedAt && now - state.passwordClickedAt < 3000) {
                    return 'password_step:waiting_result';
                }
                state.passwordClickedAt = now;
                passBtn.click();
                return 'password_step:clicked';
            }

            var emailInput = findEmailInput();
            if (emailInput) {
                if (emailInput.value !== ${jsString(email)}) {
                    setNativeValue(emailInput, ${jsString(email)});
                    return 'email_step:filled_waiting';
                }
                var form2 = emailInput.closest('form') || emailInput.parentElement;
                var emailBtn = findSubmit(form2, 'sign_in_up_submit');
                if (emailBtn === 'disabled' || !emailBtn) {
                    if (!state.emailClickedAt) {
                        emailInput.dispatchEvent(new Event('input', { bubbles: true }));
                    }
                    return 'email_step:waiting_submit';
                }
                var now2 = Date.now();
                if (state.emailClickedAt && now2 - state.emailClickedAt < 3000) {
                    return 'email_step:waiting_result';
                }
                state.emailClickedAt = now2;
                emailBtn.click();
                return 'email_step:clicked';
            }

            var emailEntry = findByText('button', /continue.*email|use email|email/i) ||
                findByText('a', /continue.*email|use email|email/i) ||
                findByText('[role="button"]', /continue.*email|use email|email/i);
            if (emailEntry) {
                emailEntry.click();
                return 'clicked_email_entry';
            }

            return 'no_match_yet';
        } catch (e) {
            return 'error:' + (e && e.message ? e.message : 'unknown');
        }
    })()
""".trimIndent()
