package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.*
import com.example.ui.SamNetViewModel
import com.example.ui.components.EmptyStatePanel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelShell(
    viewModel: SamNetViewModel,
    user: UserProfile,
    onExitToCustomerMode: () -> Unit,
) {
    // Hard guard: customer role can NEVER enter admin shell
    if (user.role == UserRole.CUSTOMER) {
        EmptyStatePanel(
            icon = Icons.Filled.GppBad,
            title = "403 — مرفوض",
            subtitle = "توكن العميل غير مخوّل لدخول واجهة الإدارة.",
            actionLabel = "العودة",
            onAction = onExitToCustomerMode,
        )
        return
    }

    val repo = viewModel.repository
    val allowedSections = remember(user, viewModel.roles.collectAsState().value) {
        AdminSection.entries.filter { sec ->
            repo.hasPermission(user, sec, PermissionAction.VIEW)
        }
    }
    var activeSection by remember(allowedSections) {
        mutableStateOf(allowedSections.firstOrNull() ?: AdminSection.DASHBOARD)
    }

    val networks by viewModel.networks.collectAsState()
    val packages by viewModel.packages.collectAsState()
    val inventory by viewModel.inventory.collectAsState()
    val orders by viewModel.orders.collectAsState()
    val customers by viewModel.customers.collectAsState()
    val roles by viewModel.roles.collectAsState()
    val auditLogs by viewModel.auditLogs.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val lastSync by viewModel.lastSyncMillis.collectAsState()
    val staleNotice by viewModel.staleNotice.collectAsState()
    val importPreview by viewModel.importPreview.collectAsState()
    val lastImportResult by viewModel.lastImportResult.collectAsState()
    val reportPeriod by viewModel.reportPeriod.collectAsState()
    val reportNetId by viewModel.reportNetworkId.collectAsState()
    val reportStatus by viewModel.reportStatusFilter.collectAsState()
    val customRange by viewModel.customReportRange.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("إدارة سام نت — ${activeSection.arabicLabel}", style = MaterialTheme.typography.titleMedium)
                        Text(user.fullName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                actions = {
                    IconButton(
                        onClick = onExitToCustomerMode,
                        modifier = Modifier.size(48.dp).testTag("admin_logout_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "تسجيل خروج الإدارة")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Section Tabs (filtered strictly by user's server/repository permissions)
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(allowedSections) { sec ->
                    FilterChip(
                        selected = activeSection == sec,
                        onClick = { activeSection = sec },
                        label = { Text(sec.arabicLabel) },
                        leadingIcon = { Icon(sectionIcon(sec), null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("admin_tab_${sec.name}"),
                    )
                }
            }
            HorizontalDivider()

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeSection) {
                    AdminSection.DASHBOARD -> AdminDashboardContent(
                        repository = repo,
                        user = user,
                        networks = networks,
                        orders = orders,
                        inventory = inventory,
                        customers = customers,
                        settings = settings,
                        lastSyncMillis = lastSync,
                        staleNotice = staleNotice,
                        onManualRefresh = viewModel::refreshAdminDashboard,
                    )
                    AdminSection.NETWORKS -> AdminNetworksContent(
                        user = user,
                        networks = networks,
                        canCreate = repo.hasPermission(user, AdminSection.NETWORKS, PermissionAction.CREATE),
                        canEdit = repo.hasPermission(user, AdminSection.NETWORKS, PermissionAction.EDIT),
                        canDelete = repo.hasPermission(user, AdminSection.NETWORKS, PermissionAction.DELETE),
                        onSaveNetwork = viewModel::saveNetwork,
                        onDeleteNetwork = viewModel::deleteNetwork,
                    )
                    AdminSection.PACKAGES -> AdminPackagesContent(
                        user = user,
                        networks = networks,
                        packages = packages,
                        canCreate = repo.hasPermission(user, AdminSection.PACKAGES, PermissionAction.CREATE),
                        canEdit = repo.hasPermission(user, AdminSection.PACKAGES, PermissionAction.EDIT),
                        canManagePrices = repo.hasPermission(user, AdminSection.PACKAGES, PermissionAction.MANAGE_PRICES),
                        onSavePackage = viewModel::savePackage,
                    )
                    AdminSection.INVENTORY -> AdminInventoryContent(
                        user = user,
                        networks = networks,
                        packages = packages,
                        inventory = inventory,
                        importPreview = importPreview,
                        lastImportResult = lastImportResult,
                        canImport = repo.hasPermission(user, AdminSection.INVENTORY, PermissionAction.IMPORT),
                        canExport = repo.hasPermission(user, AdminSection.INVENTORY, PermissionAction.EXPORT),
                        onInspectFile = viewModel::inspectSpreadsheetUri,
                        onConfirmImport = viewModel::confirmCommitImport,
                        onClearPreview = viewModel::clearImportPreview,
                        onDownloadTemplate = viewModel::writeTemplateXlsxToUri,
                        onExportInventory = viewModel::exportInventoryToUri,
                    )
                    AdminSection.ORDERS -> AdminOrdersContent(
                        user = user,
                        networks = networks,
                        orders = orders,
                        settings = settings,
                        canEditOrders = repo.hasPermission(user, AdminSection.ORDERS, PermissionAction.EDIT),
                        onCancelOrder = viewModel::cancelOrderByAdmin,
                    )
                    AdminSection.CUSTOMERS -> AdminCustomersContent(
                        customers = customers,
                        canEdit = repo.hasPermission(user, AdminSection.CUSTOMERS, PermissionAction.EDIT),
                        onToggleSuspension = viewModel::toggleCustomerSuspension,
                    )
                    AdminSection.TEAM -> AdminTeamContent(
                        currentUser = user,
                        users = customers,
                        roles = roles,
                        networks = networks,
                        canCreate = repo.hasPermission(user, AdminSection.TEAM, PermissionAction.CREATE),
                        canEdit = repo.hasPermission(user, AdminSection.TEAM, PermissionAction.EDIT),
                        onSaveStaff = viewModel::saveStaffMember,
                        onUpdateRolePermissions = viewModel::updateRolePermissions,
                    )
                    AdminSection.REPORTS -> {
                        val reportRes = remember(reportPeriod, reportNetId, reportStatus, customRange, orders, inventory) {
                            viewModel.buildCurrentReportSummary()
                        }
                        AdminReportsContent(
                            user = user,
                            networks = networks,
                            period = reportPeriod,
                            networkFilterId = reportNetId,
                            statusFilter = reportStatus,
                            customRange = customRange,
                            reportResult = reportRes,
                            canExport = repo.hasPermission(user, AdminSection.REPORTS, PermissionAction.EXPORT),
                            onUpdateFilters = { p, n, s, r -> viewModel.updateReportFilters(p, n, s, r) },
                            onPreviewPdf = viewModel::openReportPdfPreview,
                            onSavePdfToUri = viewModel::saveReportPdfToUri,
                        )
                    }
                    AdminSection.SETTINGS -> AdminSettingsContent(
                        settings = settings,
                        canEdit = repo.hasPermission(user, AdminSection.SETTINGS, PermissionAction.EDIT),
                        onSaveSettings = viewModel::updateSettings,
                    )
                    AdminSection.AUDIT -> AdminAuditContent(
                        user = user,
                        auditLogs = auditLogs,
                    )
                }
            }
        }
    }
}

private fun sectionIcon(section: AdminSection): ImageVector = when (section) {
    AdminSection.DASHBOARD -> Icons.Filled.Dashboard
    AdminSection.NETWORKS -> Icons.Filled.Hub
    AdminSection.PACKAGES -> Icons.Filled.LocalOffer
    AdminSection.INVENTORY -> Icons.Filled.Inventory
    AdminSection.ORDERS -> Icons.AutoMirrored.Filled.ReceiptLong
    AdminSection.CUSTOMERS -> Icons.Filled.Group
    AdminSection.TEAM -> Icons.Filled.AdminPanelSettings
    AdminSection.REPORTS -> Icons.Filled.Assessment
    AdminSection.SETTINGS -> Icons.Filled.Settings
    AdminSection.AUDIT -> Icons.Filled.History
}
