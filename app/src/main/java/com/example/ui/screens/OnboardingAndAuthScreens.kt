package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.domain.model.AppSettingsConfig
import com.example.security.BiometricAuthHelper
import com.example.ui.components.SamNetLogoImage
import com.example.ui.components.SandboxBanner
import com.example.ui.theme.*

@Composable
fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(listOf(SamObsidian, SamSurfaceDark, SamObsidian)),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SamNetLogoImage(size = 136.dp)
            Text(
                text = "شبكة سام نت اللاسلكية",
                style = MaterialTheme.typography.headlineMedium,
                color = SamTextPrimary,
            )
            CircularProgressIndicator(
                color = SamGold,
                modifier = Modifier.size(32.dp),
                strokeWidth = 3.dp,
            )
        }
    }
}

private data class OnboardingSlide(
    val icon: ImageVector,
    val title: String,
    val body: String,
)

@Composable
fun OnboardingScreen(
    isSandboxMode: Boolean,
    onFinish: () -> Unit,
) {
    val slides = remember {
        listOf(
            OnboardingSlide(
                Icons.Filled.Wifi,
                "تصفح الشبكات المفعّلة بوضوح",
                "اعثر على الشبكات المتاحة في منطقتك واستعرض فئات الكروت وأسعارها وتوفر المخزون الفعلي قبل الشراء.",
            ),
            OnboardingSlide(
                Icons.Filled.VerifiedUser,
                "شراء آمن وحجز فوري للكروت",
                "يُحجز الكرت ذرياً عند تأكيد الطلب ولا يُسلّم إلا بعد تحقق الدفع من الخادم لمنع أي تكرار أو خطأ.",
            ),
            OnboardingSlide(
                Icons.Filled.Lock,
                "كروتك محفوظة ومشفّرة دون إنترنت",
                "بعد تسليم الكرت يُحفظ في خزنة محلية مشفّرة بمفتاح الجهاز لعرضه ونسخه حتى عند انقطاع الاتصال.",
            ),
        )
    }
    var page by remember { mutableIntStateOf(0) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SamNetLogoImage(size = 48.dp)
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("onboarding_skip_button"),
                ) {
                    Text("تخطي")
                }
            }

            Column(
                modifier = Modifier.widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (isSandboxMode) SandboxBanner()
                Box(
                    modifier = Modifier
                        .size(104.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(SamBlueContainer, SamElevatedDark)),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = slides[page].icon,
                        contentDescription = null,
                        tint = SamGold,
                        modifier = Modifier.size(52.dp),
                    )
                }
                Text(
                    text = slides[page].title,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = slides[page].body,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    slides.indices.forEach { idx ->
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(if (idx == page) 26.dp else 8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (idx == page) SamSkyBlue else MaterialTheme.colorScheme.outline,
                                ),
                        )
                    }
                }
            }

            Button(
                onClick = {
                    if (page < slides.lastIndex) page++ else onFinish()
                },
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("onboarding_next_button"),
            ) {
                Text(if (page < slides.lastIndex) "التالي" else "ابدأ الآن")
            }
        }
    }
}

private enum class AuthTab(val label: String) {
    LOGIN("تسجيل الدخول"),
    REGISTER("حساب جديد"),
    RECOVER("استعادة الحساب"),
}

