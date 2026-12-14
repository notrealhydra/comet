package com.music.comet.access

import android.content.Context
import android.util.Patterns
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
import com.music.comet.R
import com.music.comet.ui.onboarding.SignInMeshPalettes
import com.music.comet.ui.onboarding.WelcomeBackButton
import com.music.comet.ui.onboarding.WelcomeMeshBackdrop
import com.music.comet.ui.onboarding.WelcomePage
import com.music.comet.ui.onboarding.WelcomePillButton
import com.music.comet.ui.onboarding.WelcomePillField
import com.music.comet.ui.onboarding.WelcomeTitle
import com.music.comet.ui.player.cyclingMeshPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private const val PAGE_SIGN_IN = 0
private const val PAGE_SIGN_UP = 1
private const val MIN_PASSWORD_LENGTH = 8
private val ErrorCoral = Color(0xFFFF6961)

@Composable
fun AuthScreen(
    sessionNotice: String? = null,
    skipAutoSignIn: Boolean = false,
    onAuthSuccess: () -> Unit,
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    var page by rememberSaveable { mutableIntStateOf(PAGE_SIGN_IN) }
    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    var isSubmittingEmail by remember { mutableStateOf(false) }
    var isSigningInGoogle by remember { mutableStateOf(false) }
    var isCheckingAutoSignIn by remember { mutableStateOf(!skipAutoSignIn) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember(sessionNotice) { mutableStateOf(sessionNotice) }

    var showForgotDialog by rememberSaveable { mutableStateOf(false) }
    var resetEmail by rememberSaveable { mutableStateOf("") }
    var isSendingReset by remember { mutableStateOf(false) }

    val isBusy = isSubmittingEmail || isSigningInGoogle

    BackHandler(enabled = page == PAGE_SIGN_UP && !isBusy) {
        errorMessage = null
        infoMessage = null
        confirmPassword = ""
        page = PAGE_SIGN_IN
    }

    LaunchedEffect(skipAutoSignIn) {
        if (skipAutoSignIn) {
            isCheckingAutoSignIn = false
        } else {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {
                    isCheckingAutoSignIn = false
                    onAuthSuccess()
                },
                onUnauthenticated = {
                    isCheckingAutoSignIn = false
                },
                scope = scope,
            )
        }
    }

    val submitSignIn: () -> Unit = submit@{
        if (isBusy) return@submit
        val trimmedEmail = email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            errorMessage = context.getString(R.string.auth_error_invalid_email)
            return@submit
        }
        if (password.isEmpty()) {
            errorMessage = context.getString(R.string.auth_error_wrong_credentials)
            return@submit
        }
        focusManager.clearFocus()
        errorMessage = null
        infoMessage = null
        isSubmittingEmail = true
        scope.launch {
            try {
                Firebase.auth.signInWithEmailAndPassword(trimmedEmail, password).await()
                isSubmittingEmail = false
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isSubmittingEmail = false
                errorMessage = mapFirebaseAuthError(context, e)
            }
        }
    }

    val submitSignUp: () -> Unit = submit@{
        if (isBusy) return@submit
        val trimmedEmail = email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(trimmedEmail).matches()) {
            errorMessage = context.getString(R.string.auth_error_invalid_email)
            return@submit
        }
        if (password.length < MIN_PASSWORD_LENGTH) {
            errorMessage = context.getString(R.string.auth_error_password_short)
            return@submit
        }
        if (password != confirmPassword) {
            errorMessage = context.getString(R.string.auth_error_password_mismatch)
            return@submit
        }
        focusManager.clearFocus()
        errorMessage = null
        infoMessage = null
        isSubmittingEmail = true
        scope.launch {
            try {
                Firebase.auth.createUserWithEmailAndPassword(trimmedEmail, password).await()
                isSubmittingEmail = false
                onAuthSuccess()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                isSubmittingEmail = false
                errorMessage = mapFirebaseAuthError(context, e)
            }
        }
    }

    val triggerGoogleSignIn: () -> Unit = google@{
        if (isBusy || isCheckingAutoSignIn) return@google
        focusManager.clearFocus()
        errorMessage = null
        infoMessage = null
        isSigningInGoogle = true
        onGoogleSignInClicked(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = {
                isSigningInGoogle = false
                onAuthSuccess()
            },
            onAuthError = { msg ->
                isSigningInGoogle = false
                errorMessage = msg
            },
            scope = scope,
            onAuthCancelled = {
                isSigningInGoogle = false
            },
        )
    }

    val palette = cyclingMeshPalette(SignInMeshPalettes)

    WelcomeMeshBackdrop(
        palette = palette,
        trackKey = page,
    ) {
        AnimatedContent(
            targetState = page,
            transitionSpec = {
                val forward = targetState > initialState
                val slide = tween<IntOffset>(420)
                (slideInHorizontally(slide) { if (forward) it / 3 else -it / 3 } + fadeIn(tween(320, 100)))
                    .togetherWith(
                        slideOutHorizontally(slide) { if (forward) -it / 3 else it / 3 } + fadeOut(tween(200)),
                    )
            },
            label = "authPage",
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding(),
        ) { shownPage ->
            WelcomePage {
                if (shownPage == PAGE_SIGN_IN) {
                    SignInPage(
                        email = email,
                        onEmailChange = {
                            email = it
                            errorMessage = null
                        },
                        password = password,
                        onPasswordChange = {
                            password = it
                            errorMessage = null
                        },
                        passwordVisible = passwordVisible,
                        onTogglePasswordVisible = { passwordVisible = !passwordVisible },
                        errorMessage = errorMessage,
                        infoMessage = infoMessage,
                        isSubmittingEmail = isSubmittingEmail,
                        isSigningInGoogle = isSigningInGoogle,
                        isBusy = isBusy,
                        onSignIn = submitSignIn,
                        onGoToCreateAccount = {
                            errorMessage = null
                            infoMessage = null
                            confirmPassword = ""
                            page = PAGE_SIGN_UP
                        },
                        onForgotPassword = {
                            resetEmail = email.trim()
                            showForgotDialog = true
                        },
                        onContinueWithGoogle = triggerGoogleSignIn,
                    )
                } else {
                    SignUpPage(
                        email = email,
                        onEmailChange = {
                            email = it
                            errorMessage = null
                        },
                        password = password,
                        onPasswordChange = {
                            password = it
                            errorMessage = null
                        },
                        confirmPassword = confirmPassword,
                        onConfirmPasswordChange = {
                            confirmPassword = it
                            errorMessage = null
                        },
                        passwordVisible = passwordVisible,
                        onTogglePasswordVisible = { passwordVisible = !passwordVisible },
                        errorMessage = errorMessage,
                        isSubmittingEmail = isSubmittingEmail,
                        isSigningInGoogle = isSigningInGoogle,
                        isBusy = isBusy,
                        onBack = {
                            errorMessage = null
                            infoMessage = null
                            confirmPassword = ""
                            page = PAGE_SIGN_IN
                        },
                        onCreateAccount = submitSignUp,
                        onContinueWithGoogle = triggerGoogleSignIn,
                    )
                }
            }
        }
    }

    if (showForgotDialog) {
        ForgotPasswordDialog(
            email = resetEmail,
            onEmailChange = { resetEmail = it },
            isSending = isSendingReset,
            onDismiss = {
                if (!isSendingReset) showForgotDialog = false
            },
            onSend = {
                val target = resetEmail.trim()
                if (!Patterns.EMAIL_ADDRESS.matcher(target).matches()) return@ForgotPasswordDialog
                isSendingReset = true
                scope.launch {
                    try {
                        Firebase.auth.sendPasswordResetEmail(target).await()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Show the same confirmation whether or not the account exists.
                    } finally {
                        isSendingReset = false
                        showForgotDialog = false
                        errorMessage = null
                        infoMessage = context.getString(R.string.auth_reset_sent)
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.SignInPage(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    passwordVisible: Boolean,
    onTogglePasswordVisible: () -> Unit,
    errorMessage: String?,
    infoMessage: String?,
    isSubmittingEmail: Boolean,
    isSigningInGoogle: Boolean,
    isBusy: Boolean,
    onSignIn: () -> Unit,
    onGoToCreateAccount: () -> Unit,
    onForgotPassword: () -> Unit,
    onContinueWithGoogle: () -> Unit,
) {
    val keyboardUp = WindowInsets.isImeVisible
    val passwordFocusRequester = remember { FocusRequester() }

    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState()),
    ) {
        AnimatedVisibility(
            visible = !keyboardUp,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Column {
                Spacer(Modifier.height(44.dp))
                Image(
                    painter = painterResource(id = R.drawable.ic_comet_logo),
                    contentDescription = stringResource(R.string.app_name),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(16.dp)),
                )
            }
        }
        Spacer(Modifier.height(22.dp))
        WelcomeTitle(stringResource(R.string.auth_welcome_back))
        Spacer(Modifier.height(24.dp))
    }

    WelcomePillField(
        value = email,
        onValueChange = onEmailChange,
        placeholder = stringResource(R.string.auth_email_hint),
        enabled = !isBusy,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(
            onNext = { passwordFocusRequester.requestFocus() },
        ),
        textFieldModifier = Modifier.testTag("auth_email_input"),
    )

    Spacer(Modifier.height(14.dp))

    WelcomePillField(
        value = password,
        onValueChange = onPasswordChange,
        placeholder = stringResource(R.string.auth_password_hint),
        enabled = !isBusy,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onSignIn() }),
        trailing = {
            PasswordVisibilityToggle(
                visible = passwordVisible,
                onToggle = onTogglePasswordVisible,
            )
        },
        textFieldModifier = Modifier
            .focusRequester(passwordFocusRequester)
            .testTag("auth_password_input"),
    )

    if (errorMessage != null) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 14.sp,
            color = ErrorCoral,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp)
                .testTag("auth_error_text"),
        )
    } else if (infoMessage != null) {
        Text(
            text = infoMessage,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 14.sp,
            color = Color.White.copy(alpha = 0.85f),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 8.dp),
        )
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = !isBusy,
                    role = Role.Button,
                    onClick = onForgotPassword,
                )
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text = stringResource(R.string.auth_forgot_password),
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.testTag("auth_forgot_password_button"),
            )
        }
    }

    Spacer(Modifier.height(4.dp))

    WelcomePillButton(
        label = stringResource(R.string.auth_sign_in_cta),
        onClick = onSignIn,
        primary = true,
        enabled = email.isNotBlank() && password.isNotEmpty() && !isSigningInGoogle,
        loading = isSubmittingEmail,
        modifier = Modifier.testTag("auth_sign_in_button"),
    )

    Spacer(Modifier.height(12.dp))

    WelcomePillButton(
        label = stringResource(R.string.auth_create_account_cta),
        onClick = onGoToCreateAccount,
        primary = false,
        enabled = !isBusy,
        modifier = Modifier.testTag("auth_create_account_nav_button"),
    )

    Spacer(Modifier.height(8.dp))

    GoogleSignInLinkRow(
        loading = isSigningInGoogle,
        enabled = !isBusy,
        onClick = onContinueWithGoogle,
    )

    Spacer(Modifier.height(10.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.SignUpPage(
    email: String,
    onEmailChange: (String) -> Unit,
    password: String,
    onPasswordChange: (String) -> Unit,
    confirmPassword: String,
    onConfirmPasswordChange: (String) -> Unit,
    passwordVisible: Boolean,
    onTogglePasswordVisible: () -> Unit,
    errorMessage: String?,
    isSubmittingEmail: Boolean,
    isSigningInGoogle: Boolean,
    isBusy: Boolean,
    onBack: () -> Unit,
    onCreateAccount: () -> Unit,
    onContinueWithGoogle: () -> Unit,
) {
    val keyboardUp = WindowInsets.isImeVisible
    val passwordFocusRequester = remember { FocusRequester() }
    val confirmPasswordFocusRequester = remember { FocusRequester() }
    val passwordsMismatch = confirmPassword.isNotEmpty() && confirmPassword != password
    val displayedError = errorMessage ?: if (passwordsMismatch) {
        stringResource(R.string.auth_error_password_mismatch)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(12.dp))
        WelcomeBackButton(
            onClick = onBack,
            modifier = Modifier.testTag("auth_signup_back_button"),
        )
        AnimatedVisibility(
            visible = !keyboardUp,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Spacer(Modifier.height(14.dp))
        }
        Spacer(Modifier.height(8.dp))
        WelcomeTitle(stringResource(R.string.auth_create_account_heading))
        Spacer(Modifier.height(20.dp))
    }

    WelcomePillField(
        value = email,
        onValueChange = onEmailChange,
        placeholder = stringResource(R.string.auth_email_hint),
        enabled = !isBusy,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(
            onNext = { passwordFocusRequester.requestFocus() },
        ),
        textFieldModifier = Modifier.testTag("auth_signup_email_input"),
    )

    Spacer(Modifier.height(12.dp))

    WelcomePillField(
        value = password,
        onValueChange = onPasswordChange,
        placeholder = stringResource(R.string.auth_password_hint),
        enabled = !isBusy,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(
            onNext = { confirmPasswordFocusRequester.requestFocus() },
        ),
        trailing = {
            PasswordVisibilityToggle(
                visible = passwordVisible,
                onToggle = onTogglePasswordVisible,
            )
        },
        textFieldModifier = Modifier
            .focusRequester(passwordFocusRequester)
            .testTag("auth_signup_password_input"),
    )

    Spacer(Modifier.height(12.dp))

    WelcomePillField(
        value = confirmPassword,
        onValueChange = onConfirmPasswordChange,
        placeholder = stringResource(R.string.auth_confirm_password_hint),
        enabled = !isBusy,
        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { onCreateAccount() }),
        textFieldModifier = Modifier
            .focusRequester(confirmPasswordFocusRequester)
            .testTag("auth_signup_confirm_password_input"),
    )

    Text(
        text = displayedError ?: stringResource(R.string.auth_password_min_chars),
        style = MaterialTheme.typography.bodyMedium,
        fontSize = 14.sp,
        color = if (displayedError != null) ErrorCoral else Color.White.copy(alpha = 0.65f),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, top = 8.dp, bottom = 14.dp)
            .testTag("auth_signup_helper_text"),
    )

    WelcomePillButton(
        label = stringResource(R.string.auth_create_account_cta),
        onClick = onCreateAccount,
        primary = true,
        enabled = email.isNotBlank() &&
            password.length >= MIN_PASSWORD_LENGTH &&
            confirmPassword == password &&
            !isSigningInGoogle,
        loading = isSubmittingEmail,
        modifier = Modifier.testTag("auth_signup_submit_button"),
    )

    Spacer(Modifier.height(12.dp))

    WelcomePillButton(
        label = stringResource(R.string.auth_have_account_cta),
        onClick = onBack,
        primary = false,
        enabled = !isBusy,
        modifier = Modifier.testTag("auth_have_account_button"),
    )

    Spacer(Modifier.height(8.dp))

    GoogleSignInLinkRow(
        loading = isSigningInGoogle,
        enabled = !isBusy,
        onClick = onContinueWithGoogle,
    )

    Spacer(Modifier.height(10.dp))
}

