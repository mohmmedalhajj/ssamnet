package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.excel.CardSpreadsheetEngine
import com.example.data.pdf.ArabicReportPdfGenerator
import com.example.data.repository.SamNetRepository
import com.example.domain.model.*
import com.example.security.BiometricAuthHelper
import com.example.security.CryptoVault
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

enum class AppDestination {
    SPLASH,
    ONBOARDING,
    CUSTOMER_AUTH,
    CUSTOMER_HOME,
    NETWORK_DETAIL,
    CHECKOUT,
    CUSTOMER_ORDERS,
    CUSTOMER_CARDS,
    CUSTOMER_SETTINGS,
    ADMIN_AUTH,
    ADMIN_PANEL,
}

class SamNetViewModel(application: Application) : AndroidViewModel(application) {

    val repository = SamNetRepository(application.applicationContext)

    val currentUser: StateFlow<UserProfile?> = repository.currentUser
    val networks: StateFlow<List<NetworkItem>> = repository.networks
    val packages: StateFlow<List<CardPackage>> = repository.packages
    val inventory: StateFlow<List<InventoryCard>> = repository.inventory
    val orders: StateFlow<List<Order>> = repository.orders
    val offlineCards: StateFlow<List<DeliveredCard>> = repository.offlineCards
    val notifications: StateFlow<List<AppNotification>> = repository.notifications
    val customers: StateFlow<List<UserProfile>> = repository.customers
    val roles: StateFlow<List<RoleDefinition>> = repository.roles
    val auditLogs: StateFlow<List<AuditLogEntry>> = repository.auditLogs
    val settings: StateFlow<AppSettingsConfig> = repository.settings
    val lastSyncMillis: StateFlow<Long> = repository.lastDataSyncMillis
    val staleNotice: StateFlow<String?> = repository.staleDataNotice

