package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.repository.SamNetRepository
import com.example.domain.model.*
import com.example.ui.components.KpiTile
import com.example.ui.components.SamNetLogoImage
import com.example.ui.components.SandboxBanner
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminAuthScreen(
    isSandboxMode: Boolean,
    ownerPasscodeClaimed: Boolean,
    isBusy: Boolean,
    onClaimOwnerPasscode: (String) -> Unit,
    onSignInAdmin: (String, String) -> Unit,
    onBack: () -> Unit,
) {
    var identifier by remember { mutableStateOf(if (isSandboxMode) "owner@samnet.local" else "") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مصادقة لوحة الإدارة") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                SamNetLogoImage(size = 80.dp)
                if (isSandboxMode) {
                    SandboxBanner(text = "بيئة تجريبية: لا توجد كلمات مرور افتراضية ثابتة. التحقق من الدور يتم خادمياً.")
                } else {
                    SandboxBanner(text = "بيئة Staging: دخول الإدارة يتطلب حساباً معتمداً في Supabase Auth وجدول staff_assignments.")
                }

                if (isSandboxMode && !ownerPasscodeClaimed) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, SamGold.copy(alpha = 0.6f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("إعداد كلمة مرور المالك لأول مرة", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "أدخل كلمة مرور قوية لحساب المالك (owner@samnet.local) في البيئة التجريبية. لن تُخزن كنص صريح.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it; localError = null },
                                label = { Text("كلمة مرور المالك (8+ أحرف)") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("admin_claim_pwd_input"),
                            )
                            OutlinedTextField(
                                value = confirmPassword,
                                onValueChange = { confirmPassword = it; localError = null },
                                label = { Text("تأكيد كلمة المرور") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("admin_claim_confirm_input"),
                            )
                            localError?.let {
                                Text(it, color = StatusError, style = MaterialTheme.typography.bodySmall)
                            }
                            Button(
                                onClick = {
                                    if (password.length < 8) {
                                        localError = "كلمة المرور يجب أن لا تقل عن 8 أحرف."
                                    } else if (password != confirmPassword) {
                                        localError = "كلمتا المرور غير متطابقتين."
                                    } else {
                                        onClaimOwnerPasscode(password)
                                    }
                                },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("admin_claim_submit_button"),
                            ) {
                                Text("حفظ كلمة مرور المالك والدخول")
                            }
                        }
                    }
                } else {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("دخول المالك أو الموظف المخوّل", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "توكنات وحسابات العملاء مرفوضة تلقائياً من جميع مسارات الإدارة.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            OutlinedTextField(
                                value = identifier,
                                onValueChange = { identifier = it },
                                label = { Text("البريد أو هاتف الموظف / المالك") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("admin_login_id_input"),
                            )
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("كلمة المرور") },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth().testTag("admin_login_pwd_input"),
                            )
                            Button(
                                onClick = { onSignInAdmin(identifier, password) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(50.dp).testTag("admin_login_submit_button"),
                            ) {
                                Text("تسجيل الدخول الإداري")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminDashboardContent(
    repository: SamNetRepository,
    user: UserProfile,
    networks: List<NetworkItem>,
    orders: List<Order>,
    inventory: List<InventoryCard>,
    customers: List<UserProfile>,
    settings: AppSettingsConfig,
    lastSyncMillis: Long,
    staleNotice: String?,
    onManualRefresh: () -> Unit,
) {
    var selectedPeriod by remember { mutableStateOf(ReportPeriod.MONTHLY) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.US) }
    val now = System.currentTimeMillis()
    val dayMs = 86_400_000L
    val cutoff = when (selectedPeriod) {
        ReportPeriod.DAILY -> now - dayMs
        ReportPeriod.WEEKLY -> now - 7 * dayMs
        ReportPeriod.MONTHLY -> now - 30 * dayMs
        ReportPeriod.YEARLY -> now - 365 * dayMs
        ReportPeriod.CUSTOM -> now - 30 * dayMs
    }

    val scopedNetId = user.scopedNetworkId
    val periodOrders = remember(orders, selectedPeriod, scopedNetId) {
        orders.filter { it.createdAtMillis >= cutoff && (scopedNetId == null || it.networkId == scopedNetId) }
    }
    val scopedCards = remember(inventory, scopedNetId) {
        inventory.filter { scopedNetId == null || it.networkId == scopedNetId }
    }
    val scopedNetworks = remember(networks, scopedNetId) {
        networks.filter { (scopedNetId == null || it.id == scopedNetId) && it.status == EntityStatus.ACTIVE }
    }

    val completedRevenue = periodOrders.filter { it.status == OrderStatus.COMPLETED }.sumOf { it.totalAmount }
    val completedCount = periodOrders.count { it.status == OrderStatus.COMPLETED }
    val pendingCount = periodOrders.count { it.status == OrderStatus.PENDING_PAYMENT }
    val failedCount = periodOrders.count { it.status == OrderStatus.PAYMENT_FAILED || it.status == OrderStatus.CANCELLED }

    val availableCount = scopedCards.count { it.status == CardStatus.AVAILABLE }
    val reservedCount = scopedCards.count { it.status == CardStatus.RESERVED }
    val soldCount = scopedCards.count { it.status == CardStatus.SOLD }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (repository.isSandboxMode) SandboxBanner()

        staleNotice?.let {
            Surface(color = StatusErrorContainer, shape = RoundedCornerShape(10.dp)) {
                Text(it, color = StatusError, modifier = Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("لوحة المتابعة الحية", style = MaterialTheme.typography.titleLarge)
                Text(
                    "آخر تحديث: ${fmt.format(Date(lastSyncMillis))} | الفترة: ${selectedPeriod.arabicLabel}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(
                onClick = onManualRefresh,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("admin_refresh_button"),
            ) {
                Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("تحديث")
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(ReportPeriod.DAILY, ReportPeriod.WEEKLY, ReportPeriod.MONTHLY, ReportPeriod.YEARLY).forEach { p ->
                FilterChip(
                    selected = selectedPeriod == p,
                    onClick = { selectedPeriod = p },
                    label = { Text(p.arabicLabel) },
                )
            }
        }

        // KPIs Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiTile(
                title = "المبيعات المعتمدة",
                value = "${"%.0f".format(Locale.US, completedRevenue)} ${settings.currencyCode}",
                subtitle = "من $completedCount طلب مكتمل",
                icon = Icons.Filled.Payments,
                accent = SamGold,
                modifier = Modifier.weight(1f),
            )
            KpiTile(
                title = "إجمالي الطلبات",
                value = "${periodOrders.size}",
                subtitle = "معلق: $pendingCount | فشل/ملغى: $failedCount",
                icon = Icons.Filled.Receipt,
                accent = SamSkyBlue,
                modifier = Modifier.weight(1f),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiTile(
                title = "المخزون المتاح",
                value = "$availableCount",
                subtitle = "محجوز: $reservedCount | مباع: $soldCount",
                icon = Icons.Filled.Inventory,
                accent = StatusSuccess,
                modifier = Modifier.weight(1f),
            )
            KpiTile(
                title = "الشبكات والعملاء",
                value = "${scopedNetworks.size} شبكة",
                subtitle = "${customers.count { it.role == UserRole.CUSTOMER }} عميل مسجل",
                icon = Icons.Filled.Hub,
                accent = StatusInfo,
                modifier = Modifier.weight(1f),
            )
        }

        // Visual Stock & Order Distribution Bar
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("توزيع المخزون وحالات الطلب (${selectedPeriod.arabicLabel})", style = MaterialTheme.typography.titleSmall)
                Text(
                    "طريقة الحساب: تُحتسب الإيرادات من الطلبات المكتملة فقط داخل الفترة الزمنية المحددة، وبأسعار الطلب المحفوظة وقت الشراء.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val totalCards = (availableCount + reservedCount + soldCount).coerceAtLeast(1)
                StockRatioBar("متاح ($availableCount)", availableCount.toFloat() / totalCards, StatusSuccess)
                StockRatioBar("محجوز ($reservedCount)", reservedCount.toFloat() / totalCards, StatusWarning)
                StockRatioBar("مباع ($soldCount)", soldCount.toFloat() / totalCards, SamSkyBlue)
            }
        }
    }
}

@Composable
private fun StockRatioBar(label: String, ratio: Float, color: androidx.compose.ui.graphics.Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(ratio.coerceIn(0f, 1f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(5.dp))
                    .background(color),
            )
        }
    }
}