@Composable
private fun PasswordVisibilityToggle(
    visible: Boolean,
    onToggle: () -> Unit,
) {
    Box(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onToggle)
            .padding(horizontal = 12.dp)
            .testTag("auth_toggle_password_visibility"),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(if (visible) R.string.auth_hide_password else R.string.auth_show_password),
            style = MaterialTheme.typography.labelLarge,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
        )
    }
}

@Composable
private fun GoogleSignInLinkRow(
    loading: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(CircleShape)
                .clickable(
                    enabled = enabled && !loading,
                    role = Role.Button,
                    onClick = onClick,
                )
                .padding(horizontal = 16.dp)
                .testTag("google_sign_in_button"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_google_g),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(
                    if (loading) R.string.access_signing_in else R.string.access_continue_with_google,
                ),
                style = MaterialTheme.typography.bodyMedium,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = if (enabled) 0.86f else 0.45f),
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun ForgotPasswordDialog(
    email: String,
    onEmailChange: (String) -> Unit,
    isSending: Boolean,
    onDismiss: () -> Unit,
    onSend: () -> Unit,
) {
    val validEmail = remember(email) { Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches() }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF151520),
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = stringResource(R.string.auth_reset_title),
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = stringResource(R.string.auth_reset_body),
                    color = Color.White.copy(alpha = 0.75f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CircleShape)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape),
                ) {
                    WelcomePillField(
                        value = email,
                        onValueChange = onEmailChange,
                        placeholder = stringResource(R.string.auth_email_hint),
                        enabled = !isSending,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { if (validEmail) onSend() }),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onSend,
                enabled = validEmail && !isSending,
            ) {
                Text(
                    text = stringResource(R.string.auth_reset_send),
                    color = if (validEmail && !isSending) Color.White else Color.White.copy(alpha = 0.4f),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !isSending) {
                Text(
                    text = stringResource(R.string.auth_reset_cancel),
                    color = Color.White.copy(alpha = 0.72f),
                )
            }
        },
    )
}