    val darkTheme: StateFlow<Boolean> = repository.preferences.darkThemeEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), true)

    private val _destination = MutableStateFlow(AppDestination.SPLASH)
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _selectedNetworkId = MutableStateFlow<String?>(null)
    val selectedNetworkId: StateFlow<String?> = _selectedNetworkId.asStateFlow()

    private val _selectedPackageId = MutableStateFlow<String?>(null)
    val selectedPackageId: StateFlow<String?> = _selectedPackageId.asStateFlow()

    private val _checkoutQuantity = MutableStateFlow(1)
    val checkoutQuantity: StateFlow<Int> = _checkoutQuantity.asStateFlow()

    private val _activeOrder = MutableStateFlow<Order?>(null)
    val activeOrder: StateFlow<Order?> = _activeOrder.asStateFlow()

    private val _checkoutIdempotencyKey = MutableStateFlow(UUID.randomUUID().toString())

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _statusMessage = MutableStateFlow<Pair<String, Boolean>?>(null) // msg to isError
    val statusMessage: StateFlow<Pair<String, Boolean>?> = _statusMessage.asStateFlow()

    private val _ownerPasscodeClaimed = MutableStateFlow(false)
    val ownerPasscodeClaimed: StateFlow<Boolean> = _ownerPasscodeClaimed.asStateFlow()

    private val _biometricOptedInUserId = MutableStateFlow<String?>(null)
    val biometricOptedInUserId: StateFlow<String?> = _biometricOptedInUserId.asStateFlow()

    private val _importPreview = MutableStateFlow<ImportPreviewResult?>(null)
    val importPreview: StateFlow<ImportPreviewResult?> = _importPreview.asStateFlow()

    private val _lastImportResult = MutableStateFlow<ImportExecutionResult?>(null)
    val lastImportResult: StateFlow<ImportExecutionResult?> = _lastImportResult.asStateFlow()

    private val _reportPeriod = MutableStateFlow(ReportPeriod.MONTHLY)
    val reportPeriod: StateFlow<ReportPeriod> = _reportPeriod.asStateFlow()

    private val _reportNetworkId = MutableStateFlow<String?>(null)
    val reportNetworkId: StateFlow<String?> = _reportNetworkId.asStateFlow()

    private val _reportStatusFilter = MutableStateFlow<OrderStatus?>(null)
    val reportStatusFilter: StateFlow<OrderStatus?> = _reportStatusFilter.asStateFlow()

    private val _customReportRange = MutableStateFlow<Pair<Long?, Long?>>(null to null)
    val customReportRange: StateFlow<Pair<Long?, Long?>> = _customReportRange.asStateFlow()

    private var logoTapCount = 0
    private var lastLogoTapMillis = 0L

    init {
        viewModelScope.launch {
            _ownerPasscodeClaimed.value = repository.hasOwnerPasscodeClaimed()
            _biometricOptedInUserId.value = repository.preferences.getBiometricEnabledUserId()
            val onboardingDone = repository.preferences.onboardingCompleted.first()
            val restored = repository.restoreSavedSession()
            val draft = repository.preferences.getCheckoutDraft()
            if (draft != null) {
                _selectedNetworkId.value = draft.networkId
                _selectedPackageId.value = draft.packageId
                _checkoutQuantity.value = draft.quantity
            }
            _destination.value = when {
                !onboardingDone -> AppDestination.ONBOARDING
                restored != null && restored.role != UserRole.CUSTOMER -> AppDestination.ADMIN_PANEL
                restored != null -> AppDestination.CUSTOMER_HOME
                else -> AppDestination.CUSTOMER_AUTH
            }
            if (repository.isSupabaseConfigured) {
                repository.syncRemoteCatalog()
            }
        }
    }

    fun refreshCustomerCatalog() {
        viewModelScope.launch {
            _isBusy.value = true
            repository.syncRemoteCatalog()
                .onSuccess { showMessage("تم تحديث الشبكات والفئات من Supabase Staging") }
                .onFailure { showMessage(it.message ?: "تعذر التحديث من الخادم", true) }
            _isBusy.value = false
        }
    }

    fun clearMessage() {
        _statusMessage.value = null
    }

    fun showMessage(msg: String, isError: Boolean = false) {
        _statusMessage.value = msg to isError
    }

    fun toggleTheme() {
        viewModelScope.launch {
            repository.preferences.setDarkTheme(!darkTheme.value)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.preferences.setOnboardingCompleted(true)
            _destination.value = if (currentUser.value != null) AppDestination.CUSTOMER_HOME else AppDestination.CUSTOMER_AUTH
        }
    }

    fun navigateTo(dest: AppDestination) {
        _destination.value = dest
    }

    fun handleBackFromSecondary(): Boolean {
        return when (_destination.value) {
            AppDestination.NETWORK_DETAIL -> {
                _destination.value = AppDestination.CUSTOMER_HOME
                true
            }
            AppDestination.CHECKOUT -> {
                _destination.value = AppDestination.NETWORK_DETAIL
                true
            }
            AppDestination.CUSTOMER_ORDERS,
            AppDestination.CUSTOMER_CARDS,
            AppDestination.CUSTOMER_SETTINGS -> {
                _destination.value = AppDestination.CUSTOMER_HOME
                true
            }
            AppDestination.ADMIN_AUTH -> {
                _destination.value = if (currentUser.value?.role == UserRole.CUSTOMER) {
                    AppDestination.CUSTOMER_HOME
                } else {
                    AppDestination.CUSTOMER_AUTH
                }
                true
            }
            else -> false
        }
    }

    /**
     * Hidden entry gesture (5 taps within 3s on Sam Net logo): opens ONLY the Admin Auth gate,
     * never grants access or bypasses server/role checks.
     */
    fun onSecretAdminLogoTap() {
        val now = System.currentTimeMillis()
        if (now - lastLogoTapMillis > 3000L) {
            logoTapCount = 1
        } else {
            logoTapCount++
        }
        lastLogoTapMillis = now
        if (logoTapCount >= 5) {
            logoTapCount = 0
            viewModelScope.launch {
                _ownerPasscodeClaimed.value = repository.hasOwnerPasscodeClaimed()
                _destination.value = AppDestination.ADMIN_AUTH
            }
        }
    }

    // ==================== AUTH ====================

    fun signInCustomer(contact: String, password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.signInCustomer(contact, password)
                .onSuccess {
                    _destination.value = AppDestination.CUSTOMER_HOME
                    showMessage("أهلاً بك، ${it.fullName}")
                }
                .onFailure { showMessage(it.message ?: "تعذر تسجيل الدخول", true) }
            _isBusy.value = false
        }
    }

    fun signInDemoCustomerQuick() {
        viewModelScope.launch {
            _isBusy.value = true
            repository.signInDemoCustomerQuick()
                .onSuccess {
                    _destination.value = AppDestination.CUSTOMER_HOME
                    showMessage("تم الدخول بحساب العميل التجريبي")
                }
                .onFailure { showMessage(it.message ?: "تعذر الدخول", true) }
            _isBusy.value = false
        }
    }

    fun registerCustomer(fullName: String, contact: String, password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.registerCustomer(fullName, contact, password)
                .onSuccess {
                    _destination.value = AppDestination.CUSTOMER_HOME
                    showMessage("تم إنشاء الحساب بنجاح")
                }
                .onFailure { showMessage(it.message ?: "تعذر إنشاء الحساب", true) }
            _isBusy.value = false
        }
    }

    fun recoverAccount(contact: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.requestAccountRecovery(contact)
                .onSuccess { showMessage(it) }
                .onFailure { showMessage(it.message ?: "تعذر إرسال طلب الاستعادة", true) }
            _isBusy.value = false
        }
    }

    fun changePassword(currentPwd: String, newPwd: String) {
        viewModelScope.launch {
            repository.changeCustomerPassword(currentPwd, newPwd)
                .onSuccess { showMessage("تم تحديث كلمة المرور بنجاح") }
                .onFailure { showMessage(it.message ?: "تعذر تغيير كلمة المرور", true) }
        }
    }

    fun setBiometricOptIn(enabled: Boolean) {
        val uid = currentUser.value?.id ?: return
        viewModelScope.launch {
            repository.preferences.setBiometricEnabledForUser(if (enabled) uid else null)
            _biometricOptedInUserId.value = if (enabled) uid else null
            showMessage(if (enabled) "تم تفعيل القفل الحيوي على هذا الجهاز" else "تم إيقاف القفل الحيوي")
        }
    }

    fun completeBiometricQuickUnlock() {
        viewModelScope.launch {
            val uid = _biometricOptedInUserId.value ?: return@launch
            val user = repository.customers.value.firstOrNull { it.id == uid }
            if (user != null) {
                repository.signInDemoCustomerQuick()
                _destination.value = AppDestination.CUSTOMER_HOME
                showMessage("تم التحقق الحيوي بنجاح")
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repository.signOut()
            _activeOrder.value = null
            _destination.value = AppDestination.CUSTOMER_AUTH
            showMessage("تم تسجيل الخروج بأمان")
        }
    }

    fun deleteAccount() {
        viewModelScope.launch {
            repository.requestAccountDeletion()
                .onSuccess {
                    _destination.value = AppDestination.CUSTOMER_AUTH
                    showMessage("تم تسجيل طلب حذف الحساب ومسح الخزنة المحلية")
                }
                .onFailure { showMessage(it.message ?: "تعذر حذف الحساب", true) }
        }
    }

    // ==================== STOREFRONT & CHECKOUT ====================

    fun openNetwork(networkId: String) {
        _selectedNetworkId.value = networkId
        _destination.value = AppDestination.NETWORK_DETAIL
    }

    fun startCheckout(networkId: String, packageId: String) {
        _selectedNetworkId.value = networkId
        _selectedPackageId.value = packageId
        _checkoutQuantity.value = 1
        _checkoutIdempotencyKey.value = UUID.randomUUID().toString()
        _activeOrder.value = null
        viewModelScope.launch {
            repository.preferences.saveCheckoutDraft(CheckoutDraft(networkId, packageId, 1))
        }
        _destination.value = AppDestination.CHECKOUT
    }

    fun updateCheckoutQuantity(qty: Int) {
        val clamped = qty.coerceIn(1, 10)
        _checkoutQuantity.value = clamped
        val net = _selectedNetworkId.value ?: return
        val pkg = _selectedPackageId.value ?: return
        viewModelScope.launch {
            repository.preferences.saveCheckoutDraft(CheckoutDraft(net, pkg, clamped))
        }
    }

    fun submitOrderForPayment() {
        val netId = _selectedNetworkId.value ?: return
        val pkgId = _selectedPackageId.value ?: return
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            repository.createOrderAtomic(netId, pkgId, _checkoutQuantity.value, _checkoutIdempotencyKey.value)
                .onSuccess { order ->
                    _activeOrder.value = order
                    showMessage("تم حجز المخزون بنجاح. أكمل التحقق من الدفع.")
                }
                .onFailure { showMessage(it.message ?: "تعذر إنشاء الطلب", true) }
            _isBusy.value = false
        }
    }

    fun verifyKuraimiSandboxOutcome(orderId: String, outcome: SamNetRepository.PaymentOutcome) {
        if (_isBusy.value) return
        viewModelScope.launch {
            _isBusy.value = true
            repository.processKuraimiVerification(orderId, outcome)
                .onSuccess { updated ->
                    _activeOrder.value = updated
                    when (updated.status) {
                        OrderStatus.COMPLETED -> showMessage("تم تأكيد الطلب في وضع المحاكاة وحفظ الكرت مشفراً في كروتي")
                        OrderStatus.PAYMENT_FAILED -> showMessage("فشل تأكيد الدفع؛ لم يُسلّم أي كرت وأُعيد المخزون", true)
                        OrderStatus.CANCELLED -> showMessage("تم إلغاء الطلب وإعادة المخزون")
                        else -> Unit
                    }
                }
                .onFailure { showMessage(it.message ?: "تعذر التحقق من الدفع", true) }
            _isBusy.value = false
        }
    }

    fun copyCardNumberExplicitly(cardNumber: String) {
        CryptoVault.copyCardExplicitly(getApplication(), "كرت سام نت", cardNumber)
        showMessage("تم نسخ رقم الكرت")
    }

    fun markNotificationRead(id: String) = repository.markNotificationRead(id)

    // ==================== ADMIN GATE & ACTIONS ====================

    fun claimInitialOwnerPasscode(passcode: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.claimInitialOwnerPasscode(passcode)
                .onSuccess {
                    _ownerPasscodeClaimed.value = true
                    _destination.value = AppDestination.ADMIN_PANEL
                    showMessage("تم تفعيل حساب المالك والدخول للوحة الإدارة")
                }
                .onFailure { showMessage(it.message ?: "تعذر إعداد دخول المالك", true) }
            _isBusy.value = false
        }
    }

    fun signInAdmin(identifier: String, password: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.signInAdmin(identifier, password)
                .onSuccess {
                    _destination.value = AppDestination.ADMIN_PANEL
                    showMessage("تم تسجيل الدخول الإداري: ${it.fullName}")
                }
                .onFailure { showMessage(it.message ?: "رفض الخادم الدخول الإداري", true) }
            _isBusy.value = false
        }
    }

    fun refreshAdminDashboard() {
        repository.manualRefreshAdminData()
            .onSuccess { showMessage("تم تحديث المؤشرات من الخادم") }
            .onFailure { showMessage(it.message ?: "تعذر التحديث", true) }
    }

    fun saveNetwork(
        existingId: String?,
        name: String,
        description: String,
        status: EntityStatus,
        logoUri: Uri?,
        primaryColorHex: String,
        accentColorHex: String,
        portalUrl: String,
        coverageNote: String,
    ) {
        viewModelScope.launch {
            val savedLogoUriString = logoUri?.let { persistPickedLogoLocally(it) }
            repository.saveNetwork(
                existingId = existingId,
                name = name,
                description = description,
                status = status,
                customLogoUri = savedLogoUriString,
                primaryColorHex = primaryColorHex,
                accentColorHex = accentColorHex,
                loginPortalUrl = portalUrl,
                coverageNote = coverageNote,
            )
                .onSuccess { showMessage("تم حفظ الشبكة: ${it.name}") }
                .onFailure { showMessage(it.message ?: "تعذر حفظ الشبكة", true) }
        }
    }

    private fun persistPickedLogoLocally(uri: Uri): String? {
        val ctx = getApplication<Application>()
        val mime = ctx.contentResolver.getType(uri) ?: return null
        if (mime !in listOf("image/png", "image/jpeg", "image/webp")) {
            showMessage("نوع الصورة غير مدعوم؛ يُسمح بـ PNG أو JPG أو WebP فقط", true)
            return null
        }
        val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        if (bytes.size > 2 * 1024 * 1024) {
            showMessage("حجم الشعار يتجاوز 2 ميجابايت", true)
            return null
        }
        val dir = File(ctx.filesDir, "network_logos").apply { mkdirs() }
        val ext = if (mime == "image/png") "png" else "jpg"
        val outFile = File(dir, "logo_${System.currentTimeMillis()}.$ext")
        outFile.writeBytes(bytes)
        return Uri.fromFile(outFile).toString()
    }

    fun deleteNetwork(networkId: String) {
        repository.deleteNetworkIfSafe(networkId)
            .onSuccess { showMessage("تم حذف الشبكة") }
            .onFailure { showMessage(it.message ?: "تعذر الحذف", true) }
    }

    fun savePackage(
        existingId: String?,
        networkId: String,
        name: String,
        description: String,
        price: Double,
        quota: String,
        validity: String,
        status: EntityStatus,
    ) {
        repository.savePackage(existingId, networkId, name, description, price, quota, validity, status)
            .onSuccess { showMessage("تم حفظ الفئة: ${it.name}") }
            .onFailure { showMessage(it.message ?: "تعذر حفظ الفئة", true) }
    }

    fun inspectSpreadsheetUri(networkId: String, uri: Uri) {
        val ctx = getApplication<Application>()
        val name = queryFileName(ctx, uri) ?: "import.xlsx"
        val stream = ctx.contentResolver.openInputStream(uri)
        if (stream == null) {
            showMessage("تعذر فتح الملف المختار", true)
            return
        }
        stream.use { input ->
            repository.previewCardSpreadsheet(networkId, name, input)
                .onSuccess {
                    _importPreview.value = it
                    _lastImportResult.value = null
                }
                .onFailure { showMessage(it.message ?: "فشل فحص الملف", true) }
        }
    }

    fun clearImportPreview() {
        _importPreview.value = null
    }

    fun confirmCommitImport(networkId: String, packageId: String) {
        val preview = _importPreview.value ?: return
        repository.commitCardImport(networkId, packageId, preview)
            .onSuccess {
                _lastImportResult.value = it
                _importPreview.value = null
                showMessage("اكتمل الاستيراد: ${it.acceptedCount} مقبول، ${it.rejectedCount} مرفوض")
            }
            .onFailure { showMessage(it.message ?: "فشل الاستيراد", true) }
    }

    fun writeTemplateXlsxToUri(uri: Uri) {
        runCatching {
            val bytes = CardSpreadsheetEngine.buildTemplateXlsx()
            getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
        }
            .onSuccess { showMessage("تم حفظ قالب Excel بنجاح") }
            .onFailure { showMessage("تعذر حفظ القالب", true) }
    }

    fun exportInventoryToUri(networkId: String, uri: Uri) {
        repository.exportInventoryXlsx(networkId)
            .onSuccess { bytes ->
                getApplication<Application>().contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                showMessage("تم تصدير المخزون بنجاح")
            }
            .onFailure { showMessage(it.message ?: "تعذر التصدير", true) }
    }

    fun cancelOrderByAdmin(orderId: String) {
        repository.cancelPendingOrderByAdmin(orderId)
            .onSuccess { showMessage("تم إلغاء الطلب ${it.orderNumber} وإرجاع المخزون") }
            .onFailure { showMessage(it.message ?: "تعذر الإلغاء", true) }
    }

    fun toggleCustomerSuspension(customerId: String) {
        repository.toggleCustomerSuspension(customerId)
            .onSuccess { showMessage("تم تحديث حالة الحساب: ${it.accountStatus.arabicLabel}") }
            .onFailure { showMessage(it.message ?: "تعذر التحديث", true) }
    }

    fun saveStaffMember(
        existingId: String?,
        name: String,
        contact: String,
        password: String?,
        roleId: String,
        scopedNetworkId: String?,
        isActive: Boolean,
    ) {
        repository.createOrUpdateStaffMember(existingId, name, contact, password, roleId, scopedNetworkId, isActive)
            .onSuccess { showMessage("تم حفظ بيانات الموظف: ${it.fullName}") }
            .onFailure { showMessage(it.message ?: "تعذر حفظ الموظف", true) }
    }

    fun updateRolePermissions(roleId: String, perms: Set<PermissionGrant>) {
        repository.updateRolePermissions(roleId, perms)
            .onSuccess { showMessage("تم تحديث صلاحيات الدور: ${it.nameAr}") }
            .onFailure { showMessage(it.message ?: "تعذر تحديث الصلاحيات", true) }
    }

    fun updateSettings(newConfig: AppSettingsConfig) {
        repository.updateSettings(newConfig)
            .onSuccess { showMessage("تم حفظ الإعدادات واعتمادها") }
            .onFailure { showMessage(it.message ?: "تعذر حفظ الإعدادات", true) }
    }

    // ==================== REPORTS & ARABIC PDF ====================

    fun updateReportFilters(
        period: ReportPeriod = _reportPeriod.value,
        networkId: String? = _reportNetworkId.value,
        status: OrderStatus? = _reportStatusFilter.value,
        customRange: Pair<Long?, Long?> = _customReportRange.value,
    ) {
        _reportPeriod.value = period
        _reportNetworkId.value = networkId
        _reportStatusFilter.value = status
        _customReportRange.value = customRange
    }

    fun buildCurrentReportSummary(): Result<ReportSummary> {
        val (start, end) = _customReportRange.value
        return repository.buildReport(
            period = _reportPeriod.value,
            customStartMillis = start,
            customEndMillis = end,
            networkFilterId = _reportNetworkId.value,
            statusFilter = _reportStatusFilter.value,
        )
    }

    fun saveReportPdfToUri(uri: Uri, summary: ReportSummary) {
        val ctx = getApplication<Application>()
        val netLabel = summary.networkFilterId?.let { id ->
            networks.value.firstOrNull { it.id == id }?.name
        } ?: "جميع الشبكات"
        runCatching {
            ctx.contentResolver.openOutputStream(uri)?.use { out ->
                ArabicReportPdfGenerator.writePdf(ctx, summary, netLabel, repository.isSandboxMode, out)
            } ?: error("تعذر فتح مسار الحفظ")
        }
            .onSuccess { showMessage("تم حفظ ملف PDF العربي بنجاح في المسار المختار") }
            .onFailure { showMessage(it.message ?: "تعذر إنشاء PDF", true) }
    }

    fun openReportPdfPreview(summary: ReportSummary) {
        val ctx = getApplication<Application>()
        val netLabel = summary.networkFilterId?.let { id ->
            networks.value.firstOrNull { it.id == id }?.name
        } ?: "جميع الشبكات"
        runCatching {
            val dir = File(ctx.cacheDir, "reports").apply { mkdirs() }
            val file = File(dir, ArabicReportPdfGenerator.suggestedArabicFileName(summary))
            file.outputStream().use { out ->
                ArabicReportPdfGenerator.writePdf(ctx, summary, netLabel, repository.isSandboxMode, out)
            }
            val contentUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            ctx.startActivity(Intent.createChooser(intent, "معاينة تقرير سام نت PDF").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            showMessage("لا يوجد عارض PDF مثبت على الجهاز، استخدم زر الحفظ على الجهاز", true)
        }
    }

    private fun queryFileName(ctx: Application, uri: Uri): String? {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
        }
        return uri.lastPathSegment
    }
}
