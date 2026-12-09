package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.domain.model.*
import com.example.security.BiometricAuthHelper
import com.example.ui.components.EmptyStatePanel
import com.example.ui.components.OrderStatusChip
import com.example.ui.components.SamConfirmationDialog
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun CustomerOrdersScreen(
    orders: List<Order>,
    onCopyCard: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<OrderStatus?>(null) }
    var selectedOrder by remember { mutableStateOf<Order?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US) }

    val filtered = remember(orders, query, statusFilter) {
        orders.filter { ord ->
            (statusFilter == null || ord.status == statusFilter) &&
                (query.isBlank() ||
                    ord.orderNumber.contains(query, true) ||
                    ord.networkName.contains(query, true) ||
                    ord.packageName.contains(query, true))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("طلباتي ومشترياتي", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث برقم الطلب أو الشبكة أو الفئة...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("orders_search_input"),
        )
        Spacer(Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = statusFilter == null,
                onClick = { statusFilter = null },
                label = { Text("الكل") },
            )
            listOf(OrderStatus.COMPLETED, OrderStatus.PENDING_PAYMENT, OrderStatus.PAYMENT_FAILED).forEach { st ->
                FilterChip(
                    selected = statusFilter == st,
                    onClick = { statusFilter = if (statusFilter == st) null else st },
                    label = { Text(st.arabicLabel) },
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.AutoMirrored.Filled.ReceiptLong,
                title = "لا توجد طلبات",
                subtitle = "ستظهر جميع طلباتك هنا مع سجل الحالة الكامل.",
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(filtered, key = { it.id }) { order ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedOrder = order }
                            .testTag("order_row_${order.orderNumber}"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(order.orderNumber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                OrderStatusChip(order.status)
                            }
                            Text("${order.networkName} — ${order.packageName}", style = MaterialTheme.typography.bodyMedium)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(fmt.format(Date(order.createdAtMillis)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "${"%.2f".format(Locale.US, order.totalAmount)} ${order.currency}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = SamGold,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedOrder?.let { ord ->
        AlertDialog(
            onDismissRequest = { selectedOrder = null },
            title = { Text("تفاصيل الطلب ${ord.orderNumber}") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OrderStatusChip(ord.status)
                    Text("الشبكة: ${ord.networkName}")
                    Text("الفئة: ${ord.packageName} × ${ord.quantity}")
                    Text("الإجمالي: ${"%.2f".format(Locale.US, ord.totalAmount)} ${ord.currency}")
                    Text("المرجع: ${ord.paymentReference}", style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider()
                    Text("سجل الحالة:", style = MaterialTheme.typography.titleSmall)
                    ord.history.forEach { ev ->
                        Text("• ${ev.status.arabicLabel}: ${ev.note}", style = MaterialTheme.typography.bodySmall)
                    }
                    if (ord.status == OrderStatus.COMPLETED && ord.deliveredCards.isNotEmpty()) {
                        HorizontalDivider()
                        Text("الكروت المسلّمة:", style = MaterialTheme.typography.titleSmall)
                        ord.deliveredCards.forEach { card ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(card.cardNumber, style = MaterialTheme.typography.titleSmall, color = SamGold)
                                TextButton(onClick = { onCopyCard(card.cardNumber) }) {
                                    Text("نسخ")
                                }
                            }
                        }
                    } else {
                        Text(
                            "لا تُعرض أرقام الكروت إلا بعد اكتمال الدفع والتحقق الخادمي.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedOrder = null }) { Text("إغلاق") }
            },
        )
    }
}

@Composable
fun CustomerCardsScreen(
    offlineCards: List<DeliveredCard>,
    biometricOptedIn: Boolean,
    onCopyCard: (String) -> Unit,
    onBiometricError: (String) -> Unit,
) {
    val context = LocalContext.current
    val revealedCardIds = remember { mutableStateMapOf<String, Boolean>() }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        Text("كروتي المحفوظة دون إنترنت", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))

        Surface(
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, SamSkyBlue.copy(alpha = 0.5f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Filled.EnhancedEncryption, null, tint = SamGold, modifier = Modifier.size(20.dp))
                Text(
                    stringResource(id = R.string.offline_vault_notice),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        if (offlineCards.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Filled.CreditCardOff,
                title = "لا توجد كروت محفوظة بعد",
                subtitle = "بعد إتمام شراء أي كرت سيُحفظ هنا مشفّراً لعرضه دون اتصال بالإنترنت.",
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(offlineCards, key = { "${it.orderNumber}:${it.cardId}" }) { card ->
                    val uniqueKey = "${card.orderNumber}:${card.cardId}"
                    val isRevealed = revealedCardIds[uniqueKey] == true
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(card.networkName, style = MaterialTheme.typography.titleSmall, color = SamSkyBlue)
                                Text(card.orderNumber, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Text(card.packageName, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = if (isRevealed) card.cardNumber else card.maskedNumber(),
                                style = MaterialTheme.typography.headlineSmall,
                                color = SamGold,
                                fontWeight = FontWeight.Bold,
                            )
                            if (isRevealed && card.cardPin.isNotBlank()) {
                                Text("الرمز السري: ${card.cardPin}", style = MaterialTheme.typography.bodySmall)
                            }
                            Text(
                                "تاريخ الشراء: ${fmt.format(Date(card.purchasedAtMillis))}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        if (isRevealed) {
                                            revealedCardIds[uniqueKey] = false
                                        } else if (biometricOptedIn &&
                                            BiometricAuthHelper.checkSupport(context) == BiometricAuthHelper.SupportState.AVAILABLE
                                        ) {
                                            val act = context as? FragmentActivity
                                            if (act != null) {
                                                BiometricAuthHelper.promptAuthenticate(
                                                    activity = act,
                                                    subtitle = "تحقق بالبصمة لإظهار رقم الكرت",
                                                    onSuccess = { revealedCardIds[uniqueKey] = true },
                                                    onErrorOrFallback = onBiometricError,
                                                )
                                            }
                                        } else {
                                            revealedCardIds[uniqueKey] = true
                                        }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("reveal_card_${card.cardId}"),
                                ) {
                                    Icon(
                                        if (isRevealed) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (isRevealed) "إخفاء" else "إظهار الرقم")
                                }
                                Button(
                                    onClick = { onCopyCard(card.cardNumber) },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("copy_card_${card.cardId}"),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("نسخ الرقم")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CustomerSettingsScreen(
    user: UserProfile?,
    notifications: List<AppNotification>,
    settings: AppSettingsConfig,
    darkTheme: Boolean,
    biometricOptedIn: Boolean,
    onToggleTheme: () -> Unit,
    onSetBiometric: (Boolean) -> Unit,
    onMarkNotificationRead: (String) -> Unit,
    onChangePassword: (String, String) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
    onMessage: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val bioSupport = remember { BiometricAuthHelper.checkSupport(context) }
    var showChangePwd by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var policyDialog by remember { mutableStateOf<Pair<String, String>?>(null) }

    var notifPermGranted by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            } else {
                true
            },
        )
    }
    val notifLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        notifPermGranted = granted
        onMessage(
            if (granted) "تم منح إذن الإشعارات بنجاح" else "تم رفض إذن الإشعارات؛ ستبقى متاحة داخل المركز هنا",
            !granted,
        )
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 14.dp),
    ) {
        item {
            Text("الإشعارات والمساعدة والإعدادات", style = MaterialTheme.typography.headlineSmall)
        }

        // In-App Notifications Center
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("مركز الإشعارات (بدون بيانات حساسة)", style = MaterialTheme.typography.titleMedium)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermGranted) {
                            TextButton(onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) {
                                Text("تفعيل تنبيهات الهاتف")
                            }
                        }
                    }
                    if (notifications.isEmpty()) {
                        Text("لا توجد إشعارات حالياً.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        notifications.take(5).forEach { notif ->
                            Surface(
                                color = if (notif.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().clickable { onMarkNotificationRead(notif.id) },
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(notif.title, style = MaterialTheme.typography.labelLarge)
                                    Text(notif.body, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Security & Biometric
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("الأمان والمظهر", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("المظهر الداكن", style = MaterialTheme.typography.bodyLarge)
                            Text("تبديل بين النمط الداكن والنهاري", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = darkTheme, onCheckedChange = { onToggleTheme() })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("القفل الحيوي (البصمة / الوجه)", style = MaterialTheme.typography.bodyLarge)
                            Text(bioSupport.messageAr, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = biometricOptedIn,
                            enabled = bioSupport == BiometricAuthHelper.SupportState.AVAILABLE,
                            onCheckedChange = { enabled ->
                                if (enabled) {
                                    val act = context as? FragmentActivity
                                    if (act != null) {
                                        BiometricAuthHelper.promptAuthenticate(
                                            activity = act,
                                            subtitle = "أكّد هويتك لتفعيل القفل الحيوي",
                                            onSuccess = { onSetBiometric(true) },
                                            onErrorOrFallback = { msg -> onMessage(msg, true) },
                                        )
                                    }
                                } else {
                                    onSetBiometric(false)
                                }
                            },
                        )
                    }
                    OutlinedButton(
                        onClick = { showChangePwd = true },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) {
                        Text("تغيير كلمة المرور")
                    }
                }
            }
        }

        // Support, FAQ, Policies
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("الدعم والأسئلة الشائعة والسياسات", style = MaterialTheme.typography.titleMedium)
                    if (settings.supportPhone.isBlank() && settings.supportWhatsapp.isBlank() && settings.supportEmail.isBlank()) {
                        Text(
                            "قنوات الدعم الرسمية لم يُدخلها مالك الشبكة بعد من إعدادات الإدارة.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        if (settings.supportPhone.isNotBlank()) Text("هاتف الدعم: ${settings.supportPhone}")
                        if (settings.supportWhatsapp.isNotBlank()) Text("واتساب الدعم: ${settings.supportWhatsapp}")
                        if (settings.supportEmail.isNotBlank()) Text("البريد: ${settings.supportEmail}")
                    }
                    Text("• س: لماذا لا يظهر رقم الكرت في الإشعارات؟ لحماية خصوصيتك، لا تُرسل أرقام الكروت أبداً في الإشعارات.", style = MaterialTheme.typography.bodySmall)
                    Text("• س: ماذا لو فشل الدفع؟ تعود الكروت المحجوزة فوراً للمخزون ولا يُخصم شيء دون تأكيد خادمي.", style = MaterialTheme.typography.bodySmall)

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(onClick = { policyDialog = "الشروط والأحكام" to settings.termsText }) { Text("الشروط") }
                        TextButton(onClick = { policyDialog = "سياسة الخصوصية" to settings.privacyText }) { Text("الخصوصية") }
                        TextButton(onClick = { policyDialog = "سياسة الاسترجاع" to settings.refundPolicyText }) { Text("الاسترجاع") }
                    }
                }
            }
        }

        // Session & Account Deletion
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onSignOut,
                    modifier = Modifier.weight(1f).height(48.dp).testTag("settings_logout_button"),
                ) {
                    Text("تسجيل الخروج")
                }
                OutlinedButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.weight(1f).height(48.dp).testTag("settings_delete_account_button"),
                ) {
                    Text("حذف الحساب", color = StatusError)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "المستخدم الحالي: ${user?.fullName.orEmpty()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showChangePwd) {
        var cur by remember { mutableStateOf("") }
        var next by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showChangePwd = false },
            title = { Text("تغيير كلمة المرور") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = cur,
                        onValueChange = { cur = it },
                        label = { Text("كلمة المرور الحالية") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    OutlinedTextField(
                        value = next,
                        onValueChange = { next = it },
                        label = { Text("كلمة المرور الجديدة (8+ أحرف)") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onChangePassword(cur, next)
                    showChangePwd = false
                }) { Text("حفظ") }
            },
            dismissButton = {
                TextButton(onClick = { showChangePwd = false }) { Text("إلغاء") }
            },
        )
    }

    if (showDeleteConfirm) {
        SamConfirmationDialog(
            title = "تأكيد طلب حذف الحساب",
            message = "سيتم تسجيل طلب حذف حسابك ومسح الكروت المحفوظة من خزنة هذا الجهاز وتسجيل خروجك. هل تريد المتابعة؟",
            confirmLabel = "تأكيد الحذف",
            isDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                onDeleteAccount()
            },
            onDismiss = { showDeleteConfirm = false },
        )
    }

    policyDialog?.let { (title, body) ->
        AlertDialog(
            onDismissRequest = { policyDialog = null },
            title = { Text(title) },
            text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { policyDialog = null }) { Text("إغلاق") } },
        )
    }
}
