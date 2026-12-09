package com.example.ui.screens

import android.app.DatePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.pdf.ArabicReportPdfGenerator
import com.example.domain.model.*
import com.example.ui.components.SamConfirmationDialog
import com.example.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun AdminCustomersContent(
    customers: List<UserProfile>,
    canEdit: Boolean,
    onToggleSuspension: (String) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var pendingToggle by remember { mutableStateOf<UserProfile?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd", Locale.US) }

    val onlyCustomers = remember(customers, query) {
        customers.filter {
            it.role == UserRole.CUSTOMER &&
                (query.isBlank() || it.fullName.contains(query, true) || it.phone.contains(query, true) || it.email.contains(query, true))
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("إدارة العملاء", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث بالاسم أو الهاتف أو البريد...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(onlyCustomers, key = { it.id }) { cust ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(cust.fullName, style = MaterialTheme.typography.titleSmall)
                            Text("التواصل: ${cust.phone.ifBlank { cust.email }}", style = MaterialTheme.typography.bodySmall)
                            Text("الحالة: ${cust.accountStatus.arabicLabel} | التسجيل: ${fmt.format(Date(cust.createdAtMillis))}", style = MaterialTheme.typography.labelSmall)
                        }
                        if (canEdit) {
                            OutlinedButton(onClick = { pendingToggle = cust }) {
                                Text(if (cust.accountStatus == AccountStatus.ACTIVE) "تعليق" else "تفعيل")
                            }
                        }
                    }
                }
            }
        }
    }

    pendingToggle?.let { cust ->
        val actionLabel = if (cust.accountStatus == AccountStatus.ACTIVE) "تعليق" else "تفعيل"
        SamConfirmationDialog(
            title = "تأكيد $actionLabel حساب العميل",
            message = "هل تريد $actionLabel حساب (${cust.fullName})؟ سيتم تسجيل العملية في سجل التدقيق.",
            confirmLabel = actionLabel,
            isDestructive = cust.accountStatus == AccountStatus.ACTIVE,
            onConfirm = {
                onToggleSuspension(cust.id)
                pendingToggle = null
            },
            onDismiss = { pendingToggle = null },
        )
    }
}