private fun mapFirebaseAuthError(context: Context, error: Exception): String {
    if (error is FirebaseNetworkException) {
        return context.getString(R.string.auth_error_network)
    }
    if (error is FirebaseTooManyRequestsException) {
        return context.getString(R.string.auth_error_too_many)
    }
    val code = (error as? FirebaseAuthException)?.errorCode.orEmpty()
    val rawMessage = error.message.orEmpty()
    return when {
        code == "ERROR_INVALID_CREDENTIAL" ||
            code == "ERROR_WRONG_PASSWORD" ||
            code == "ERROR_USER_NOT_FOUND" ||
            rawMessage.contains("INVALID_LOGIN_CREDENTIALS", ignoreCase = true) ->
            context.getString(R.string.auth_error_wrong_credentials)

        code == "ERROR_INVALID_EMAIL" ->
            context.getString(R.string.auth_error_invalid_email)

        code == "ERROR_EMAIL_ALREADY_IN_USE" ->
            context.getString(R.string.auth_error_email_in_use)

        code == "ERROR_WEAK_PASSWORD" ->
            context.getString(R.string.auth_error_password_short)

        code == "ERROR_TOO_MANY_REQUESTS" ->
            context.getString(R.string.auth_error_too_many)

        code == "ERROR_OPERATION_NOT_ALLOWED" ||
            rawMessage.contains("CONFIGURATION_NOT_FOUND", ignoreCase = true) ||
            rawMessage.contains("OPERATION_NOT_ALLOWED", ignoreCase = true) ->
            context.getString(R.string.auth_error_provider_disabled)

        else -> error.localizedMessage ?: context.getString(R.string.auth_error_wrong_credentials)
    }
}
