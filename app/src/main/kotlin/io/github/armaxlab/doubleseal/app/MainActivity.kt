package io.github.armaxlab.doubleseal.app

import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager.Authenticators
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.fragment.app.FragmentActivity

class MainActivity : FragmentActivity() {
    private val wallet: WalletViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        // Another app must not be able to cover the approval and collect the tap.
        window.decorView.filterTouchesWhenObscured = true

        val unlock = BiometricPrompt(
            this,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = wallet.answer(true)

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = wallet.answer(false)
            },
        )
        setContent {
            val question = wallet.state.question
            LaunchedEffect(question) { if (question == Question.Unlock) unlock.authenticate(unlockPrompt()) }
            DoubleSealTheme { WalletApp(wallet) }
        }
    }

    private fun unlockPrompt(): BiometricPrompt.PromptInfo {
        // Before Android 11 the combination with strong biometrics is not supported.
        val biometric =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Authenticators.BIOMETRIC_STRONG else Authenticators.BIOMETRIC_WEAK
        return BiometricPrompt.PromptInfo.Builder()
            .setTitle(getString(R.string.unlock_title))
            .setSubtitle(getString(R.string.unlock_subtitle))
            .setAllowedAuthenticators(biometric or Authenticators.DEVICE_CREDENTIAL)
            .build()
    }
}
