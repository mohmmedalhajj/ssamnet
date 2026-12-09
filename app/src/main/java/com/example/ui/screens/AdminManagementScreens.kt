package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.*
import com.example.ui.components.*
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AdminNetworksContent(
    user: UserProfile,
    networks: List<NetworkItem>,
    canCreate: Boolean,
    canEdit: Boolean,
    canDelete: Boolean,
    onSaveNetwork: (String?, String, String, EntityStatus, Uri?, String, String, String, String) -> Unit,
    onDeleteNetwork: (String) -> Unit,
) {
    val visibleNetworks = remember(networks, user) {
        networks.filter { user.scopedNetworkId == null || it.id == user.scopedNetworkId }
    }
    var editing by remember { mutableStateOf<NetworkItem?>(null) }
    var showForm by remember { mutableStateOf(false) }
    var pendingStatusConfirm by remember { mutableStateOf<Pair<NetworkItem, EntityStatus>?>(null) }
    var pendingDelete by remember { mutableStateOf<NetworkItem?>(null) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("إدارة الشبكات", style = MaterialTheme.typography.titleLarge)
            if (canCreate && user.scopedNetworkId == null) {
                Button(
                    onClick = { editing = null; showForm = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("admin_add_network_button"),
                ) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة شبكة")
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(visibleNetworks, key = { it.id }) { net ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            NetworkLogoAvatar(net, size = 54.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(net.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(net.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                            }
                            EntityStatusChip(net.status)
                        }
                        if (canEdit || canDelete) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (canEdit) {
                                    OutlinedButton(onClick = { editing = net; showForm = true }) { Text("تعديل") }
                                    val nextStatus = if (net.status == EntityStatus.ACTIVE) EntityStatus.INACTIVE else EntityStatus.ACTIVE
                                    OutlinedButton(onClick = { pendingStatusConfirm = net to nextStatus }) {
                                        Text(if (nextStatus == EntityStatus.ACTIVE) "تفعيل" else "تعطيل")
                                    }
                                    if (net.status != EntityStatus.ARCHIVED) {
                                        TextButton(onClick = { pendingStatusConfirm = net to EntityStatus.ARCHIVED }) { Text("أرشفة") }
                                    }
                                }
                                if (canDelete) {
                                    TextButton(onClick = { pendingDelete = net }) { Text("حذف", color = StatusError) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm) {
        NetworkEditorDialog(
            existing = editing,
            onDismiss = { showForm = false },
            onSave = { name, desc, status, logoUri, primaryHex, accentHex, portal, coverage ->
                onSaveNetwork(editing?.id, name, desc, status, logoUri, primaryHex, accentHex, portal, coverage)
                showForm = false
            },
        )
    }

    pendingStatusConfirm?.let { (net, targetStatus) ->
        SamConfirmationDialog(
            title = "تأكيد تغيير حالة الشبكة",
            message = "سيتم تغيير حالة (${net.name}) إلى (${targetStatus.arabicLabel}). إذا عُطّلت أو أُرشفت فلن تظهر للعملاء ولن تُنشأ عليها طلبات جديدة، مع بقاء الطلبات السابقة سليمة.",
            confirmLabel = "تأكيد",
            isDestructive = targetStatus != EntityStatus.ACTIVE,
            onConfirm = {
                onSaveNetwork(
                    net.id, net.name, net.description, targetStatus, null,
                    net.primaryColorHex, net.accentColorHex, net.loginPortalUrl, net.coverageNote,
                )
                pendingStatusConfirm = null
            },
            onDismiss = { pendingStatusConfirm = null },
        )
    }

    pendingDelete?.let { net ->
        SamConfirmationDialog(
            title = "تأكيد حذف الشبكة",
            message = "هل تريد حذف (${net.name})؟ يُسمح بالحذف فقط إذا لم تكن مرتبطة بأي طلبات أو مخزون.",
            confirmLabel = "حذف",
            isDestructive = true,
            onConfirm = {
                onDeleteNetwork(net.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun NetworkEditorDialog(
    existing: NetworkItem?,
    onDismiss: () -> Unit,
    onSave: (String, String, EntityStatus, Uri?, String, String, String, String) -> Unit,
) {
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var desc by remember { mutableStateOf(existing?.description.orEmpty()) }
    var portal by remember { mutableStateOf(existing?.loginPortalUrl.orEmpty()) }
    var coverage by remember { mutableStateOf(existing?.coverageNote.orEmpty()) }
    var status by remember { mutableStateOf(existing?.status ?: EntityStatus.ACTIVE) }
    var pickedLogoUri by remember { mutableStateOf<Uri?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri -> if (uri != null) pickedLogoUri = uri }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة شبكة جديدة" else "تعديل الشبكة") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الشبكة") })
                OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف") })
                OutlinedTextField(value = coverage, onValueChange = { coverage = it }, label = { Text("ملاحظة التغطية") })
                OutlinedTextField(value = portal, onValueChange = { portal = it }, label = { Text("رابط بوابة دخول الشبكة (اختياري)") })

                OutlinedButton(
                    onClick = {
                        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                ) {
                    Icon(Icons.Filled.Image, null)
                    Spacer(Modifier.width(6.dp))
                    Text("اختيار شعار الشبكة من الجهاز (PNG/JPG/WebP)")
                }

                val previewModel = pickedLogoUri ?: existing?.customLogoUri
                if (previewModel != null) {
                    AsyncImage(
                        model = previewModel,
                        contentDescription = "معاينة الشعار",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(72.dp).clip(RoundedCornerShape(12.dp)),
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(name, desc, status, pickedLogoUri, "#0B63F6", "#E2A93B", portal, coverage)
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } },
    )
}

@Composable
fun AdminPackagesContent(
    user: UserProfile,
    networks: List<NetworkItem>,
    packages: List<CardPackage>,
    canCreate: Boolean,
    canEdit: Boolean,
    canManagePrices: Boolean,
    onSavePackage: (String?, String, String, String, Double, String, String, EntityStatus) -> Unit,
) {
    val visibleNetworks = networks.filter { user.scopedNetworkId == null || it.id == user.scopedNetworkId }
    var search by remember { mutableStateOf("") }
    var selectedNetFilter by remember { mutableStateOf<String?>(user.scopedNetworkId) }
    var editingPkg by remember { mutableStateOf<CardPackage?>(null) }
    var showForm by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("الفئات والأسعار", style = MaterialTheme.typography.titleLarge)
            if (canCreate) {
                Button(
                    onClick = { editingPkg = null; showForm = true },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp).testTag("admin_add_package_button"),
                ) {
                    Icon(Icons.Filled.Add, null)
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة فئة")
                }
            }
        }
        Text(
            "ملاحظة: تعديل سعر الفئة يطبق على الطلبات الجديدة فقط ولا يغيّر قيم الطلبات السابقة.",
            style = MaterialTheme.typography.bodySmall,
            color = SamGold,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            placeholder = { Text("ابحث باسم الفئة...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (user.scopedNetworkId == null) {
                FilterChip(
                    selected = selectedNetFilter == null,
                    onClick = { selectedNetFilter = null },
                    label = { Text("كل الشبكات") },
                )
            }
            visibleNetworks.forEach { net ->
                FilterChip(
                    selected = selectedNetFilter == net.id,
                    onClick = { selectedNetFilter = net.id },
                    label = { Text(net.name) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        val filteredPackages = packages.filter { pkg ->
            (user.scopedNetworkId == null || pkg.networkId == user.scopedNetworkId) &&
                (selectedNetFilter == null || pkg.networkId == selectedNetFilter) &&
                (search.isBlank() || pkg.name.contains(search, true))
        }

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filteredPackages, key = { it.id }) { pkg ->
                val netName = networks.firstOrNull { it.id == pkg.networkId }?.name ?: pkg.networkId
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(pkg.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            EntityStatusChip(pkg.status)
                        }
                        Text("الشبكة: $netName", style = MaterialTheme.typography.bodySmall, color = SamSkyBlue)
                        Text("السعر: ${"%.2f".format(Locale.US, pkg.price)} ${pkg.currency} | ${pkg.dataQuotaLabel} | ${pkg.validityLabel}", style = MaterialTheme.typography.bodyMedium)
                        if (canEdit) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { editingPkg = pkg; showForm = true }) { Text("تعديل") }
                                val nextSt = if (pkg.status == EntityStatus.ACTIVE) EntityStatus.INACTIVE else EntityStatus.ACTIVE
                                OutlinedButton(onClick = {
                                    onSavePackage(pkg.id, pkg.networkId, pkg.name, pkg.description, pkg.price, pkg.dataQuotaLabel, pkg.validityLabel, nextSt)
                                }) { Text(if (nextSt == EntityStatus.ACTIVE) "تفعيل" else "تعطيل") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showForm && visibleNetworks.isNotEmpty()) {
        var netId by remember { mutableStateOf(editingPkg?.networkId ?: visibleNetworks.first().id) }
        var name by remember { mutableStateOf(editingPkg?.name.orEmpty()) }
        var desc by remember { mutableStateOf(editingPkg?.description.orEmpty()) }
        var priceText by remember { mutableStateOf(editingPkg?.price?.toString() ?: "") }
        var quota by remember { mutableStateOf(editingPkg?.dataQuotaLabel.orEmpty()) }
        var validity by remember { mutableStateOf(editingPkg?.validityLabel.orEmpty()) }

        AlertDialog(
            onDismissRequest = { showForm = false },
            title = { Text(if (editingPkg == null) "إضافة فئة كروت" else "تعديل فئة الكروت") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editingPkg == null) {
                        Text("اختر الشبكة المرتبطة:", style = MaterialTheme.typography.labelLarge)
                        visibleNetworks.forEach { n ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = netId == n.id, onClick = { netId = n.id })
                                Text(n.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الفئة") })
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("الوصف") })
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        enabled = editingPkg == null || canManagePrices,
                        label = { Text("السعر") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    )
                    OutlinedTextField(value = quota, onValueChange = { quota = it }, label = { Text("سعة البيانات (مثلاً 2 GB)") })
                    OutlinedTextField(value = validity, onValueChange = { validity = it }, label = { Text("الصلاحية (مثلاً 7 أيام)") })
                }
            },
            confirmButton = {
                Button(onClick = {
                    val price = priceText.toDoubleOrNull() ?: 0.0
                    onSavePackage(editingPkg?.id, netId, name, desc, price, quota, validity, editingPkg?.status ?: EntityStatus.ACTIVE)
                    showForm = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showForm = false }) { Text("إلغاء") } },
        )
    }
}

@Composable
fun AdminInventoryContent(
    user: UserProfile,
    networks: List<NetworkItem>,
    packages: List<CardPackage>,
    inventory: List<InventoryCard>,
    importPreview: ImportPreviewResult?,
    lastImportResult: ImportExecutionResult?,
    canImport: Boolean,
    canExport: Boolean,
    onInspectFile: (String, Uri) -> Unit,
    onConfirmImport: (String, String) -> Unit,
    onClearPreview: () -> Unit,
    onDownloadTemplate: (Uri) -> Unit,
    onExportInventory: (String, Uri) -> Unit,
) {
    val visibleNetworks = networks.filter { user.scopedNetworkId == null || it.id == user.scopedNetworkId }
    var selectedNetworkId by remember(visibleNetworks) { mutableStateOf(visibleNetworks.firstOrNull()?.id.orEmpty()) }
    val networkPackages = packages.filter { it.networkId == selectedNetworkId }
    var selectedPackageId by remember(networkPackages) { mutableStateOf(networkPackages.firstOrNull()?.id.orEmpty()) }

    val templateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri -> if (uri != null) onDownloadTemplate(uri) }

    val importPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null && selectedNetworkId.isNotBlank()) onInspectFile(selectedNetworkId, uri) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ) { uri -> if (uri != null && selectedNetworkId.isNotBlank()) onExportInventory(selectedNetworkId, uri) }

    val scopedInventory = inventory.filter {
        it.networkId == selectedNetworkId && (selectedPackageId.isBlank() || it.packageId == selectedPackageId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("إدارة المخزون واستيراد Excel", style = MaterialTheme.typography.titleLarge)

        // Network & Package Selectors
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            visibleNetworks.forEach { n ->
                FilterChip(
                    selected = selectedNetworkId == n.id,
                    onClick = { selectedNetworkId = n.id },
                    label = { Text(n.name) },
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            networkPackages.forEach { p ->
                FilterChip(
                    selected = selectedPackageId == p.id,
                    onClick = { selectedPackageId = p.id },
                    label = { Text(p.name) },
                )
            }
        }

        // Actions
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "قالب الاستيراد المعتمد: الأعمدة (رقم_الكرت، الرمز_السري، الرقم_التسلسلي) — تحفظ الأرقام كنصوص حرفية مع الأصفار البادئة.",
                    style = MaterialTheme.typography.bodySmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { templateLauncher.launch("قالب_استيراد_كروت_سام_نت.xlsx") },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("تنزيل القالب")
                    }
                    if (canImport) {
                        Button(
                            onClick = {
                                importPickerLauncher.launch(
                                    arrayOf(
                                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                        "text/csv",
                                        "text/comma-separated-values",
                                    ),
                                )
                            },
                            enabled = selectedPackageId.isNotBlank(),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("inventory_pick_excel_button"),
                        ) {
                            Text("اختيار ملف للاستيراد")
                        }
                    }
                }
                if (canExport) {
                    OutlinedButton(
                        onClick = { exportLauncher.launch("مخزون_سام_نت.xlsx") },
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp),
                    ) {
                        Text("تصدير مخزون الشبكة (.xlsx)")
                    }
                }
            }
        }

        // Pre-Import Preview & Confirmation
        importPreview?.let { prev ->
            Card(
                colors = CardDefaults.cardColors(containerColor = StatusInfoContainer),
                border = BorderStroke(1.dp, StatusInfo),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("معاينة الاستيراد قبل الاعتماد: ${prev.fileName}", style = MaterialTheme.typography.titleMedium)
                    Text("صحيحة: ${prev.validCount} | مكررة بالملف: ${prev.duplicateInFileCount} | مكررة بالمخزون: ${prev.duplicateInInventoryCount} | مرفوضة: ${prev.invalidCount}")
                    if (prev.sequenceGaps.isNotEmpty()) {
                        Text("فجوات التسلسل المكتشفة (${prev.sequenceGaps.size}):", style = MaterialTheme.typography.labelLarge, color = SamGoldLight)
                        prev.sequenceGaps.take(5).forEach { gap ->
                            Text("• $gap", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    prev.rows.filter { !it.isValid }.take(6).forEach { bad ->
                        Text("صف ${bad.rowNumber}: ${bad.rejectionReason}", style = MaterialTheme.typography.bodySmall, color = StatusError)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onConfirmImport(selectedNetworkId, selectedPackageId) },
                            enabled = prev.validCount > 0 && selectedPackageId.isNotBlank(),
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("تأكيد استيراد (${prev.validCount})")
                        }
                        TextButton(onClick = onClearPreview) { Text("إلغاء") }
                    }
                }
            }
        }

        lastImportResult?.let { res ->
            Card(colors = CardDefaults.cardColors(containerColor = StatusSuccessContainer)) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("نتيجة الاستيراد الفعلية: مقبول ${res.acceptedCount} | مرفوض ${res.rejectedCount}", style = MaterialTheme.typography.titleSmall, color = StatusSuccess)
                    res.rejectionSummary.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
            }
        }

        Text("عينة المخزون (${scopedInventory.size} كرت — الأرقام مقنّعة أمنياً):", style = MaterialTheme.typography.titleMedium)
        scopedInventory.take(40).forEach { card ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(card.maskedNumber(), style = MaterialTheme.typography.titleSmall, color = SamGold)
                        if (card.serialNumber.isNotBlank()) {
                            Text("تسلسل: ${card.serialNumber}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    AssistChip(onClick = {}, label = { Text(card.status.arabicLabel) })
                }
            }
        }
    }
}

@Composable
fun AdminOrdersContent(
    user: UserProfile,
    networks: List<NetworkItem>,
    orders: List<Order>,
    settings: AppSettingsConfig,
    canEditOrders: Boolean,
    onCancelOrder: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf<OrderStatus?>(null) }
    var pendingCancel by remember { mutableStateOf<Order?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US) }

    val filtered = remember(orders, user, query, statusFilter) {
        orders.filter { ord ->
            (user.scopedNetworkId == null || ord.networkId == user.scopedNetworkId) &&
                (statusFilter == null || ord.status == statusFilter) &&
                (query.isBlank() ||
                    ord.orderNumber.contains(query, true) ||
                    ord.customerName.contains(query, true))
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("الطلبات والمدفوعات", style = MaterialTheme.typography.titleLarge)
        Text(
            if (settings.allowManualRetryDelivery) {
                "تنبيه: لا يُسمح بتسليم أي كرت إلا بعد تحقق الدفع الخادمي."
            } else {
                "إعادة محاولة التسليم اليدوية معطّلة حسب سياسة المالك (الدفع والتسليم يتم خادميًا فقط)."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("بحث برقم الطلب أو العميل...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("الكل") })
            OrderStatus.entries.forEach { st ->
                FilterChip(
                    selected = statusFilter == st,
                    onClick = { statusFilter = if (statusFilter == st) null else st },
                    label = { Text(st.arabicLabel) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.id }) { ord ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(ord.orderNumber, style = MaterialTheme.typography.titleMedium)
                            OrderStatusChip(ord.status)
                        }
                        Text("العميل: ${ord.customerName} | ${ord.networkName}", style = MaterialTheme.typography.bodySmall)
                        Text("${ord.packageName} × ${ord.quantity} = ${"%.2f".format(Locale.US, ord.totalAmount)} ${ord.currency}")
                        Text("التاريخ: ${fmt.format(Date(ord.createdAtMillis))} | المرجع: ${ord.paymentReference}", style = MaterialTheme.typography.bodySmall)
                        if (canEditOrders && ord.status == OrderStatus.PENDING_PAYMENT) {
                            OutlinedButton(onClick = { pendingCancel = ord }) {
                                Text("إلغاء الطلب وإعادة المخزون", color = StatusError)
                            }
                        }
                    }
                }
            }
        }
    }

    pendingCancel?.let { ord ->
        SamConfirmationDialog(
            title = "تأكيد إلغاء الطلب",
            message = "سيتم إلغاء الطلب ${ord.orderNumber} وإرجاع الكروت المحجوزة إلى المخزون المتاح وتسجيل العملية في التدقيق.",
            confirmLabel = "تأكيد الإلغاء",
            isDestructive = true,
            onConfirm = {
                onCancelOrder(ord.id)
                pendingCancel = null
            },
            onDismiss = { pendingCancel = null },
        )
    }
}
