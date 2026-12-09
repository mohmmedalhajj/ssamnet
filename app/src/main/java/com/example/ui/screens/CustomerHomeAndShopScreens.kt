package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.repository.SamNetRepository
import com.example.domain.model.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomerHomeScreen(
    isSandboxMode: Boolean,
    user: UserProfile?,
    networks: List<NetworkItem>,
    packages: List<CardPackage>,
    inventory: List<InventoryCard>,
    unreadNotificationsCount: Int,
    staleNotice: String? = null,
    onRefreshCatalog: () -> Unit = {},
    onOpenNetwork: (String) -> Unit,
    onOpenNotifications: () -> Unit,
    onSecretLogoTap: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var sortByStock by remember { mutableStateOf(false) }

    val activeNetworks = remember(networks, searchQuery, sortByStock, inventory) {
        networks
            .filter { it.status == EntityStatus.ACTIVE }
            .filter {
                searchQuery.isBlank() ||
                    it.name.contains(searchQuery, ignoreCase = true) ||
                    it.description.contains(searchQuery, ignoreCase = true)
            }
            .let { list ->
                if (sortByStock) {
                    list.sortedByDescending { net ->
                        inventory.count { it.networkId == net.id && it.status == CardStatus.AVAILABLE }
                    }
                } else {
                    list
                }
            }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SamNetLogoImage(size = 44.dp, onSecretTap = onSecretLogoTap)
                Column {
                    Text("مرحباً ${user?.fullName?.substringBefore(" ").orEmpty()}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "اختر الشبكة المتاحة لشراء كرتك",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onRefreshCatalog,
                    modifier = Modifier.size(48.dp).testTag("home_refresh_button"),
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = "تحديث الشبكات")
                }
                BadgedBox(
                    badge = {
                        if (unreadNotificationsCount > 0) {
                            Badge { Text("$unreadNotificationsCount") }
                        }
                    },
                ) {
                    IconButton(
                        onClick = onOpenNotifications,
                        modifier = Modifier.size(48.dp).testTag("home_notifications_button"),
                    ) {
                        Icon(Icons.Filled.Notifications, contentDescription = "الإشعارات والمساعدة")
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        if (isSandboxMode) {
            SandboxBanner()
            Spacer(Modifier.height(10.dp))
        } else {
            SandboxBanner(
                text = "متصل ببيئة Supabase Staging (مفتاح sb_publishable_). الدفع بوضع المحاكاة الاختباري ولا يُقبل كدفع حقيقي.",
            )
            Spacer(Modifier.height(10.dp))
        }

        staleNotice?.let { notice ->
            Card(
                colors = CardDefaults.cardColors(containerColor = StatusWarningContainer),
                border = BorderStroke(1.dp, StatusWarning),
                modifier = Modifier.fillMaxWidth().testTag("home_stale_notice"),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(notice, style = MaterialTheme.typography.bodySmall, color = SamGoldLight)
                    OutlinedButton(
                        onClick = onRefreshCatalog,
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                    ) {
                        Icon(Icons.Filled.Refresh, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إعادة جلب الشبكات من الخادم")
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("ابحث عن اسم الشبكة أو المنطقة...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                if (searchQuery.isNotBlank()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "مسح البحث")
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("home_search_input"),
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilterChip(
                selected = !sortByStock,
                onClick = { sortByStock = false },
                label = { Text("الترتيب الافتراضي") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null, modifier = Modifier.size(16.dp)) },
            )
            FilterChip(
                selected = sortByStock,
                onClick = { sortByStock = true },
                label = { Text("الأكثر توفراً") },
                leadingIcon = { Icon(Icons.Filled.Inventory2, null, modifier = Modifier.size(16.dp)) },
            )
        }

        Spacer(Modifier.height(8.dp))
        if (activeNetworks.isEmpty()) {
            EmptyStatePanel(
                icon = Icons.Filled.WifiOff,
                title = "لا توجد شبكات مطابقة",
                subtitle = if (!isSandboxMode && staleNotice != null) {
                    "بانتظار إنشاء الجداول (migrations) في Supabase أو تفعيل شبكة واحدة على الأقل."
                } else {
                    "تحقق من نص البحث أو تواصل مع الدعم لمعرفة الشبكات المفعّلة في منطقتك."
                },
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 20.dp),
            ) {
                items(activeNetworks, key = { it.id }) { net ->
                    val netPkgCount = packages.count { it.networkId == net.id && it.status == EntityStatus.ACTIVE }
                    val stockCount = inventory.count { it.networkId == net.id && it.status == CardStatus.AVAILABLE }
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenNetwork(net.id) }
                            .testTag("network_card_${net.id}"),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            NetworkLogoAvatar(network = net, size = 62.dp)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(net.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    net.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    AssistChip(
                                        onClick = { onOpenNetwork(net.id) },
                                        label = { Text("$netPkgCount فئات") },
                                        leadingIcon = { Icon(Icons.Filled.LocalOffer, null, Modifier.size(14.dp)) },
                                    )
                                    AssistChip(
                                        onClick = { onOpenNetwork(net.id) },
                                        label = { Text(if (stockCount > 0) "متوفر ($stockCount)" else "نفد المخزون") },
                                        leadingIcon = {
                                            Icon(
                                                if (stockCount > 0) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                                null,
                                                tint = if (stockCount > 0) StatusSuccess else StatusError,
                                                modifier = Modifier.size(14.dp),
                                            )
                                        },
                                    )
                                }
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "فتح الشبكة",
                                tint = SamGold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkDetailScreen(
    network: NetworkItem?,
    packages: List<CardPackage>,
    inventory: List<InventoryCard>,
    settings: AppSettingsConfig,
    onBack: () -> Unit,
    onBuyPackage: (String, String) -> Unit,
) {
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(network?.name ?: "تفاصيل الشبكة", maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
            )
        },
    ) { padding ->
        if (network == null || network.status != EntityStatus.ACTIVE) {
            Box(Modifier.fillMaxSize().padding(padding).padding(20.dp)) {
                EmptyStatePanel(
                    icon = Icons.Filled.WifiOff,
                    title = "الشبكة غير متاحة",
                    subtitle = "قد تكون هذه الشبكة معطّلة أو مؤرشفة حالياً.",
                    actionLabel = "العودة للشبكات",
                    onAction = onBack,
                )
            }
            return@Scaffold
        }

        val activePackages = packages.filter { it.networkId == network.id && it.status == EntityStatus.ACTIVE }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, SamSkyBlue.copy(alpha = 0.5f)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            NetworkLogoAvatar(network = network, size = 68.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(network.name, style = MaterialTheme.typography.titleLarge)
                                if (network.coverageNote.isNotBlank()) {
                                    Text(network.coverageNote, style = MaterialTheme.typography.bodySmall, color = SamGold)
                                }
                            }
                        }
                        Text(network.description, style = MaterialTheme.typography.bodyMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (network.loginPortalUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(network.loginPortalUrl)))
                                        }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Filled.Language, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("بوابة الدخول")
                                }
                            }
                            if (settings.playStoreUrl.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(settings.playStoreUrl)))
                                        }
                                    },
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Filled.Shop, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Google Play")
                                }
                            }
                        }
                        if (settings.playStoreUrl.isBlank()) {
                            Text(
                                "زر تحميل التطبيق من Google Play سيُفعّل فور اعتماد رابط المتجر الرسمي في الإعدادات.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                Text("فئات الكروت المتاحة", style = MaterialTheme.typography.titleLarge)
            }

            if (activePackages.isEmpty()) {
                item {
                    EmptyStatePanel(
                        icon = Icons.Filled.LocalOffer,
                        title = "لا توجد فئات مفعّلة حالياً",
                        subtitle = "لم يضف مالك الشبكة فئات كروت مفعّلة لهذه الشبكة بعد.",
                    )
                }
            } else {
                items(activePackages, key = { it.id }) { pkg ->
                    val available = inventory.count {
                        it.networkId == network.id && it.packageId == pkg.id && it.status == CardStatus.AVAILABLE
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(pkg.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                                Text(
                                    "${"%.0f".format(Locale.US, pkg.price)} ${pkg.currency}",
                                    style = MaterialTheme.typography.titleLarge,
                                    color = SamGold,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            Text(pkg.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (pkg.dataQuotaLabel.isNotBlank()) {
                                    Text("السعة: ${pkg.dataQuotaLabel}", style = MaterialTheme.typography.labelMedium)
                                }
                                if (pkg.validityLabel.isNotBlank()) {
                                    Text("الصلاحية: ${pkg.validityLabel}", style = MaterialTheme.typography.labelMedium)
                                }
                                Text(
                                    if (available > 0) "المتوفر: $available" else "نفد المخزون",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (available > 0) StatusSuccess else StatusError,
                                )
                            }
                            Button(
                                onClick = { onBuyPackage(network.id, pkg.id) },
                                enabled = available > 0,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("buy_pkg_${pkg.id}"),
                            ) {
                                Icon(Icons.Filled.ShoppingCart, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (available > 0) "شراء الآن" else "غير متوفر حالياً")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckoutScreen(
    isSandboxMode: Boolean,
    network: NetworkItem?,
    pkg: CardPackage?,
    availableStock: Int,
    quantity: Int,
    activeOrder: Order?,
    isBusy: Boolean,
    onQuantityChange: (Int) -> Unit,
    onCreateOrder: () -> Unit,
    onSimulateKuraimiOutcome: (String, SamNetRepository.PaymentOutcome) -> Unit,
    onCopyCard: (String) -> Unit,
    onBack: () -> Unit,
    onGoToCards: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تأكيد الطلب والدفع") },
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
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isSandboxMode) {
                SandboxBanner(text = "بيئة اختبارية: التحقق من بوابة الكريمي يعمل بوضع محاكاة صريح ولا يُقبل كدفع مالي حقيقي.")
            }

            if (network == null || pkg == null) {
                EmptyStatePanel(
                    icon = Icons.Filled.ShoppingBag,
                    title = "لا توجد بيانات طلب محددة",
                    subtitle = "اختر شبكة وفئة كرت أولاً.",
                    actionLabel = "العودة",
                    onAction = onBack,
                )
                return@Column
            }

            if (activeOrder == null) {
                // Step 1: Summary & Atomic Reservation
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("ملخص الطلب قبل الدفع", style = MaterialTheme.typography.titleLarge)
                        HorizontalDivider()
                        SummaryLine("الشبكة", network.name)
                        SummaryLine("الفئة", pkg.name)
                        SummaryLine("سعر الوحدة المعتمد", "${"%.2f".format(Locale.US, pkg.price)} ${pkg.currency}")
                        SummaryLine("المخزون المتاح", "$availableStock كرت")

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("الكمية المطلوبة", style = MaterialTheme.typography.bodyLarge)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onQuantityChange(quantity - 1) },
                                    enabled = quantity > 1 && !isBusy,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Filled.RemoveCircleOutline, "إنقاص الكمية")
                                }
                                Text("$quantity", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 8.dp))
                                IconButton(
                                    onClick = { onQuantityChange(quantity + 1) },
                                    enabled = quantity < availableStock.coerceAtMost(10) && !isBusy,
                                    modifier = Modifier.size(48.dp),
                                ) {
                                    Icon(Icons.Filled.AddCircleOutline, "زيادة الكمية")
                                }
                            }
                        }

                        HorizontalDivider()
                        SummaryLine(
                            "الإجمالي النهائي",
                            "${"%.2f".format(Locale.US, pkg.price * quantity)} ${pkg.currency}",
                            highlight = true,
                        )
                    }
                }

                Button(
                    onClick = onCreateOrder,
                    enabled = !isBusy && availableStock >= quantity,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("checkout_create_order_button"),
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Text("حجز المخزون والمتابعة لبوابة الدفع")
                    }
                }
            } else {
                // Step 2: Payment Verification & Order Timeline
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("طلب رقم ${activeOrder.orderNumber}", style = MaterialTheme.typography.titleMedium)
                            OrderStatusChip(activeOrder.status)
                        }
                        SummaryLine("المبلغ", "${"%.2f".format(Locale.US, activeOrder.totalAmount)} ${activeOrder.currency}")
                        SummaryLine("مرجع الدفع", activeOrder.paymentReference)
                        SummaryLine("المزود", if (activeOrder.paymentProvider == "kuraimi_sandbox") "بوابة الكريمي (وضع محاكاة اختباري)" else "بوابة الكريمي")
                    }
                }

                if (activeOrder.status == OrderStatus.PENDING_PAYMENT) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = StatusWarningContainer),
                        border = BorderStroke(1.dp, StatusWarning),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "التحقق الخادمي لبوابة الكريمي (وضع اختباري)",
                                style = MaterialTheme.typography.titleMedium,
                                color = SamGoldLight,
                            )
                            Text(
                                "عند غياب وثائق واعتمادات التاجر الرسمية، تُحاكي هذه الأزرار نتيجة التحقق الخادمي فقط ولا يُسلّم أي كرت إلا عند تأكيد النجاح.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Button(
                                onClick = { onSimulateKuraimiOutcome(activeOrder.id, SamNetRepository.PaymentOutcome.VERIFIED_SANDBOX) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("kuraimi_verify_success_button"),
                            ) {
                                Text("تأكيد الدفع الاختباري وتسليم الكرت")
                            }
                            OutlinedButton(
                                onClick = { onSimulateKuraimiOutcome(activeOrder.id, SamNetRepository.PaymentOutcome.FAILED) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("kuraimi_verify_fail_button"),
                            ) {
                                Text("محاكاة فشل الدفع (رفض التسليم)", color = StatusError)
                            }
                            TextButton(
                                onClick = { onSimulateKuraimiOutcome(activeOrder.id, SamNetRepository.PaymentOutcome.CANCELLED) },
                                enabled = !isBusy,
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("kuraimi_cancel_button"),
                            ) {
                                Text("إلغاء الطلب وإرجاع المخزون")
                            }
                        }
                    }
                }

                if (activeOrder.status == OrderStatus.COMPLETED && activeOrder.deliveredCards.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = StatusSuccessContainer),
                        border = BorderStroke(1.dp, StatusSuccess),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("تم تسليم الكروت وحفظها مشفّرة", style = MaterialTheme.typography.titleMedium, color = StatusSuccess)
                            activeOrder.deliveredCards.forEach { card ->
                                Surface(
                                    color = SamObsidian,
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column {
                                            Text(card.cardNumber, style = MaterialTheme.typography.titleMedium, color = SamGoldLight)
                                            if (card.cardPin.isNotBlank()) {
                                                Text("الرمز السري: ${card.cardPin}", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                        Button(
                                            onClick = { onCopyCard(card.cardNumber) },
                                            modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("checkout_copy_card"),
                                        ) {
                                            Icon(Icons.Filled.ContentCopy, null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("نسخ")
                                        }
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onGoToCards,
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("عرض كل كروتي المحفوظة دون إنترنت")
                            }
                        }
                    }
                }

                // Order History Timeline
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("سجل حالة الطلب", style = MaterialTheme.typography.titleMedium)
                        activeOrder.history.forEach { ev ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.FiberManualRecord, null, tint = SamSkyBlue, modifier = Modifier.size(10.dp).padding(top = 6.dp))
                                Column {
                                    Text("${ev.status.arabicLabel} — ${ev.actorLabel}", style = MaterialTheme.typography.labelLarge)
                                    Text(ev.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun SummaryLine(label: String, value: String, highlight: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            style = if (highlight) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) SamGold else MaterialTheme.colorScheme.onSurface,
        )
    }
}
