package com.example.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

object BiometricAuthHelper {

    enum class SupportState(val messageAr: String) {
        AVAILABLE("المصادقة الحيوية (البصمة / الوجه) متاحة ومهيأة على هذا الجهاز"),
        NOT_ENROLLED("الجهاز يدعم المصادقة الحيوية لكن لم يتم تسجيل بصمة أو وجه في إعدادات النظام"),
        UNAVAILABLE("المصادقة الحيوية غير مدعومة على هذا الجهاز؛ يتوفر بديل كلمة المرور"),
    }

    fun checkSupport(context: Context): SupportState {
        val manager = BiometricManager.from(context)
        return when (
            manager.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK,
            )
        ) {
            BiometricManager.BIOMETRIC_SUCCESS -> SupportState.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> SupportState.NOT_ENROLLED
            else -> SupportState.UNAVAILABLE
        }
    }

    /**
     * Launches official Android BiometricPrompt. Never stores biometric images or templates.
     */
    fun promptAuthenticate(
        activity: FragmentActivity,
        title: String = "التحقق الحيوي — سام نت",
        subtitle: String = "استخدم البصمة أو التعرف على الوجه للمتابعة بأمان",
        negativeButtonText: String = "استخدام كلمة المرور",
        onSuccess: () -> Unit,
        onErrorOrFallback: (String) -> Unit,
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    super.onAuthenticationError(errorCode, errString)
                    onErrorOrFallback(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    super.onAuthenticationFailed()
                    onErrorOrFallback("لم تتطابق البصمة، حاول مجدداً أو استخدم كلمة المرور")
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButtonText(negativeButtonText)
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK,
            )
            .build()
        prompt.authenticate(info)
    }
}
