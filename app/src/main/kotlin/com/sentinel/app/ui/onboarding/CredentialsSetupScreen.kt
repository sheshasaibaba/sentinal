package com.sentinel.app.ui.onboarding

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sentinel.app.core.data.security.RecoveryKeyGenerator
import com.sentinel.app.ui.theme.FocusColors
import com.sentinel.app.ui.theme.GradientButton
import com.sentinel.app.ui.theme.ShadcnCard
import com.sentinel.app.ui.theme.StatusPill
import com.sentinel.app.util.findActivity

/**
 * Dedicated full-screen Password + Pattern + Copyable Recovery Passcode setup flow.
 * Used both when enabling Strict Lock for the first time and when resetting forgotten credentials.
 */
@Composable
fun CredentialsSetupScreen(
    isRecoveryReset: Boolean = false,
    onCancel: () -> Unit,
    onCompleted: (password: String, pattern: List<Int>, recoveryKey: String) -> Unit,
) {
    // Preserve step across rotation; keep plaintext credentials and recovery key memory-only.
    var step by rememberSaveable { mutableIntStateOf(1) }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var firstPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    var confirmedPattern by remember { mutableStateOf<List<Int>>(emptyList()) }
    val recoveryKey = remember { RecoveryKeyGenerator.generate() }

    val context = LocalContext.current
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }

    BackHandler {
        when (step) {
            3 -> step = 2
            2 -> step = 1
            else -> onCancel()
        }
    }

    Scaffold(containerColor = FocusColors.Canvas) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Spacer(modifier = Modifier.height(6.dp))
            AnimatedContent(
                targetState = step,
                label = "credentials_setup_step",
            ) { current ->
                when (current) {
                    1 -> PasswordSetupPage(
                        password = password,
                        confirmPassword = confirmPassword,
                        onPasswordChange = { password = it },
                        onConfirmPasswordChange = { confirmPassword = it },
                        showSkip = false,
                        onSkip = {},
                        onBack = onCancel,
                        onNext = { step = 2 },
                        backLabel = if (isRecoveryReset) "Cancel Reset" else "Go Back Safely",
                    )
                    2 -> PatternSetupPage(
                        firstPattern = firstPattern,
                        confirmedPattern = confirmedPattern,
                        onFirstPatternDrawn = { firstPattern = it },
                        onConfirmedPattern = { confirmedPattern = it },
                        onResetPattern = {
                            firstPattern = emptyList()
                            confirmedPattern = emptyList()
                        },
                        showSkip = false,
                        onSkip = {},
                        onBack = { step = 1 },
                        onNext = { step = 3 },
                        nextLabel = "Continue to Recovery Passcode",
                        backLabel = "Back to Password",
                    )
                    3 -> RecoveryKeySavePage(
                        recoveryKey = recoveryKey,
                        finishLabel = if (isRecoveryReset) {
                            "I saved it, save new login"
                        } else {
                            "I saved it, continue"
                        },
                        onBack = { step = 2 },
                        onFinish = { onCompleted(password, confirmedPattern, recoveryKey) },
                    )
                }
            }
        }
    }
}

/**
 * Reusable Step displaying the generated 16-character offline Recovery Passcode with a one-tap
 * Copy button and a clear warning about the 24-hour Recovery Lock.
 */
@Composable
fun RecoveryKeySavePage(
    recoveryKey: String,
    finishLabel: String = "I Saved My Recovery Passcode",
    onBack: () -> Unit,
    onFinish: () -> Unit,
) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(
            imageVector = Icons.Default.Key,
            contentDescription = null,
            tint = FocusColors.Amber,
            modifier = Modifier.size(34.dp),
        )

        StatusPill(text = "SHOWN ONLY ONCE", accentColor = FocusColors.Amber)

        Text(
            text = "Save your recovery code",
            style = MaterialTheme.typography.headlineSmall,
            color = FocusColors.TextPrimary,
            fontWeight = FontWeight.Bold,
        )

        Text(
            text = "Copy this 16-character code and keep it in your Notes app, a password manager, or on paper. Sentinel cannot show it again after you leave this screen.",
            style = MaterialTheme.typography.bodySmall,
            color = FocusColors.TextSecondary,
        )

        ShadcnCard(
            modifier = Modifier.fillMaxWidth(),
            borderColor = FocusColors.Amber.copy(alpha = 0.65f),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "RECOVERY PASSCODE",
                    style = MaterialTheme.typography.labelSmall,
                    color = FocusColors.TextMuted,
                    fontWeight = FontWeight.Bold,
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FocusColors.Canvas)
                        .border(1.dp, FocusColors.HairlineBorder, RoundedCornerShape(12.dp))
                        .padding(vertical = 16.dp, horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = recoveryKey,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = FocusColors.TextPrimary,
                        letterSpacing = 1.4.sp,
                        textAlign = TextAlign.Center,
                    )
                }

                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Sentinel Recovery Passcode", recoveryKey))
                        copied = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (copied) FocusColors.Emerald else FocusColors.Indigo,
                    ),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
                        contentDescription = null,
                        tint = if (copied) FocusColors.Emerald else FocusColors.Indigo,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = if (copied) "Copied! Paste it somewhere safe" else "Copy recovery code",
                        color = if (copied) FocusColors.Emerald else FocusColors.Indigo,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // Explicit 24-hour Lock Warning Banner
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(FocusColors.Amber.copy(alpha = 0.12f))
                .border(1.dp, FocusColors.Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = FocusColors.Amber,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(18.dp),
            )
            Text(
                text = "If you lose this code and forget your password or pattern, you will have to wait 24 hours before resetting them.",
                style = MaterialTheme.typography.labelSmall,
                color = FocusColors.TextPrimary,
            )
        }

        Spacer(modifier = Modifier.weight(1f))

        GradientButton(
            onClick = onFinish,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(finishLabel, fontWeight = FontWeight.SemiBold)
        }

        OutlinedButton(
            onClick = onBack,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, FocusColors.HairlineBorder),
        ) {
            Text("Back to Pattern", color = FocusColors.TextSecondary)
        }
    }
}