@Composable
fun AdminTeamContent(
    currentUser: UserProfile,
    users: List<UserProfile>,
    roles: List<RoleDefinition>,
    networks: List<NetworkItem>,
    canCreate: Boolean,
    canEdit: Boolean,
    onSaveStaff: (String?, String, String, String?, String, String?, Boolean) -> Unit,
    onUpdateRolePermissions: (String, Set<PermissionGrant>) -> Unit,
) {
    val staffList = users.filter { it.role != UserRole.CUSTOMER }
    var showAddStaff by remember { mutableStateOf(false) }
    var editingRole by remember { mutableStateOf<RoleDefinition?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("الفريق والأدوار والصلاحيات", style = MaterialTheme.typography.titleLarge)
            if (canCreate) {
                Button(onClick = { showAddStaff = true }, modifier = Modifier.defaultMinSize(minHeight = 48.dp)) {
                    Icon(Icons.Filled.PersonAdd, null)
                    Spacer(Modifier.width(4.dp))
                    Text("إضافة موظف")
                }
            }
        }

        staffList.forEach { member ->
            val roleName = roles.firstOrNull { it.id == member.roleId }?.nameAr ?: member.role.arabicLabel
            val scopeName = member.scopedNetworkId?.let { id -> networks.firstOrNull { it.id == id }?.name } ?: "جميع الشبكات"
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(member.fullName, style = MaterialTheme.typography.titleSmall)
                    Text("الدور: $roleName | النطاق: $scopeName", style = MaterialTheme.typography.bodySmall, color = SamSkyBlue)
                    Text("الحالة: ${member.accountStatus.arabicLabel}", style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        HorizontalDivider()
        Text("الأدوار ومصفوفة الصلاحيات", style = MaterialTheme.typography.titleMedium)
        roles.forEach { role ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(role.nameAr, style = MaterialTheme.typography.titleSmall)
                        Text("${role.permissions.size} صلاحية مفعّلة", style = MaterialTheme.typography.bodySmall)
                    }
                    if (canEdit && !role.isOwner) {
                        OutlinedButton(onClick = { editingRole = role }) {
                            Text("تعديل الصلاحيات")
                        }
                    }
                }
            }
        }
    }

    if (showAddStaff) {
        var name by remember { mutableStateOf("") }
        var contact by remember { mutableStateOf("") }
        var password by remember { mutableStateOf("") }
        val assignableRoles = roles.filter { !it.isOwner }
        var selectedRoleId by remember { mutableStateOf(assignableRoles.firstOrNull()?.id.orEmpty()) }
        var selectedNetId by remember { mutableStateOf<String?>(currentUser.scopedNetworkId ?: networks.firstOrNull()?.id) }

        AlertDialog(
            onDismissRequest = { showAddStaff = false },
            title = { Text("إضافة موظف إدارة") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الموظف") })
                    OutlinedTextField(value = contact, onValueChange = { contact = it }, label = { Text("البريد أو الهاتف") })
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("كلمة المرور (8+ أحرف)") },
                        visualTransformation = PasswordVisualTransformation(),
                    )
                    Text("الدور:", style = MaterialTheme.typography.labelLarge)
                    assignableRoles.forEach { r ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = selectedRoleId == r.id, onClick = { selectedRoleId = r.id })
                            Text(r.nameAr)
                        }
                    }
                    if (currentUser.scopedNetworkId == null) {
                        Text("نطاق الشبكة:", style = MaterialTheme.typography.labelLarge)
                        networks.forEach { n ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = selectedNetId == n.id, onClick = { selectedNetId = n.id })
                                Text(n.name, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveStaff(null, name, contact, password, selectedRoleId, selectedNetId, true)
                    showAddStaff = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { showAddStaff = false }) { Text("إلغاء") } },
        )
    }

    editingRole?.let { role ->
        var draftPerms by remember(role) { mutableStateOf(role.permissions) }
        var showDiffConfirm by remember { mutableStateOf(false) }

        if (!showDiffConfirm) {
            AlertDialog(
                onDismissRequest = { editingRole = null },
                title = { Text("صلاحيات: ${role.nameAr}") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        AdminSection.entries.forEach { sec ->
                            Text(sec.arabicLabel, style = MaterialTheme.typography.titleSmall, color = SamGold)
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf(PermissionAction.VIEW, PermissionAction.CREATE, PermissionAction.EDIT, PermissionAction.DELETE, PermissionAction.IMPORT, PermissionAction.EXPORT).forEach { act ->
                                    val grant = PermissionGrant(sec, act)
                                    val checked = draftPerms.contains(grant)
                                    FilterChip(
                                        selected = checked,
                                        onClick = {
                                            draftPerms = if (checked) draftPerms - grant else draftPerms + grant
                                        },
                                        label = { Text(act.arabicLabel) },
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { showDiffConfirm = true }) { Text("مراجعة التغييرات") }
                },
                dismissButton = { TextButton(onClick = { editingRole = null }) { Text("إلغاء") } },
            )
        } else {
            val added = draftPerms - role.permissions
            val removed = role.permissions - draftPerms
            SamConfirmationDialog(
                title = "ملخص تعديل الصلاحيات قبل الحفظ",
                message = "الصلاحيات المضافة: ${added.size} | الصلاحيات المزالة: ${removed.size}\nهل تريد اعتماد التعديل وتسجيله في التدقيق؟",
                confirmLabel = "اعتماد وحفظ",
                onConfirm = {
                    onUpdateRolePermissions(role.id, draftPerms)
                    showDiffConfirm = false
                    editingRole = null
                },
                onDismiss = { showDiffConfirm = false },
            )
        }
    }
}

@Composable
fun AdminReportsContent(
    user: UserProfile,
    networks: List<NetworkItem>,
    period: ReportPeriod,
    networkFilterId: String?,
    statusFilter: OrderStatus?,
    customRange: Pair<Long?, Long?>,
    reportResult: Result<ReportSummary>,
    canExport: Boolean,
    onUpdateFilters: (ReportPeriod, String?, OrderStatus?, Pair<Long?, Long?>) -> Unit,
    onPreviewPdf: (ReportSummary) -> Unit,
    onSavePdfToUri: (Uri, ReportSummary) -> Unit,
) {
    val context = LocalContext.current
    val fmtDate = remember { SimpleDateFormat("yyyy/MM/dd", Locale.US) }
    val summary = reportResult.getOrNull()

    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf"),
    ) { uri ->
        if (uri != null && summary != null) {
            onSavePdfToUri(uri, summary)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("التقارير وإنشاء PDF عربي للطباعة", style = MaterialTheme.typography.titleLarge)

        // Period Filter
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ReportPeriod.entries.forEach { p ->
                FilterChip(
                    selected = period == p,
                    onClick = { onUpdateFilters(p, networkFilterId, statusFilter, customRange) },
                    label = { Text(p.arabicLabel) },
                    modifier = Modifier.testTag("report_period_${p.name}"),
                )
            }
        }

        if (period == ReportPeriod.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance()
                        DatePickerDialog(context, { _, y, m, d ->
                            val c = Calendar.getInstance().apply { set(y, m, d, 0, 0, 0) }
                            onUpdateFilters(period, networkFilterId, statusFilter, c.timeInMillis to customRange.second)
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("من: ${customRange.first?.let { fmtDate.format(Date(it)) } ?: "اختر"}")
                }
                OutlinedButton(
                    onClick = {
                        val cal = Calendar.getInstance()
                        DatePickerDialog(context, { _, y, m, d ->
                            val c = Calendar.getInstance().apply { set(y, m, d, 23, 59, 59) }
                            onUpdateFilters(period, networkFilterId, statusFilter, customRange.first to c.timeInMillis)
                        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("إلى: ${customRange.second?.let { fmtDate.format(Date(it)) } ?: "اختر"}")
                }
            }
        }

        // Network & Status Filters
        if (user.scopedNetworkId == null) {
            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = networkFilterId == null,
                    onClick = { onUpdateFilters(period, null, statusFilter, customRange) },
                    label = { Text("كل الشبكات") },
                )
                networks.forEach { n ->
                    FilterChip(
                        selected = networkFilterId == n.id,
                        onClick = { onUpdateFilters(period, n.id, statusFilter, customRange) },
                        label = { Text(n.name) },
                    )
                }
            }
        }

        if (summary == null) {
            Text(reportResult.exceptionOrNull()?.message ?: "تعذر حساب التقرير", color = StatusError)
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ملخص الفترة (${summary.period.arabicLabel})", style = MaterialTheme.typography.titleMedium, color = SamGold)
                    Text("النطاق: ${fmtDate.format(Date(summary.startDateMillis))} إلى ${fmtDate.format(Date(summary.endDateMillis))}", style = MaterialTheme.typography.bodySmall)
                    Text("إجمالي الطلبات: ${summary.totalOrders} | المكتملة: ${summary.completedOrders} | الفاشلة/الملغاة: ${summary.failedOrCancelledOrders}")
                    Text("إجمالي المبيعات: ${"%.2f".format(Locale.US, summary.grossRevenue)} ${summary.currency}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("المخزون — متاح: ${summary.availableStock} | محجوز: ${summary.reservedStock} | مباع: ${summary.soldStock}", style = MaterialTheme.typography.bodySmall)
                }
            }

            if (canExport) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onPreviewPdf(summary) },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("report_preview_pdf_button"),
                    ) {
                        Icon(Icons.Filled.PictureAsPdf, null)
                        Spacer(Modifier.width(4.dp))
                        Text("معاينة PDF")
                    }
                    Button(
                        onClick = { savePdfLauncher.launch(ArabicReportPdfGenerator.suggestedArabicFileName(summary)) },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).testTag("report_save_pdf_button"),
                    ) {
                        Icon(Icons.Filled.SaveAlt, null)
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ PDF")
                    }
                }
            }

            Text("العمليات ضمن التقرير (${summary.rows.size}):", style = MaterialTheme.typography.titleSmall)
            summary.rows.forEach { row ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.orderNumber, style = MaterialTheme.typography.titleSmall)
                            Text("${row.networkName} — ${row.packageName} (${row.quantity})", style = MaterialTheme.typography.bodySmall)
                            Text(row.dateFormatted, style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${"%.2f".format(Locale.US, row.totalAmount)} ${row.currency}", color = SamGold, fontWeight = FontWeight.Bold)
                            Text(row.status.arabicLabel, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AdminSettingsContent(
    settings: AppSettingsConfig,
    canEdit: Boolean,
    onSaveSettings: (AppSettingsConfig) -> Unit,
) {
    var currency by remember(settings) { mutableStateOf(settings.currencyCode) }
    var timezone by remember(settings) { mutableStateOf(settings.timezoneId) }
    var phone by remember(settings) { mutableStateOf(settings.supportPhone) }
    var whatsapp by remember(settings) { mutableStateOf(settings.supportWhatsapp) }
    var email by remember(settings) { mutableStateOf(settings.supportEmail) }
    var playUrl by remember(settings) { mutableStateOf(settings.playStoreUrl) }
    var terms by remember(settings) { mutableStateOf(settings.termsText) }
    var privacy by remember(settings) { mutableStateOf(settings.privacyText) }
    var refund by remember(settings) { mutableStateOf(settings.refundPolicyText) }
    var strictSeq by remember(settings) { mutableStateOf(settings.requireContinuousSequenceOnImport) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("إعدادات النظام والسياسات", style = MaterialTheme.typography.titleLarge)
        Text("هذه البيانات يُدخلها ويعتمدها مالك الشبكة ولا يُسمح بعرض أسرار Supabase أو الكريمي هنا.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

        OutlinedTextField(value = currency, onValueChange = { currency = it }, enabled = canEdit, label = { Text("العملة") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = timezone, onValueChange = { timezone = it }, enabled = canEdit, label = { Text("المنطقة الزمنية") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = phone, onValueChange = { phone = it }, enabled = canEdit, label = { Text("هاتف الدعم المعتمد") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = whatsapp, onValueChange = { whatsapp = it }, enabled = canEdit, label = { Text("واتساب الدعم") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = email, onValueChange = { email = it }, enabled = canEdit, label = { Text("بريد الدعم") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = playUrl, onValueChange = { playUrl = it }, enabled = canEdit, label = { Text("رابط التطبيق الرسمي على Google Play") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = terms, onValueChange = { terms = it }, enabled = canEdit, label = { Text("نص الشروط والأحكام") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(value = privacy, onValueChange = { privacy = it }, enabled = canEdit, label = { Text("نص سياسة الخصوصية") }, modifier = Modifier.fillMaxWidth(), minLines = 2)
        OutlinedTextField(value = refund, onValueChange = { refund = it }, enabled = canEdit, label = { Text("نص سياسة الاسترجاع") }, modifier = Modifier.fillMaxWidth(), minLines = 2)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text("اشتراط تسلسل متصل عند استيراد Excel", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Switch(checked = strictSeq, enabled = canEdit, onCheckedChange = { strictSeq = it })
        }

        if (canEdit) {
            Button(
                onClick = {
                    onSaveSettings(
                        settings.copy(
                            currencyCode = currency.trim(),
                            timezoneId = timezone.trim(),
                            supportPhone = phone.trim(),
                            supportWhatsapp = whatsapp.trim(),
                            supportEmail = email.trim(),
                            playStoreUrl = playUrl.trim(),
                            termsText = terms.trim(),
                            privacyText = privacy.trim(),
                            refundPolicyText = refund.trim(),
                            requireContinuousSequenceOnImport = strictSeq,
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text("حفظ الإعدادات واعتمادها")
            }
        }
    }
}

@Composable
fun AdminAuditContent(
    user: UserProfile,
    auditLogs: List<AuditLogEntry>,
) {
    var query by remember { mutableStateOf("") }
    var sectionFilter by remember { mutableStateOf<AdminSection?>(null) }
    val fmt = remember { SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US) }

    val filtered = remember(auditLogs, user, query, sectionFilter) {
        auditLogs.filter { entry ->
            (user.scopedNetworkId == null || entry.networkId == null || entry.networkId == user.scopedNetworkId) &&
                (sectionFilter == null || entry.section == sectionFilter) &&
                (query.isBlank() ||
                    entry.actorName.contains(query, true) ||
                    entry.action.contains(query, true) ||
                    entry.targetSummary.contains(query, true))
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("سجل العمليات والتدقيق (للقراءة فقط)", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("ابحث بالمنفّذ أو العملية أو العنصر...") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = sectionFilter == null, onClick = { sectionFilter = null }, label = { Text("الكل") })
            AdminSection.entries.forEach { sec ->
                FilterChip(
                    selected = sectionFilter == sec,
                    onClick = { sectionFilter = if (sectionFilter == sec) null else sec },
                    label = { Text(sec.arabicLabel) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.id }) { log ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${log.section.arabicLabel}: ${log.action}", style = MaterialTheme.typography.titleSmall)
                            Text(
                                log.result,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (log.result == "نجاح") StatusSuccess else StatusError,
                            )
                        }
                        Text("المنفّذ: ${log.actorName} (${log.actorRole})", style = MaterialTheme.typography.bodySmall)
                        Text("العنصر: ${log.targetSummary}", style = MaterialTheme.typography.bodySmall)
                        if (log.details.isNotBlank()) {
                            Text(log.details, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(fmt.format(Date(log.createdAtMillis)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