@Composable
fun CustomerAuthScreen(
    isSandboxMode: Boolean,
    isBusy: Boolean,
    settings: AppSettingsConfig,
    biometricOptedIn: Boolean,
    onSignIn: (String, String) -> Unit,
    onQuickDemoCustomer: () -> Unit,
    onRegister: (String, String, String) -> Unit,
    onRecover: (String) -> Unit,
    onBiometricSuccess: () -> Unit,
    onBiometricMessage: (String, Boolean) -> Unit,
    onSecretLogoTap: () -> Unit,
) {
    val context = LocalContext.current
    val biometricSupport = remember { BiometricAuthHelper.checkSupport(context) }

    var activeTab by remember { mutableStateOf(AuthTab.LOGIN) }
    var fullName by remember { mutableStateOf("") }
    var contact by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Hidden 5-tap entry opens Admin Authentication ONLY (no auto-grant!)
                SamNetLogoImage(size = 96.dp, onSecretTap = onSecretLogoTap)
                Text(
                    text = "بوابة عملاء سام نت",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                if (isSandboxMode) {
                    SandboxBanner()
                } else {
                    SandboxBanner(
                        text = "بيئة Staging: المصادقة متصلة بـ Supabase عبر مفتاح sb_publishable_ والدفع في وضع المحاكاة الاختباري.",
                    )
                }

                TabRow(selectedTabIndex = activeTab.ordinal) {
                    AuthTab.entries.forEach { tab ->
                        Tab(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            text = { Text(tab.label, style = MaterialTheme.typography.labelLarge) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        )
                    }
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (activeTab == AuthTab.REGISTER) {
                            OutlinedTextField(
                                value = fullName,
                                onValueChange = { fullName = it },
                                label = { Text("الاسم الكامل") },
                                leadingIcon = { Icon(Icons.Filled.Person, null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("auth_name_input"),
                            )
                        }

                        OutlinedTextField(
                            value = contact,
                            onValueChange = { contact = it },
                            label = { Text("رقم الهاتف أو البريد الإلكتروني") },
                            leadingIcon = { Icon(Icons.Filled.AlternateEmail, null) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("auth_contact_input"),
                        )

                        if (activeTab != AuthTab.RECOVER) {
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("كلمة المرور") },
                                leadingIcon = { Icon(Icons.Filled.Lock, null) },
                                trailingIcon = {
                                    IconButton(onClick = { showPassword = !showPassword }) {
                                        Icon(
                                            if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                            contentDescription = if (showPassword) "إخفاء كلمة المرور" else "إظهار كلمة المرور",
                                        )
                                    }
                                },
                                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("auth_password_input"),
                            )
                        }

                        Button(
                            onClick = {
                                when (activeTab) {
                                    AuthTab.LOGIN -> onSignIn(contact, password)
                                    AuthTab.REGISTER -> onRegister(fullName, contact, password)
                                    AuthTab.RECOVER -> onRecover(contact)
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("auth_submit_button"),
                        ) {
                            if (isBusy) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            } else {
                                Text(
                                    when (activeTab) {
                                        AuthTab.LOGIN -> "تسجيل الدخول"
                                        AuthTab.REGISTER -> "إنشاء حساب عميل"
                                        AuthTab.RECOVER -> "إرسال رابط / تعليمات الاستعادة"
                                    },
                                )
                            }
                        }

                        if (activeTab == AuthTab.LOGIN && biometricOptedIn &&
                            biometricSupport == BiometricAuthHelper.SupportState.AVAILABLE
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val activity = context as? FragmentActivity
                                    if (activity != null) {
                                        BiometricAuthHelper.promptAuthenticate(
                                            activity = activity,
                                            onSuccess = onBiometricSuccess,
                                            onErrorOrFallback = { msg -> onBiometricMessage(msg, true) },
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("auth_biometric_button"),
                            ) {
                                Icon(Icons.Filled.Fingerprint, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("الدخول بالبصمة / الوجه")
                            }
                        }
                    }
                }

                if (isSandboxMode) {
                    OutlinedButton(
                        onClick = onQuickDemoCustomer,
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("auth_demo_customer_button"),
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = SamGold)
                        Spacer(Modifier.width(6.dp))
                        Text("دخول سريع بحساب عميل تجريبي (Sandbox)")
                    }
                }

                // Google Play Store download link (only active once official URL is configured by Owner)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تطبيق سام نت على Google Play", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (settings.playStoreUrl.isBlank()) {
                                    "غير مفعّل بعد — بانتظار اعتماد رابط المتجر الرسمي من المالك"
                                } else {
                                    "متاح للتنزيل والتحديث الرسمي"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (settings.playStoreUrl.isNotBlank()) {
                            FilledTonalButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(settings.playStoreUrl)),
                                        )
                                    }
                                },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            ) {
                                Text("فتح المتجر")
                            }
                        }
                    }
                }
            }
        }
    }
}
