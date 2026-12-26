package com.example.ui.parent

import android.content.Context
import android.util.Log
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.data.local.LocalPolicyState
import com.example.data.local.PinSecurity
import com.example.ui.auth.findActivity
import com.example.ui.theme.MonoFontFamily

fun canUseBiometrics(context: Context): Boolean {
    val bm = BiometricManager.from(context)
    val res = bm.canAuthenticate(
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK
    )
    return res == BiometricManager.BIOMETRIC_SUCCESS
}

fun launchBiometricPrompt(
    context: Context,
    onSuccess: () -> Unit,
    onError: (String) -> Unit
) {
    val activity = context.findActivity() as? FragmentActivity
    if (activity == null) {
        onError("Biometric prompt requires a FragmentActivity.")
        return
    }
    val executor = ContextCompat.getMainExecutor(activity)
    val prompt = BiometricPrompt(
        activity,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                    errorCode != BiometricPrompt.ERROR_USER_CANCELED
                ) {
                    Log.w("Biometric", "Auth error ($errorCode): $errString")
                    onError(errString.toString())
                }
            }
        }
    )
    val info = BiometricPrompt.PromptInfo.Builder()
        .setTitle("Unlock Parent Dashboard")
        .setSubtitle("Verify your identity to manage SafeNest controls")
        .setNegativeButtonText("Use 4-Digit PIN")
        .build()
    prompt.authenticate(info)
}

enum class PinGateMode {
    UNLOCK_PARENT,
    SWITCH_TO_CHILD
}

@Composable
fun PinGateScreen(
    policy: LocalPolicyState,
    onPinCreated: (String) -> Unit,
    onUnlocked: () -> Unit,
    onSwitchToChildAgent: () -> Unit,
    mode: PinGateMode = PinGateMode.UNLOCK_PARENT,
    onCancel: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isCreatingPin = !policy.hasPinConfigured
    val isSwitchingToChild = mode == PinGateMode.SWITCH_TO_CHILD && !isCreatingPin
    var enteredPin by remember { mutableStateOf("") }
    var firstPinCandidate by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    val biometricsAvailable = remember(context) { canUseBiometrics(context) }

    LaunchedEffect(policy.hasPinConfigured, policy.biometricEnabled, biometricsAvailable, mode) {
        if (mode == PinGateMode.UNLOCK_PARENT && policy.hasPinConfigured && policy.biometricEnabled && biometricsAvailable) {
            launchBiometricPrompt(
                context = context,
                onSuccess = onUnlocked,
                onError = { errorMsg = it }
            )
        }
    }

    fun handleDigit(digit: String) {
        errorMsg = null
        if (enteredPin.length >= 4) return
        enteredPin += digit
        if (enteredPin.length == 4) {
            if (isCreatingPin) {
                val first = firstPinCandidate
                if (first == null) {
                    firstPinCandidate = enteredPin
                    enteredPin = ""
                } else if (first == enteredPin) {
                    val finalPin = enteredPin
                    enteredPin = ""
                    firstPinCandidate = null
                    onPinCreated(finalPin)
                    onUnlocked()
                } else {
                    errorMsg = "PINs did not match. Start again."
                    enteredPin = ""
                    firstPinCandidate = null
                }
            } else {
                if (PinSecurity.verifyPin(enteredPin, policy.pinHash)) {
                    enteredPin = ""
                    onUnlocked()
                } else {
                    errorMsg = "Incorrect 4-digit Parent PIN."
                    enteredPin = ""
                }
            }
        }
    }

    Scaffold { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = CircleShape,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isSwitchingToChild) Icons.Default.Shield else Icons.Default.Lock,
                            contentDescription = if (isSwitchingToChild) "Switch to Child Agent View" else "Parent PIN Lock",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                Text(
                    text = when {
                        isCreatingPin && firstPinCandidate == null -> "Create Parent PIN"
                        isCreatingPin -> "Confirm Parent PIN"
                        isSwitchingToChild -> "Switch to Child Agent View"
                        else -> stringResource(R.string.parent_pin_title)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = when {
                        isCreatingPin && firstPinCandidate == null -> "Choose a 4-digit PIN to protect controls and unlock blocked apps."
                        isCreatingPin -> "Re-enter your 4-digit PIN to confirm."
                        isSwitchingToChild -> "Enter your 4-digit Parent PIN to lock controls and activate Child Agent mode."
                        else -> "Enter your 4-digit PIN to open the Parent Dashboard."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(24.dp))

                // 4 PIN Dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.testTag("pin_dots_row")
                ) {
                    repeat(4) { index ->
                        val filled = index < enteredPin.length
                        Surface(
                            shape = CircleShape,
                            color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.size(18.dp)
                        ) {}
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = errorMsg ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.height(20.dp)
                )

                Spacer(Modifier.height(16.dp))

                // Numeric Keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("CLR", "0", "DEL")
                )
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    rows.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { key ->
                                when (key) {
                                    "CLR" -> FilledTonalButton(
                                        onClick = {
                                            enteredPin = ""
                                            errorMsg = null
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier
                                            .size(width = 84.dp, height = 60.dp)
                                            .testTag("pin_key_clear")
                                    ) {
                                        Text("CLR", style = MaterialTheme.typography.labelLarge)
                                    }
                                    "DEL" -> FilledTonalButton(
                                        onClick = {
                                            if (enteredPin.isNotEmpty()) {
                                                enteredPin = enteredPin.dropLast(1)
                                            }
                                        },
                                        shape = RoundedCornerShape(18.dp),
                                        modifier = Modifier
                                            .size(width = 84.dp, height = 60.dp)
                                            .testTag("pin_key_delete")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Backspace,
                                            contentDescription = "Delete digit",
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    else -> Button(
                                        onClick = { handleDigit(key) },
                                        shape = RoundedCornerShape(18.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.surface,
                                            contentColor = MaterialTheme.colorScheme.onSurface
                                        ),
                                        elevation = ButtonDefaults.buttonElevation(defaultElevation = 1.dp),
                                        modifier = Modifier
                                            .size(width = 84.dp, height = 60.dp)
                                            .testTag("pin_key_$key")
                                    ) {
                                        Text(
                                            text = key,
                                            fontFamily = MonoFontFamily,
                                            style = MaterialTheme.typography.headlineMedium,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(22.dp))

                if (!isCreatingPin && biometricsAvailable && policy.biometricEnabled) {
                    FilledTonalButton(
                        onClick = {
                            launchBiometricPrompt(
                                context = context,
                                onSuccess = onUnlocked,
                                onError = { errorMsg = it }
                            )
                        },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("biometric_unlock_button")
                    ) {
                        Icon(Icons.Default.Fingerprint, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.unlock_with_biometric))
                    }
                    Spacer(Modifier.height(10.dp))
                }

                if (!isCreatingPin) {
                    if (isSwitchingToChild && onCancel != null) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("cancel_switch_child_button")
                        ) {
                            Text("Back to Parent Dashboard")
                        }
                    } else {
                        OutlinedButton(
                            onClick = onSwitchToChildAgent,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("child_agent_mode_button")
                        ) {
                            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Child Protection Status")
                        }
                    }
                }
            }
        }
    }
}
