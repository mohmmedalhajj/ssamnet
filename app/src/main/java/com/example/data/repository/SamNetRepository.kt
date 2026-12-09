package com.example.data.repository

import android.content.Context
import android.util.Base64
import com.example.data.excel.CardSpreadsheetEngine
import com.example.data.local.SessionPreferences
import com.example.data.remote.SupabaseRestClient
import com.example.domain.model.*
import com.example.security.CryptoVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.InputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Central repository enforcing:
 * - Zero-trust RBAC & network isolation
 * - Atomic stock reservation (no double-selling under concurrency)
 * - Server-authoritative pricing & payment verification
 * - Device-bound Keystore-encrypted offline card vault
 * - Audit logging without leaking sensitive card numbers or credentials
 */
class SamNetRepository(
    context: Context,
    val preferences: SessionPreferences = SessionPreferences(context),
    val vault: CryptoVault = CryptoVault(context),
    val supabaseClient: SupabaseRestClient = SupabaseRestClient(),
) {
    private val orderMutex = Mutex()
    private val failedAttemptsByScope = mutableMapOf<String, MutableList<Long>>()
    private var activeJwt: String? = null

    val isSandboxMode: Boolean get() = !supabaseClient.isConfigured
    val isSupabaseConfigured: Boolean get() = supabaseClient.isConfigured
    val isPublishableKeyActive: Boolean get() = supabaseClient.isConfigured && supabaseClient.isPublishableKeyFormat

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser.asStateFlow()

    private val _networks = MutableStateFlow<List<NetworkItem>>(emptyList())
    val networks: StateFlow<List<NetworkItem>> = _networks.asStateFlow()

    private val _packages = MutableStateFlow<List<CardPackage>>(emptyList())
    val packages: StateFlow<List<CardPackage>> = _packages.asStateFlow()

    private val _inventory = MutableStateFlow<List<InventoryCard>>(emptyList())
    val inventory: StateFlow<List<InventoryCard>> = _inventory.asStateFlow()

    private val _orders = MutableStateFlow<List<Order>>(emptyList())
    val orders: StateFlow<List<Order>> = _orders.asStateFlow()

    private val _offlineCards = MutableStateFlow<List<DeliveredCard>>(emptyList())
    val offlineCards: StateFlow<List<DeliveredCard>> = _offlineCards.asStateFlow()

    private val _notifications = MutableStateFlow<List<AppNotification>>(emptyList())
    val notifications: StateFlow<List<AppNotification>> = _notifications.asStateFlow()

    private val _customers = MutableStateFlow<List<UserProfile>>(emptyList())
    val customers: StateFlow<List<UserProfile>> = _customers.asStateFlow()

    private val _roles = MutableStateFlow<List<RoleDefinition>>(emptyList())
    val roles: StateFlow<List<RoleDefinition>> = _roles.asStateFlow()

    private val _auditLogs = MutableStateFlow<List<AuditLogEntry>>(emptyList())
    val auditLogs: StateFlow<List<AuditLogEntry>> = _auditLogs.asStateFlow()

    private val _settings = MutableStateFlow(AppSettingsConfig())
    val settings: StateFlow<AppSettingsConfig> = _settings.asStateFlow()

    private val _lastDataSyncMillis = MutableStateFlow(System.currentTimeMillis())
    val lastDataSyncMillis: StateFlow<Long> = _lastDataSyncMillis.asStateFlow()

    private val _staleDataNotice = MutableStateFlow<String?>(null)
    val staleDataNotice: StateFlow<String?> = _staleDataNotice.asStateFlow()

    // In-memory demo credentials store ONLY for clearly-flagged sandbox tests (PBKDF2-hashed, never plaintext)
    private val sandboxCustomerCredentials = mutableMapOf<String, Pair<String, String>>() // contact -> (salt, hash)
    private val staffCredentials = mutableMapOf<String, Pair<String, String>>()

    init {
        seedRoleDefinitions()
        if (isSandboxMode) {
            seedSandboxDataIfNeeded()
        } else {
            _staleDataNotice.value = "متصل ببيئة Staging عبر Supabase (بانتظار جلب الشبكات)..."
        }
    }

    private fun seedRoleDefinitions() {
        val allGrants = AdminSection.entries.flatMap { sec ->
            PermissionAction.entries.map { act -> PermissionGrant(sec, act) }
        }.toSet()

        val ownerRole = RoleDefinition(
            id = "role-owner",
            code = "owner",
            nameAr = "مالك الشبكة (صلاحيات كاملة)",
            isOwner = true,
            permissions = allGrants,
        )
        val branchSupervisorRole = RoleDefinition(
            id = "role-supervisor",
            code = "network_supervisor",
            nameAr = "مشرف شبكة",
            isOwner = false,
            permissions = setOf(
                PermissionGrant(AdminSection.DASHBOARD, PermissionAction.VIEW),
                PermissionGrant(AdminSection.NETWORKS, PermissionAction.VIEW),
                PermissionGrant(AdminSection.NETWORKS, PermissionAction.EDIT),
                PermissionGrant(AdminSection.PACKAGES, PermissionAction.VIEW),
                PermissionGrant(AdminSection.PACKAGES, PermissionAction.CREATE),
                PermissionGrant(AdminSection.PACKAGES, PermissionAction.EDIT),
                PermissionGrant(AdminSection.PACKAGES, PermissionAction.MANAGE_PRICES),
                PermissionGrant(AdminSection.INVENTORY, PermissionAction.VIEW),
                PermissionGrant(AdminSection.INVENTORY, PermissionAction.IMPORT),
                PermissionGrant(AdminSection.ORDERS, PermissionAction.VIEW),
                PermissionGrant(AdminSection.REPORTS, PermissionAction.VIEW),
                PermissionGrant(AdminSection.REPORTS, PermissionAction.EXPORT),
            ),
        )
        val supportRole = RoleDefinition(
            id = "role-support",
            code = "support_agent",
            nameAr = "دعم الطلبات والعملاء",
            isOwner = false,
            permissions = setOf(
                PermissionGrant(AdminSection.DASHBOARD, PermissionAction.VIEW),
                PermissionGrant(AdminSection.ORDERS, PermissionAction.VIEW),
                PermissionGrant(AdminSection.CUSTOMERS, PermissionAction.VIEW),
            ),
        )
        _roles.value = listOf(ownerRole, branchSupervisorRole, supportRole)
    }

    private fun seedSandboxDataIfNeeded() {
        if (_roles.value.isEmpty()) seedRoleDefinitions()
        val demoNets = listOf(
            NetworkItem(
                id = "net-sam-main",
                name = "شبكة سام نت اللاسلكية — المركزية",
                description = "التغطية الرئيسية عالية السرعة في الأحياء التجارية والسكنية (بيانات تجريبية)",
                status = EntityStatus.ACTIVE,
                useBrandLogo = true,
                primaryColorHex = "#0B63F6",
                accentColorHex = "#E2A93B",
                loginPortalUrl = "http://samnet.local/login",
                coverageNote = "متاحة 24 ساعة — سرعة فايبر",
            ),
            NetworkItem(
                id = "net-sam-north",
                name = "سام نت — قطاع الشمال",
                description = "تغطية مخصصة للجامعات والمناطق السكنية الشمالية (بيانات تجريبية)",
                status = EntityStatus.ACTIVE,
                useBrandLogo = true,
                primaryColorHex = "#1565C0",
                accentColorHex = "#E2A93B",
                loginPortalUrl = "http://north.samnet.local/login",
                coverageNote = "باقات دراسية واقتصادية",
            ),
            NetworkItem(
                id = "net-sam-south",
                name = "سام نت — قطاع الجنوب (صيانة)",
                description = "متوقفة مؤقتاً لأعمال التحديث (شبكة غير مفعّلة لا تظهر للعملاء)",
                status = EntityStatus.INACTIVE,
                useBrandLogo = true,
                primaryColorHex = "#3949AB",
                accentColorHex = "#E2A93B",
                coverageNote = "قيد الصيانة",
            ),
        )
        _networks.value = demoNets

        val demoPackages = listOf(
            CardPackage(
                id = "pkg-500mb",
                networkId = "net-sam-main",
                name = "فئة 500 ميجا — يومي (تجريبي)",
                description = "مناسبة للتصفح والرسائل السريعة لمدة 24 ساعة",
                price = 250.0,
                currency = "ر.ي",
                dataQuotaLabel = "500 MB",
                validityLabel = "24 ساعة",
                status = EntityStatus.ACTIVE,
            ),
            CardPackage(
                id = "pkg-2gb",
                networkId = "net-sam-main",
                name = "فئة 2 جيجا — أسبوعي (تجريبي)",
                description = "تصفح ومشاهدة مستقرة لمدة 7 أيام",
                price = 800.0,
                currency = "ر.ي",
                dataQuotaLabel = "2 GB",
                validityLabel = "7 أيام",
                status = EntityStatus.ACTIVE,
            ),
            CardPackage(
                id = "pkg-10gb",
                networkId = "net-sam-main",
                name = "فئة 10 جيجا — شهري (تجريبي)",
                description = "باقة شهرية للعائلات والعمل عن بُعد",
                price = 3200.0,
                currency = "ر.ي",
                dataQuotaLabel = "10 GB",
                validityLabel = "30 يوم",
                status = EntityStatus.ACTIVE,
            ),
            CardPackage(
                id = "pkg-north-3gb",
                networkId = "net-sam-north",
                name = "فئة الطالب 3 جيجا (تجريبي)",
                description = "مخصصة لطلاب القطاع الشمالي",
                price = 1000.0,
                currency = "ر.ي",
                dataQuotaLabel = "3 GB",
                validityLabel = "14 يوم",
                status = EntityStatus.ACTIVE,
            ),
            CardPackage(
                id = "pkg-north-vip",
                networkId = "net-sam-north",
                name = "فئة VIP 20 جيجا (تجريبي)",
                description = "أولوية سرعة عالية وكمية بيانات كبيرة",
                price = 5500.0,
                currency = "ر.ي",
                dataQuotaLabel = "20 GB",
                validityLabel = "30 يوم",
                status = EntityStatus.ACTIVE,
            ),
        )
        _packages.value = demoPackages

        val now = System.currentTimeMillis()
        // Notice literal leading zeros preserved in String card numbers!
        val demoCards = listOf(
            InventoryCard("card-1", "net-sam-main", "pkg-500mb", "0048192837465501", "4412", "SN-1001", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-2", "net-sam-main", "pkg-500mb", "0048192837465502", "8831", "SN-1002", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-3", "net-sam-main", "pkg-2gb", "0099123456789012", "1905", "SN-2001", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-4", "net-sam-main", "pkg-2gb", "0099123456789013", "7712", "SN-2002", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-5", "net-sam-main", "pkg-10gb", "0077001122334455", "5509", "SN-3001", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-6", "net-sam-north", "pkg-north-3gb", "0055443322110099", "3290", "SN-4001", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard("card-7", "net-sam-north", "pkg-north-vip", "0088112233445566", "6180", "SN-5001", "batch-seed", CardStatus.AVAILABLE, createdAtMillis = now - 86400_000L),
            InventoryCard(
                id = "card-sold-seed",
                networkId = "net-sam-main",
                packageId = "pkg-2gb",
                cardNumber = "0011223344556677",
                cardPin = "9042",
                serialNumber = "SN-1999",
                batchId = "batch-seed",
                status = CardStatus.SOLD,
                soldOrderId = "ord-seed-1",
                createdAtMillis = now - 172_800_000L,
                soldAtMillis = now - 7_200_000L,
            ),
        )
        _inventory.value = demoCards

        val demoCustomer = UserProfile(
            id = "cust-demo-1",
            fullName = "أحمد صالح (حساب عميل تجريبي)",
            phone = "770000001",
            email = "customer.demo@samnet.test",
            role = UserRole.CUSTOMER,
            accountStatus = AccountStatus.ACTIVE,
            createdAtMillis = now - 604_800_000L,
        )
        val demoStaffSupervisor = UserProfile(
            id = "staff-north-1",
            fullName = "سالم محمد (مشرف قطاع الشمال - تجريبي)",
            phone = "770000002",
            email = "supervisor.north@samnet.test",
            role = UserRole.STAFF,
            roleId = "role-supervisor",
            scopedNetworkId = "net-sam-north",
            accountStatus = AccountStatus.ACTIVE,
            createdAtMillis = now - 1_200_000_000L,
        )
        val demoOwner = UserProfile(
            id = "owner-sam-1",
            fullName = "مالك شبكة سام نت",
            phone = "",
            email = "owner@samnet.local",
            role = UserRole.OWNER,
            roleId = "role-owner",
            scopedNetworkId = null,
            accountStatus = AccountStatus.ACTIVE,
            createdAtMillis = now - 2_400_000_000L,
        )
        _customers.value = listOf(demoCustomer, demoStaffSupervisor, demoOwner)

        val seedDelivered = DeliveredCard(
            cardId = "card-sold-seed",
            networkId = "net-sam-main",
            networkName = "شبكة سام نت اللاسلكية — المركزية",
            packageName = "فئة 2 جيجا — أسبوعي (تجريبي)",
            cardNumber = "0011223344556677",
            cardPin = "9042",
            serialNumber = "SN-1999",
            purchasedAtMillis = now - 7_200_000L,
            orderNumber = "SAM-DEMO-1001",
        )
        _orders.value = listOf(
            Order(
                id = "ord-seed-1",
                orderNumber = "SAM-DEMO-1001",
                customerId = demoCustomer.id,
                customerName = demoCustomer.fullName,
                networkId = "net-sam-main",
                networkName = "شبكة سام نت اللاسلكية — المركزية",
                packageId = "pkg-2gb",
                packageName = "فئة 2 جيجا — أسبوعي (تجريبي)",
                quantity = 1,
                unitPrice = 800.0,
                totalAmount = 800.0,
                currency = "ر.ي",
                status = OrderStatus.COMPLETED,
                idempotencyKey = "seed-idem-1",
                paymentProvider = "kuraimi_sandbox",
                paymentReference = "KRM-DEMO-1001",
                deliveredCards = listOf(seedDelivered),
                history = listOf(
                    OrderStatusEvent(OrderStatus.PENDING_PAYMENT, now - 7_260_000L, "تم حجز الكرت بانتظار الدفع", "النظام"),
                    OrderStatusEvent(OrderStatus.PAID, now - 7_230_000L, "تم التأكيد في وضع المحاكاة الاختباري", "بوابة الكريمي (محاكاة)"),
                    OrderStatusEvent(OrderStatus.COMPLETED, now - 7_200_000L, "تم تسليم الكرت بنجاح", "النظام"),
                ),
                createdAtMillis = now - 7_260_000L,
            ),
        )

        _notifications.value = listOf(
            AppNotification(
                id = "notif-1",
                userId = demoCustomer.id,
                title = "تم تجهيز طلبك التجريبي",
                body = "الطلب SAM-DEMO-1001 مكتمل. يمكنك استعراض الكرت من قسم كروتي (دون عرض الأرقام في الإشعارات).",
                category = "order",
                createdAtMillis = now - 7_200_000L,
            ),
        )

        _auditLogs.value = listOf(
            AuditLogEntry(
                id = "aud-1",
                actorId = demoOwner.id,
                actorName = demoOwner.fullName,
                actorRole = "owner",
                section = AdminSection.INVENTORY,
                action = "تهيئة مخزون تجريبي",
                targetSummary = "8 كروت اختبارية",
                result = "نجاح",
                details = "تمت تهيئة البيئة التجريبية بأرقام اختبارية محمية (دون أرقام كاملة في السجل)",
                createdAtMillis = now - 86_400_000L,
            ),
        )
    }

    // ==================== REMOTE SUPABASE SYNC ====================

    suspend fun syncRemoteCatalog(): Result<Unit> {
        if (!supabaseClient.isConfigured) {
            return Result.success(Unit)
        }
        val netsRes = supabaseClient.fetchActiveNetworks(activeJwt)
        if (netsRes.isFailure) {
            val msg = netsRes.exceptionOrNull()?.message.orEmpty()
            _staleDataNotice.value = if (msg.contains("PGRST205") || msg.contains("404")) {
                "تم الاتصال بمشروع Supabase Staging بمفتاح sb_publishable_ بنجاح، لكن جداول قاعدة البيانات غير منشأة بعد [PGRST205]. نفّذ ملفات migrations في Supabase SQL Editor."
            } else {
                "تعذر جلب الشبكات من Supabase: $msg"
            }
            return Result.failure(IllegalStateException(_staleDataNotice.value))
        }

        val pkgsRes = supabaseClient.fetchActivePackages(activeJwt)
        if (pkgsRes.isFailure) {
            val msg = pkgsRes.exceptionOrNull()?.message.orEmpty()
            _staleDataNotice.value = "تعذر جلب الفئات من Supabase: $msg"
            return Result.failure(IllegalStateException(_staleDataNotice.value))
        }

        val netArray = netsRes.getOrThrow()
        val parsedNets = buildList {
            for (i in 0 until netArray.length()) {
                val obj = netArray.optJSONObject(i) ?: continue
                val storagePath = obj.optString("logo_storage_path").takeIf { it.isNotBlank() && it != "null" }
                val explicitUrl = obj.optString("custom_logo_url").takeIf { it.isNotBlank() && it != "null" }
                val resolvedLogoUrl = explicitUrl ?: storagePath?.let {
                    "${supabaseClient.baseUrl}/storage/v1/object/public/network-logos/${it.trimStart('/')}"
                }
                add(
                    NetworkItem(
                        id = obj.optString("id"),
                        name = obj.optString("name"),
                        description = obj.optString("description"),
                        status = parseEntityStatus(obj.optString("status", "active")),
                        customLogoUri = resolvedLogoUrl,
                        useBrandLogo = resolvedLogoUrl == null,
                        primaryColorHex = obj.optString("primary_color_hex", "#0B63F6"),
                        accentColorHex = obj.optString("accent_color_hex", "#E2A93B"),
                        loginPortalUrl = obj.optString("login_portal_url").takeIf { it != "null" }.orEmpty(),
                        coverageNote = obj.optString("coverage_note").takeIf { it != "null" }.orEmpty(),
                    ),
                )
            }
        }

        val pkgArray = pkgsRes.getOrThrow()
        val parsedPkgs = buildList {
            for (i in 0 until pkgArray.length()) {
                val obj = pkgArray.optJSONObject(i) ?: continue
                add(
                    CardPackage(
                        id = obj.optString("id"),
                        networkId = obj.optString("network_id"),
                        name = obj.optString("name"),
                        description = obj.optString("description").takeIf { it != "null" }.orEmpty(),
                        price = obj.optDouble("price", 0.0),
                        currency = obj.optString("currency", "ر.ي"),
                        dataQuotaLabel = obj.optString("data_quota_label").takeIf { it != "null" }.orEmpty(),
                        validityLabel = obj.optString("validity_label").takeIf { it != "null" }.orEmpty(),
                        status = parseEntityStatus(obj.optString("status", "active")),
                    ),
                )
            }
        }

        _networks.value = parsedNets
        _packages.value = parsedPkgs
        _lastDataSyncMillis.value = System.currentTimeMillis()
        _staleDataNotice.value = null
        return Result.success(Unit)
    }

    private fun parseEntityStatus(raw: String): EntityStatus = when (raw.lowercase()) {
        "inactive" -> EntityStatus.INACTIVE
        "archived" -> EntityStatus.ARCHIVED
        else -> EntityStatus.ACTIVE
    }

    // ==================== AUTH & SESSION ====================

    suspend fun restoreSavedSession(): UserProfile? {
        val saved = preferences.getSavedSession() ?: return null
        val (uid, token, expiresAt) = saved
        if (System.currentTimeMillis() > expiresAt) {
            preferences.clearSession()
            return null
        }

        if (supabaseClient.isConfigured && !token.startsWith("sandbox-")) {
            activeJwt = token
            val claims = decodeJwtPayload(token)
            val email = claims?.optString("email").orEmpty()
            val meta = claims?.optJSONObject("user_metadata")
            val fullName = meta?.optString("full_name").orEmpty().ifBlank { email.substringBefore("@").ifBlank { "عميل سام نت" } }
            val phone = meta?.optString("phone").orEmpty()
            // Check remote staff_assignments to see if this token belongs to an authorized admin/staff
            val staffCheck = supabaseClient.fetchMyStaffAssignments(token, uid)
            val staffRow = staffCheck.getOrNull()?.takeIf { it.length() > 0 }?.optJSONObject(0)
            val restoredProfile = if (staffRow != null) {
                val roleObj = staffRow.optJSONObject("roles")
                val isOwner = roleObj?.optBoolean("is_owner", false) == true
                UserProfile(
                    id = uid,
                    fullName = fullName,
                    phone = phone,
                    email = email,
                    role = if (isOwner) UserRole.OWNER else UserRole.STAFF,
                    roleId = staffRow.optString("role_id").takeIf { it.isNotBlank() },
                    scopedNetworkId = staffRow.optString("network_id").takeIf { it.isNotBlank() && it != "null" },
                    accountStatus = AccountStatus.ACTIVE,
                )
            } else {
                UserProfile(
                    id = uid,
                    fullName = fullName,
                    phone = phone,
                    email = email,
                    role = UserRole.CUSTOMER,
                    accountStatus = AccountStatus.ACTIVE,
                )
            }
            _currentUser.value = restoredProfile
            refreshOfflineVaultForUser(uid)
            syncRemoteCatalog()
            return restoredProfile
        }

        val user = _customers.value.firstOrNull { it.id == uid } ?: return null
        if (user.accountStatus != AccountStatus.ACTIVE) {
            preferences.clearSession()
            return null
        }
        _currentUser.value = user
        refreshOfflineVaultForUser(user.id)
        return user
    }

    suspend fun signInCustomer(contact: String, password: String): Result<UserProfile> {
        val cleanContact = contact.trim()
        if (cleanContact.isBlank() || password.length < 6) {
            return Result.failure(IllegalArgumentException("أدخل رقم الهاتف أو البريد وكلمة مرور من 6 أحرف على الأقل."))
        }
        checkRateLimit("login:$cleanContact").onFailure { return Result.failure(it) }

        if (supabaseClient.isConfigured) {
            if (!cleanContact.contains("@")) {
                return Result.failure(IllegalArgumentException("تسجيل الدخول في بيئة Supabase Staging يتطلب البريد الإلكتروني."))
            }
            val res = supabaseClient.signInWithPassword(cleanContact, password)
            if (res.isFailure) {
                recordFailedAttempt("login:$cleanContact")
                val err = res.exceptionOrNull()?.message.orEmpty()
                val friendly = when {
                    err.contains("Email not confirmed", ignoreCase = true) ->
                        "البريد الإلكتروني لم يتم تأكيده بعد؛ فعّل Confirm email من بريدك أو في إعدادات Staging."
                    else -> "تعذر تسجيل الدخول؛ تحقق من البريد الإلكتروني وكلمة المرور."
                }
                return Result.failure(IllegalArgumentException(friendly))
            }
            val json = res.getOrThrow()
            val jwt = json.optString("access_token")
            val userObj = json.optJSONObject("user")
            val uid = userObj?.optString("id").orEmpty()
            if (jwt.isBlank() || uid.isBlank()) {
                return Result.failure(IllegalStateException("لم يُرجع الخادم توكن جلسة صالحاً."))
            }
            val meta = userObj?.optJSONObject("user_metadata")
            val fullName = meta?.optString("full_name").orEmpty().ifBlank { cleanContact.substringBefore("@") }
            val phone = meta?.optString("phone").orEmpty()
            val expiresInSec = json.optLong("expires_in", 3600L)

            val profile = UserProfile(
                id = uid,
                fullName = fullName,
                phone = phone,
                email = userObj?.optString("email").orEmpty().ifBlank { cleanContact },
                role = UserRole.CUSTOMER,
                accountStatus = AccountStatus.ACTIVE,
            )
            activeJwt = jwt
            _currentUser.value = profile
            preferences.saveSession(uid, jwt, System.currentTimeMillis() + expiresInSec * 1000L)
            refreshOfflineVaultForUser(uid)
            syncRemoteCatalog()
            return Result.success(profile)
        }

        // Sandbox customer check
        val cred = sandboxCustomerCredentials[cleanContact.lowercase()]
        val existing = _customers.value.firstOrNull {
            (it.email.equals(cleanContact, ignoreCase = true) || it.phone == cleanContact) &&
                it.role == UserRole.CUSTOMER
        }

        if (cred != null) {
            if (!verifyPassword(password, cred.first, cred.second)) {
                recordFailedAttempt("login:$cleanContact")
                return Result.failure(IllegalArgumentException("بيانات الدخول غير صحيحة."))
            }
        } else if (existing == null) {
            recordFailedAttempt("login:$cleanContact")
            // Generic error message to avoid user enumeration!
            return Result.failure(IllegalArgumentException("بيانات الدخول غير صحيحة أو الحساب غير مفعّل."))
        }

        val profile = existing ?: return Result.failure(IllegalArgumentException("بيانات الدخول غير صحيحة."))
        if (profile.accountStatus == AccountStatus.SUSPENDED) {
            return Result.failure(IllegalStateException("تم تعليق هذا الحساب. تواصل مع الدعم."))
        }

        // Sync seed delivered cards to Keystore vault if vault is empty for demo customer
        if (profile.id == "cust-demo-1") {
            val seedCards = _orders.value.filter { it.customerId == profile.id }.flatMap { it.deliveredCards }
            vault.saveCardsForUser(profile.id, seedCards)
        }
        _currentUser.value = profile
        preferences.saveSession(profile.id, "sandbox-token-${profile.id}", System.currentTimeMillis() + 8 * 3600_000L)
        refreshOfflineVaultForUser(profile.id)
        return Result.success(profile)
    }

    suspend fun signInDemoCustomerQuick(): Result<UserProfile> {
        if (!isSandboxMode) {
            return Result.failure(IllegalStateException("الدخول التجريبي السريع متاح في وضع Sandbox غير المتصل فقط."))
        }
        val demo = _customers.value.first { it.id == "cust-demo-1" }
        val seedCards = _orders.value.filter { it.customerId == demo.id }.flatMap { it.deliveredCards }
        vault.saveCardsForUser(demo.id, seedCards)
        _currentUser.value = demo
        preferences.saveSession(demo.id, "sandbox-demo-customer", System.currentTimeMillis() + 8 * 3600_000L)
        refreshOfflineVaultForUser(demo.id)
        return Result.success(demo)
    }

    suspend fun registerCustomer(fullName: String, contact: String, password: String): Result<UserProfile> {
        val cleanName = fullName.trim()
        val cleanContact = contact.trim()
        if (cleanName.length < 3) {
            return Result.failure(IllegalArgumentException("يرجى إدخال الاسم الكامل (3 أحرف على الأقل)."))
        }
        val isEmail = cleanContact.contains("@") && cleanContact.contains(".")
        val isPhone = cleanContact.all { it.isDigit() || it == '+' } && cleanContact.length >= 8
        if (!isEmail && !isPhone) {
            return Result.failure(IllegalArgumentException("أدخل رقم هاتف صحيح أو بريد إلكتروني صالح."))
        }
        if (password.length < 8) {
            return Result.failure(IllegalArgumentException("كلمة المرور يجب أن لا تقل عن 8 أحرف."))
        }

        if (supabaseClient.isConfigured) {
            if (!isEmail) {
                return Result.failure(IllegalArgumentException("في بيئة Supabase Staging الحالية، يتطلب التسجيل بريداً إلكترونياً (تسجيل الهاتف معطّل في إعدادات المصادقة)."))
            }
            val signUpRes = supabaseClient.signUp(cleanContact, password, cleanName, "")
            if (signUpRes.isFailure) {
                return Result.failure(signUpRes.exceptionOrNull() ?: IllegalStateException("تعذر إنشاء الحساب في Supabase."))
            }
            val json = signUpRes.getOrThrow()
            val jwt = json.optString("access_token")
                .ifBlank { json.optJSONObject("session")?.optString("access_token").orEmpty() }
            val userObj = json.optJSONObject("user") ?: json
            val uid = userObj.optString("id")
            if (jwt.isBlank()) {
                // mailer_autoconfirm is disabled in staging -> user created in Auth, email confirmation needed before JWT session exists
                return Result.failure(
                    IllegalStateException("تم تسجيل الحساب في Supabase ($uid)، وبانتظار تأكيد البريد الإلكتروني (Confirm email) قبل تسجيل الدخول."),
                )
            }
            val expiresInSec = json.optLong("expires_in", 3600L)
            val profile = UserProfile(
                id = uid.ifBlank { "cust-${UUID.randomUUID().toString().take(8)}" },
                fullName = cleanName,
                phone = "",
                email = cleanContact,
                role = UserRole.CUSTOMER,
            )
            activeJwt = jwt
            _currentUser.value = profile
            preferences.saveSession(profile.id, jwt, System.currentTimeMillis() + expiresInSec * 1000L)
            refreshOfflineVaultForUser(profile.id)
            syncRemoteCatalog()
            return Result.success(profile)
        }

        val duplicate = _customers.value.any {
            it.email.equals(cleanContact, ignoreCase = true) || (isPhone && it.phone == cleanContact)
        }
        if (duplicate) {
            return Result.failure(IllegalArgumentException("تعذر إتمام التسجيل بالبيانات المدخلة؛ يرجى مراجعتها أو استعادة الحساب."))
        }

        val newProfile = UserProfile(
            id = "cust-${UUID.randomUUID().toString().take(8)}",
            fullName = cleanName,
            phone = if (isPhone) cleanContact else "",
            email = if (isEmail) cleanContact else "",
            role = UserRole.CUSTOMER,
        )
        sandboxCustomerCredentials[cleanContact.lowercase()] = hashPassword(password)
        _customers.value = _customers.value + newProfile
        _currentUser.value = newProfile
        preferences.saveSession(newProfile.id, "sandbox-token-${newProfile.id}", System.currentTimeMillis() + 8 * 3600_000L)
        refreshOfflineVaultForUser(newProfile.id)
        return Result.success(newProfile)
    }

    suspend fun requestAccountRecovery(contact: String): Result<String> {
        val clean = contact.trim()
        if (clean.isBlank()) {
            return Result.failure(IllegalArgumentException("أدخل البريد الإلكتروني أو رقم الهاتف."))
        }
        checkRateLimit("recover:$clean").onFailure { return Result.failure(it) }
        recordFailedAttempt("recover:$clean")
        if (supabaseClient.isConfigured && clean.contains("@")) {
            supabaseClient.requestPasswordRecovery(clean)
        }
        // Anti-enumeration response
        return Result.success("إذا كان الحساب مسجلاً لدينا، فسيتم إرسال تعليمات الاستعادة عبر القناة المعتمدة.")
    }

    suspend fun changeCustomerPassword(currentPassword: String, newPassword: String): Result<Unit> {
        val user = _currentUser.value ?: return Result.failure(IllegalStateException("لا توجد جلسة نشطة."))
        if (newPassword.length < 8) {
            return Result.failure(IllegalArgumentException("كلمة المرور الجديدة يجب أن تكون 8 أحرف على الأقل."))
        }
        val key = user.email.ifBlank { user.phone }.lowercase()
        val existing = sandboxCustomerCredentials[key]
        if (existing != null && !verifyPassword(currentPassword, existing.first, existing.second)) {
            return Result.failure(IllegalArgumentException("كلمة المرور الحالية غير صحيحة."))
        }
        sandboxCustomerCredentials[key] = hashPassword(newPassword)
        return Result.success(Unit)
    }

    suspend fun signOut() {
        activeJwt = null
        _currentUser.value = null
        _offlineCards.value = emptyList()
        preferences.clearSession()
    }

    suspend fun requestAccountDeletion(): Result<Unit> {
        val user = _currentUser.value ?: return Result.failure(IllegalStateException("لا توجد جلسة نشطة."))
        _customers.value = _customers.value.map {
            if (it.id == user.id) it.copy(accountStatus = AccountStatus.DELETE_REQUESTED) else it
        }
        vault.clearUserCards(user.id)
        signOut()
        return Result.success(Unit)
    }

    // ==================== ADMIN AUTHENTICATION (ZERO-TRUST) ====================

    suspend fun hasOwnerPasscodeClaimed(): Boolean =
        if (isSandboxMode) preferences.hasSandboxOwnerCredential() else true

    /**
     * First-run Owner setup/claim in Sandbox mode (never ships a hardcoded admin password in code).
     */
    suspend fun claimInitialOwnerPasscode(passcode: String): Result<UserProfile> {
        if (!isSandboxMode) {
            return Result.failure(IllegalStateException("في بيئة Supabase المتصلة، يُدار حساب المالك عبر مصادقة Supabase وجدول staff_assignments."))
        }
        if (passcode.length < 8) {
            return Result.failure(IllegalArgumentException("كلمة مرور المالك يجب أن لا تقل عن 8 أحرف."))
        }
        if (preferences.hasSandboxOwnerCredential()) {
            return Result.failure(IllegalStateException("تم تعيين كلمة مرور المالك مسبقاً."))
        }
        val (salt, hash) = hashPassword(passcode)
        preferences.setSandboxOwnerCredential(salt, hash)
        val owner = _customers.value.first { it.role == UserRole.OWNER }
        _currentUser.value = owner
        preferences.saveSession(owner.id, "sandbox-owner-${owner.id}", System.currentTimeMillis() + 2 * 3600_000L)
        recordAudit(owner, AdminSection.TEAM, "تفعيل دخول المالك", owner.fullName, "نجاح")
        return Result.success(owner)
    }

    suspend fun signInAdmin(identifier: String, password: String): Result<UserProfile> {
        val cleanId = identifier.trim()
        checkRateLimit("admin:$cleanId").onFailure { return Result.failure(it) }

        if (supabaseClient.isConfigured) {
            if (!cleanId.contains("@")) {
                return Result.failure(IllegalArgumentException("دخول الإدارة في بيئة Supabase يتطلب البريد الإلكتروني المعتمد."))
            }
            val res = supabaseClient.signInWithPassword(cleanId, password)
            if (res.isFailure) {
                recordFailedAttempt("admin:$cleanId")
                return Result.failure(IllegalArgumentException("رفض الخادم بيانات الدخول الإدارية."))
            }
            val json = res.getOrThrow()
            val jwt = json.optString("access_token")
            val userObj = json.optJSONObject("user")
            val uid = userObj?.optString("id").orEmpty()
            if (jwt.isBlank() || uid.isBlank()) {
                return Result.failure(IllegalStateException("لم يُرجع الخادم توكن جلسة إداري صالح."))
            }
            val staffRes = supabaseClient.fetchMyStaffAssignments(jwt, uid)
            if (staffRes.isFailure) {
                val err = staffRes.exceptionOrNull()?.message.orEmpty()
                return Result.failure(IllegalStateException("تعذر التحقق من صلاحيات الإدارة على الخادم: $err"))
            }
            val assignments = staffRes.getOrThrow()
            if (assignments.length() == 0) {
                return Result.failure(SecurityException("403: حساب العميل لا يملك صلاحية الدخول إلى لوحة الإدارة."))
            }
            val first = assignments.optJSONObject(0)
            val roleObj = first?.optJSONObject("roles")
            val isOwner = roleObj?.optBoolean("is_owner", false) == true
            val meta = userObj?.optJSONObject("user_metadata")
            val adminProfile = UserProfile(
                id = uid,
                fullName = meta?.optString("full_name").orEmpty().ifBlank { cleanId.substringBefore("@") },
                phone = meta?.optString("phone").orEmpty(),
                email = userObj?.optString("email").orEmpty().ifBlank { cleanId },
                role = if (isOwner) UserRole.OWNER else UserRole.STAFF,
                roleId = first?.optString("role_id")?.takeIf { it.isNotBlank() },
                scopedNetworkId = first?.optString("network_id")?.takeIf { it.isNotBlank() && it != "null" },
                accountStatus = AccountStatus.ACTIVE,
            )
            activeJwt = jwt
            _currentUser.value = adminProfile
            val expiresInSec = json.optLong("expires_in", 3600L)
            preferences.saveSession(uid, jwt, System.currentTimeMillis() + expiresInSec * 1000L)
            syncRemoteCatalog()
            return Result.success(adminProfile)
        }

        // Reject customer accounts explicitly
        val matchedCustomer = _customers.value.firstOrNull {
            (it.email.equals(cleanId, ignoreCase = true) || it.phone == cleanId) && it.role == UserRole.CUSTOMER
        }
        if (matchedCustomer != null) {
            recordAudit(matchedCustomer, AdminSection.TEAM, "محاولة دخول إدارة بتوكن عميل", cleanId, "مرفوض")
            return Result.failure(SecurityException("403: حساب العميل لا يملك صلاحية الدخول إلى لوحة الإدارة."))
        }

        val ownerCred = preferences.getSandboxOwnerCredential()
        val owner = _customers.value.first { it.role == UserRole.OWNER }
        if ((cleanId.equals(owner.email, ignoreCase = true) || cleanId == "owner") && ownerCred != null) {
            if (!verifyPassword(password, ownerCred.first, ownerCred.second)) {
                recordFailedAttempt("admin:$cleanId")
                recordAudit(owner, AdminSection.TEAM, "دخول إدارة بكلمة مرور خاطئة", cleanId, "فشل")
                return Result.failure(IllegalArgumentException("بيانات الدخول الإدارية غير صحيحة."))
            }
            _currentUser.value = owner
            preferences.saveSession(owner.id, "sandbox-owner-${owner.id}", System.currentTimeMillis() + 2 * 3600_000L)
            recordAudit(owner, AdminSection.TEAM, "تسجيل دخول المالك", owner.fullName, "نجاح")
            return Result.success(owner)
        }

        val staff = _customers.value.firstOrNull {
            (it.email.equals(cleanId, ignoreCase = true) || it.phone == cleanId) && it.role == UserRole.STAFF
        }
        if (staff != null) {
            if (staff.accountStatus != AccountStatus.ACTIVE) {
                return Result.failure(IllegalStateException("حساب الموظف موقوف."))
            }
            val staffCred = staffCredentials[staff.id]
            if (staffCred == null || !verifyPassword(password, staffCred.first, staffCred.second)) {
                recordFailedAttempt("admin:$cleanId")
                recordAudit(staff, AdminSection.TEAM, "دخول موظف فاشل", staff.fullName, "فشل")
                return Result.failure(IllegalArgumentException("بيانات الموظف غير صحيحة."))
            }
            _currentUser.value = staff
            preferences.saveSession(staff.id, "sandbox-staff-${staff.id}", System.currentTimeMillis() + 2 * 3600_000L)
            recordAudit(staff, AdminSection.TEAM, "تسجيل دخول موظف", staff.fullName, "نجاح")
            return Result.success(staff)
        }

        recordFailedAttempt("admin:$cleanId")
        return Result.failure(IllegalArgumentException("بيانات الدخول الإدارية غير صحيحة."))
    }

    private fun decodeJwtPayload(jwt: String): org.json.JSONObject? {
        return runCatching {
            val parts = jwt.split(".")
            if (parts.size < 2) return null
            val decoded = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            org.json.JSONObject(String(decoded, Charsets.UTF_8))
        }.getOrNull()
    }

    // ==================== RBAC & PERMISSION GUARDS ====================

    fun hasPermission(
        user: UserProfile?,
        section: AdminSection,
        action: PermissionAction,
        targetNetworkId: String? = null,
    ): Boolean {
        if (user == null || user.role == UserRole.CUSTOMER || user.accountStatus != AccountStatus.ACTIVE) {
            return false
        }
        if (user.role == UserRole.OWNER) return true
        if (user.scopedNetworkId != null && targetNetworkId != null && user.scopedNetworkId != targetNetworkId) {
            return false
        }
        val role = _roles.value.firstOrNull { it.id == user.roleId } ?: return false
        if (role.isOwner) return true
        return role.permissions.contains(PermissionGrant(section, action))
    }

    private fun requirePermission(
        section: AdminSection,
        action: PermissionAction,
        targetNetworkId: String? = null,
    ): UserProfile {
        val user = _currentUser.value
            ?: throw SecurityException("401: الجلسة غير نشطة.")
        if (user.role == UserRole.CUSTOMER) {
            recordAudit(user, section, action.arabicLabel, targetNetworkId ?: "-", "مرفوض", "توكن عميل مرفوض")
            throw SecurityException("403: مرفوض — واجهات الإدارة محظورة على حسابات العملاء.")
        }
        if (!hasPermission(user, section, action, targetNetworkId)) {
            recordAudit(user, section, action.arabicLabel, targetNetworkId ?: "-", "مرفوض", "صلاحية غير كافية")
            throw SecurityException("403: لا تملك صلاحية (${section.arabicLabel} - ${action.arabicLabel}).")
        }
        return user
    }

    // ==================== CUSTOMER FLOWS ====================

    fun getActiveNetworks(): List<NetworkItem> =
        _networks.value.filter { it.status == EntityStatus.ACTIVE }

    fun getActivePackagesForNetwork(networkId: String): List<CardPackage> {
        val net = _networks.value.firstOrNull { it.id == networkId } ?: return emptyList()
        if (net.status != EntityStatus.ACTIVE) return emptyList()
        return _packages.value.filter { it.networkId == networkId && it.status == EntityStatus.ACTIVE }
    }

    fun getAvailableCountForPackage(networkId: String, packageId: String): Int =
        _inventory.value.count {
            it.networkId == networkId && it.packageId == packageId && it.status == CardStatus.AVAILABLE
        }

    /**
     * Atomic order creation & inventory reservation.
     * Prevents selling the same card twice under concurrent calls and verifies price/stock authoritatively.
     */
    suspend fun createOrderAtomic(
        networkId: String,
        packageId: String,
        quantity: Int,
        idempotencyKey: String,
    ): Result<Order> = orderMutex.withLock {
        val user = _currentUser.value
            ?: return@withLock Result.failure(IllegalStateException("يرجى تسجيل الدخول أولاً."))
        if (user.accountStatus != AccountStatus.ACTIVE) {
            return@withLock Result.failure(IllegalStateException("الحساب غير نشط."))
        }
        if (quantity !in 1..10) {
            return@withLock Result.failure(IllegalArgumentException("الكمية المسموحة بين 1 و 10 كروت."))
        }

        // Idempotent duplicate tap protection
        val existingOrder = _orders.value.firstOrNull {
            it.idempotencyKey == idempotencyKey && it.customerId == user.id
        }
        if (existingOrder != null) {
            return@withLock Result.success(existingOrder)
        }

        val network = _networks.value.firstOrNull { it.id == networkId && it.status == EntityStatus.ACTIVE }
            ?: return@withLock Result.failure(IllegalStateException("الشبكة غير متاحة حالياً."))

        val pkg = _packages.value.firstOrNull {
            it.id == packageId && it.networkId == networkId && it.status == EntityStatus.ACTIVE
        } ?: return@withLock Result.failure(IllegalStateException("الفئة غير متاحة لهذه الشبكة."))

        if (supabaseClient.isConfigured) {
            val jwt = activeJwt ?: return@withLock Result.failure(IllegalStateException("انتهت جلسة المصادقة. أعد تسجيل الدخول."))
            val payload = org.json.JSONObject().apply {
                put("network_id", networkId)
                put("package_id", packageId)
                put("quantity", quantity)
                put("idempotency_key", idempotencyKey)
            }
            val edgeRes = supabaseClient.invokeEdgeFunction("create-order", jwt, payload)
            if (edgeRes.isFailure) {
                val err = edgeRes.exceptionOrNull()?.message.orEmpty()
                return@withLock Result.failure(
                    IllegalStateException("تعذر إنشاء الطلب عبر خادم Supabase ($err). تأكد من نشر Edge Function: create-order وتشغيل migrations."),
                )
            }
            val resp = edgeRes.getOrThrow()
            val now = System.currentTimeMillis()
            val totalAmount = resp.optDouble("amount", pkg.price * quantity)
            val order = Order(
                id = resp.optString("order_id"),
                orderNumber = resp.optString("order_number"),
                customerId = user.id,
                customerName = user.fullName,
                networkId = network.id,
                networkName = network.name,
                packageId = pkg.id,
                packageName = pkg.name,
                quantity = quantity,
                unitPrice = totalAmount / quantity.coerceAtLeast(1),
                totalAmount = totalAmount,
                currency = resp.optString("currency", pkg.currency),
                status = OrderStatus.PENDING_PAYMENT,
                idempotencyKey = idempotencyKey,
                paymentProvider = if (resp.optString("payment_mode") == "live") "kuraimi_live" else "kuraimi_sandbox",
                paymentReference = resp.optString("merchant_reference"),
                deliveredCards = emptyList(),
                history = listOf(
                    OrderStatusEvent(OrderStatus.PENDING_PAYMENT, now, "تم حجز الكروت ذرياً من الخادم بانتظار الدفع", "Supabase Edge"),
                ),
                createdAtMillis = now,
            )
            _orders.value = listOf(order) + _orders.value
            preferences.saveCheckoutDraft(null)
            return@withLock Result.success(order)
        }

        val availableCards = _inventory.value.filter {
            it.networkId == networkId && it.packageId == packageId && it.status == CardStatus.AVAILABLE
        }.take(quantity)

        if (availableCards.size < quantity) {
            return@withLock Result.failure(
                IllegalStateException("نفد المخزون المطلوب. المتوفر حالياً: ${availableCards.size} كرت."),
            )
        }

        val now = System.currentTimeMillis()
        val orderId = "ord-${UUID.randomUUID().toString().take(8)}"
        val orderNum = "SAM-${SimpleDateFormat("yyMMdd", Locale.US).format(Date(now))}-${orderId.takeLast(4).uppercase()}"
        val reservedIds = availableCards.map { it.id }.toSet()

        _inventory.value = _inventory.value.map { card ->
            if (reservedIds.contains(card.id)) {
                card.copy(status = CardStatus.RESERVED, reservedOrderId = orderId)
            } else {
                card
            }
        }

        val order = Order(
            id = orderId,
            orderNumber = orderNum,
            customerId = user.id,
            customerName = user.fullName,
            networkId = network.id,
            networkName = network.name,
            packageId = pkg.id,
            packageName = pkg.name,
            quantity = quantity,
            unitPrice = pkg.price,
            totalAmount = pkg.price * quantity,
            currency = pkg.currency,
            status = OrderStatus.PENDING_PAYMENT,
            idempotencyKey = idempotencyKey,
            paymentProvider = if (_settings.value.kuraimiMode == "live") "kuraimi_live" else "kuraimi_sandbox",
            paymentReference = "KRM-$orderNum",
            deliveredCards = emptyList(),
            history = listOf(
                OrderStatusEvent(
                    OrderStatus.PENDING_PAYMENT,
                    now,
                    "تم حجز $quantity كرت بالسعر المعتمد (${pkg.price} ${pkg.currency}) بانتظار تأكيد الدفع",
                    "الخادم",
                ),
            ),
            createdAtMillis = now,
        )
        _orders.value = listOf(order) + _orders.value
        preferences.saveCheckoutDraft(null)
        return@withLock Result.success(order)
    }

    enum class PaymentOutcome { VERIFIED_SANDBOX, FAILED, CANCELLED }

    /**
     * Simulates server-side Kuraimi verification in staging/sandbox mode ONLY.
     * NEVER delivers cards if outcome is FAILED or CANCELLED, or if server confirmation is missing.
     * Handles duplicate callbacks idempotently.
     */
    suspend fun processKuraimiVerification(
        orderId: String,
        outcome: PaymentOutcome,
    ): Result<Order> = orderMutex.withLock {
        val order = _orders.value.firstOrNull { it.id == orderId }
            ?: return@withLock Result.failure(IllegalArgumentException("الطلب غير موجود."))

        // Idempotency: duplicate notification for already completed order returns existing order cleanly
        if (order.status == OrderStatus.COMPLETED) {
            return@withLock Result.success(order)
        }
        if (order.status == OrderStatus.CANCELLED || order.status == OrderStatus.PAYMENT_FAILED) {
            return@withLock Result.failure(IllegalStateException("لا يمكن تأكيد طلب حالته ${order.status.arabicLabel}."))
        }

        if (supabaseClient.isConfigured) {
            val jwt = activeJwt ?: return@withLock Result.failure(IllegalStateException("لا توجد جلسة خادم نشطة."))
            val outcomeCode = when (outcome) {
                PaymentOutcome.VERIFIED_SANDBOX -> "verified_sandbox"
                PaymentOutcome.FAILED -> "failed"
                PaymentOutcome.CANCELLED -> "cancelled"
            }
            val payload = org.json.JSONObject().apply {
                put("order_id", orderId)
                put("merchant_reference", order.paymentReference)
                put("outcome", outcomeCode)
            }
            val edgeRes = supabaseClient.invokeEdgeFunction("verify-kuraimi-payment", jwt, payload)
            if (edgeRes.isFailure) {
                val err = edgeRes.exceptionOrNull()?.message.orEmpty()
                return@withLock Result.failure(
                    IllegalStateException("تعذر التحقق من الدفع عبر الخادم ($err). تأكد من نشر Edge Function: verify-kuraimi-payment."),
                )
            }
            val resp = edgeRes.getOrThrow()
            val statusStr = resp.optString("status", "payment_failed")
            val newStatus = when (statusStr) {
                "completed" -> OrderStatus.COMPLETED
                "cancelled" -> OrderStatus.CANCELLED
                else -> OrderStatus.PAYMENT_FAILED
            }
            val now = System.currentTimeMillis()
            val deliveredList = buildList {
                val cardsArr = resp.optJSONArray("deliveredCards")
                if (cardsArr != null) {
                    for (i in 0 until cardsArr.length()) {
                        val c = cardsArr.optJSONObject(i) ?: continue
                        add(
                            DeliveredCard(
                                cardId = c.optString("id"),
                                networkId = order.networkId,
                                networkName = order.networkName,
                                packageName = order.packageName,
                                cardNumber = c.optString("card_number"),
                                cardPin = c.optString("card_pin"),
                                serialNumber = c.optString("serial_number"),
                                purchasedAtMillis = now,
                                orderNumber = order.orderNumber,
                            ),
                        )
                    }
                }
            }
            val updatedOrder = order.copy(
                status = newStatus,
                deliveredCards = deliveredList,
                history = order.history + OrderStatusEvent(newStatus, now, "تم التحديث من خادم Supabase", "verify-kuraimi-payment"),
            )
            _orders.value = _orders.value.map { if (it.id == order.id) updatedOrder else it }
            if (deliveredList.isNotEmpty()) {
                vault.saveCardsForUser(order.customerId, deliveredList)
                if (_currentUser.value?.id == order.customerId) {
                    refreshOfflineVaultForUser(order.customerId)
                }
            }
            return@withLock Result.success(updatedOrder)
        }

        val now = System.currentTimeMillis()
        if (outcome == PaymentOutcome.FAILED || outcome == PaymentOutcome.CANCELLED) {
            val newStatus = if (outcome == PaymentOutcome.CANCELLED) OrderStatus.CANCELLED else OrderStatus.PAYMENT_FAILED
            val note = if (outcome == PaymentOutcome.CANCELLED) {
                "تم إلغاء عملية الدفع وإرجاع الكروت المحجوزة للمخزون"
            } else {
                "فشل التحقق الخادمي من الدفع — لم يتم تسليم أي كرت"
            }

            _inventory.value = _inventory.value.map { card ->
                if (card.reservedOrderId == order.id && card.status == CardStatus.RESERVED) {
                    card.copy(status = CardStatus.AVAILABLE, reservedOrderId = null)
                } else {
                    card
                }
            }

            val updatedOrder = order.copy(
                status = newStatus,
                deliveredCards = emptyList(),
                history = order.history + OrderStatusEvent(newStatus, now, note, "بوابة الكريمي (محاكاة)"),
            )
            _orders.value = _orders.value.map { if (it.id == order.id) updatedOrder else it }
            return@withLock Result.success(updatedOrder)
        }

        // Verified sandbox payment -> deliver reserved cards
        val reservedCards = _inventory.value.filter {
            it.reservedOrderId == order.id && it.status == CardStatus.RESERVED
        }
        if (reservedCards.size < order.quantity) {
            return@withLock Result.failure(IllegalStateException("تعذر إتمام التسليم؛ انتهت صلاحية حجز المخزون."))
        }

        val soldIds = reservedCards.map { it.id }.toSet()
        _inventory.value = _inventory.value.map { card ->
            if (soldIds.contains(card.id)) {
                card.copy(
                    status = CardStatus.SOLD,
                    reservedOrderId = null,
                    soldOrderId = order.id,
                    soldAtMillis = now,
                )
            } else {
                card
            }
        }

        val delivered = reservedCards.map { card ->
            DeliveredCard(
                cardId = card.id,
                networkId = order.networkId,
                networkName = order.networkName,
                packageName = order.packageName,
                cardNumber = card.cardNumber,
                cardPin = card.cardPin,
                serialNumber = card.serialNumber,
                purchasedAtMillis = now,
                orderNumber = order.orderNumber,
            )
        }

        val updatedOrder = order.copy(
            status = OrderStatus.COMPLETED,
            deliveredCards = delivered,
            history = order.history + listOf(
                OrderStatusEvent(OrderStatus.PAID, now, "تم تأكيد الدفع في وضع المحاكاة الاختباري (لا يُقبل كدفع حقيقي)", "بوابة الكريمي (محاكاة)"),
                OrderStatusEvent(OrderStatus.DELIVERING, now + 1, "جاري تجهيز وتشفير الكروت", "الخادم"),
                OrderStatusEvent(OrderStatus.COMPLETED, now + 2, "تم تسليم ${delivered.size} كرت بنجاح", "الخادم"),
            ),
        )
        _orders.value = _orders.value.map { if (it.id == order.id) updatedOrder else it }

        // Save to Keystore-encrypted offline vault
        vault.saveCardsForUser(order.customerId, delivered)
        if (_currentUser.value?.id == order.customerId) {
            refreshOfflineVaultForUser(order.customerId)
        }

        // Create safe in-app notification (NEVER expose card numbers!)
        _notifications.value = listOf(
            AppNotification(
                id = "notif-${UUID.randomUUID().toString().take(6)}",
                userId = order.customerId,
                title = "اكتمل الطلب ${order.orderNumber}",
                body = "تم تأكيد العملية وتجهيز كروتك بأمان داخل قسم كروتي.",
                category = "order",
                createdAtMillis = now,
            ),
        ) + _notifications.value

        return@withLock Result.success(updatedOrder)
    }

    suspend fun refreshOfflineVaultForUser(userId: String) {
        vault.loadCardsForUser(userId).onSuccess { cards ->
            _offlineCards.value = cards
        }
    }

    fun getOrdersForCurrentCustomer(): List<Order> {
        val uid = _currentUser.value?.id ?: return emptyList()
        return _orders.value.filter { it.customerId == uid }
    }

    fun getNotificationsForCurrentUser(): List<AppNotification> {
        val uid = _currentUser.value?.id ?: return emptyList()
        return _notifications.value.filter { it.userId == uid }
    }

    fun markNotificationRead(id: String) {
        _notifications.value = _notifications.value.map {
            if (it.id == id) it.copy(isRead = true) else it
        }
    }

    // ==================== ADMIN OPERATIONS ====================

    fun manualRefreshAdminData(): Result<Unit> = runCatching {
        requirePermission(AdminSection.DASHBOARD, PermissionAction.VIEW)
        _lastDataSyncMillis.value = System.currentTimeMillis()
        _staleDataNotice.value = null
    }

    fun saveNetwork(
        existingId: String?,
        name: String,
        description: String,
        status: EntityStatus,
        customLogoUri: String?,
        primaryColorHex: String,
        accentColorHex: String,
        loginPortalUrl: String,
        coverageNote: String,
    ): Result<NetworkItem> = runCatching {
        val action = if (existingId == null) PermissionAction.CREATE else PermissionAction.EDIT
        val actor = requirePermission(AdminSection.NETWORKS, action, existingId)
        val cleanName = name.trim()
        require(cleanName.length >= 2) { "اسم الشبكة يجب أن يكون حرفين على الأقل." }

        val saved = if (existingId == null) {
            NetworkItem(
                id = "net-${UUID.randomUUID().toString().take(8)}",
                name = cleanName,
                description = description.trim(),
                status = status,
                customLogoUri = customLogoUri,
                useBrandLogo = customLogoUri == null,
                primaryColorHex = primaryColorHex,
                accentColorHex = accentColorHex,
                loginPortalUrl = loginPortalUrl.trim(),
                coverageNote = coverageNote.trim(),
            ).also { item -> _networks.value = listOf(item) + _networks.value }
        } else {
            val prev = _networks.value.firstOrNull { it.id == existingId }
                ?: error("الشبكة غير موجودة")
            prev.copy(
                name = cleanName,
                description = description.trim(),
                status = status,
                customLogoUri = customLogoUri ?: prev.customLogoUri,
                useBrandLogo = (customLogoUri ?: prev.customLogoUri) == null,
                primaryColorHex = primaryColorHex,
                accentColorHex = accentColorHex,
                loginPortalUrl = loginPortalUrl.trim(),
                coverageNote = coverageNote.trim(),
            ).also { updated ->
                _networks.value = _networks.value.map { if (it.id == existingId) updated else it }
            }
        }
        recordAudit(actor, AdminSection.NETWORKS, if (existingId == null) "إضافة شبكة" else "تعديل شبكة", saved.name, "نجاح", "الحالة: ${saved.status.arabicLabel}", saved.id)
        saved
    }

    fun deleteNetworkIfSafe(networkId: String): Result<Unit> = runCatching {
        val actor = requirePermission(AdminSection.NETWORKS, PermissionAction.DELETE, networkId)
        val hasOrdersOrStock = _orders.value.any { it.networkId == networkId } || _inventory.value.any { it.networkId == networkId }
        if (hasOrdersOrStock) {
            error("لا يمكن حذف شبكة مرتبطة بطلبات أو مخزون حالي؛ يمكنك أرشفتها أو تعطيلها بدلاً من ذلك.")
        }
        val netName = _networks.value.firstOrNull { it.id == networkId }?.name ?: networkId
        _networks.value = _networks.value.filterNot { it.id == networkId }
        _packages.value = _packages.value.filterNot { it.networkId == networkId }
        recordAudit(actor, AdminSection.NETWORKS, "حذف شبكة", netName, "نجاح", networkId = networkId)
    }

    fun savePackage(
        existingId: String?,
        networkId: String,
        name: String,
        description: String,
        price: Double,
        dataQuotaLabel: String,
        validityLabel: String,
        status: EntityStatus,
    ): Result<CardPackage> = runCatching {
        val action = if (existingId == null) PermissionAction.CREATE else PermissionAction.EDIT
        val actor = requirePermission(AdminSection.PACKAGES, action, networkId)
        val prev = existingId?.let { id -> _packages.value.firstOrNull { it.id == id } }
        if (prev != null && prev.price != price) {
            requirePermission(AdminSection.PACKAGES, PermissionAction.MANAGE_PRICES, networkId)
        }
        require(name.trim().length >= 2) { "اسم الفئة مطلوب." }
        require(price > 0.0) { "السعر يجب أن يكون أكبر من صفر." }
        require(_networks.value.any { it.id == networkId }) { "الشبكة المختارة غير موجودة." }
        if (prev != null && prev.networkId != networkId) {
            error("يُمنع نقل فئة موجودة إلى شبكة أخرى للحفاظ على سلامة الطلبات والمخزون.")
        }

        val currency = _settings.value.currencyCode
        val saved = if (prev == null) {
            CardPackage(
                id = "pkg-${UUID.randomUUID().toString().take(8)}",
                networkId = networkId,
                name = name.trim(),
                description = description.trim(),
                price = price,
                currency = currency,
                dataQuotaLabel = dataQuotaLabel.trim(),
                validityLabel = validityLabel.trim(),
                status = status,
            ).also { pkg -> _packages.value = _packages.value + pkg }
        } else {
            prev.copy(
                name = name.trim(),
                description = description.trim(),
                price = price,
                currency = currency,
                dataQuotaLabel = dataQuotaLabel.trim(),
                validityLabel = validityLabel.trim(),
                status = status,
            ).also { updated ->
                _packages.value = _packages.value.map { if (it.id == existingId) updated else it }
            }
        }
        // Historical orders keep their snapshotted unitPrice and totalAmount automatically!
        recordAudit(actor, AdminSection.PACKAGES, if (prev == null) "إضافة فئة" else "تعديل فئة", saved.name, "نجاح", "السعر الجديد: ${saved.price} $currency (يطبق على الطلبات الجديدة فقط)", networkId)
        saved
    }

    fun previewCardSpreadsheet(
        networkId: String,
        fileName: String,
        inputStream: InputStream,
    ): Result<ImportPreviewResult> = runCatching {
        requirePermission(AdminSection.INVENTORY, PermissionAction.IMPORT, networkId)
        val existingNumbers = _inventory.value.filter { it.networkId == networkId }.map { it.cardNumber }.toSet()
        CardSpreadsheetEngine.parseAndValidate(
            fileName = fileName,
            inputStream = inputStream,
            existingNetworkCardNumbers = existingNumbers,
            requireContinuousSequence = _settings.value.requireContinuousSequenceOnImport,
        ).getOrThrow()
    }

    fun commitCardImport(
        networkId: String,
        packageId: String,
        preview: ImportPreviewResult,
    ): Result<ImportExecutionResult> = runCatching {
        val actor = requirePermission(AdminSection.INVENTORY, PermissionAction.IMPORT, networkId)
        val pkg = _packages.value.firstOrNull { it.id == packageId && it.networkId == networkId }
            ?: error("الفئة غير مرتبطة بهذه الشبكة!")

        val existingNumbers = _inventory.value.filter { it.networkId == networkId }.map { it.cardNumber }.toHashSet()
        val batchId = "batch-${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val acceptedCards = mutableListOf<InventoryCard>()
        val rejectionReasons = mutableListOf<String>()
        var rejectedCount = 0

        preview.rows.forEach { row ->
            if (!row.isValid) {
                rejectedCount++
                if (rejectionReasons.size < 10) {
                    rejectionReasons += "صف ${row.rowNumber}: ${row.rejectionReason}"
                }
            } else if (!existingNumbers.add(row.cardNumber)) {
                rejectedCount++
                if (rejectionReasons.size < 10) {
                    rejectionReasons += "صف ${row.rowNumber}: مكرر مع المخزون"
                }
            } else {
                acceptedCards += InventoryCard(
                    id = "card-${UUID.randomUUID().toString().take(8)}",
                    networkId = networkId,
                    packageId = pkg.id,
                    cardNumber = row.cardNumber,
                    cardPin = row.cardPin,
                    serialNumber = row.serialNumber,
                    batchId = batchId,
                    status = CardStatus.AVAILABLE,
                    createdAtMillis = now,
                )
            }
        }

        _inventory.value = acceptedCards + _inventory.value
        recordAudit(
            actor,
            AdminSection.INVENTORY,
            "استيراد مخزون Excel",
            "${preview.fileName} (${pkg.name})",
            "نجاح",
            "مقبول: ${acceptedCards.size} | مرفوض: $rejectedCount | فجوات: ${preview.sequenceGaps.size}",
            networkId,
        )

        ImportExecutionResult(
            acceptedCount = acceptedCards.size,
            rejectedCount = rejectedCount,
            rejectionSummary = rejectionReasons,
            sequenceGapsDetected = preview.sequenceGaps,
        )
    }

    fun exportInventoryXlsx(networkId: String): Result<ByteArray> = runCatching {
        val actor = requirePermission(AdminSection.INVENTORY, PermissionAction.EXPORT, networkId)
        val canSeeFull = actor.role == UserRole.OWNER || hasPermission(actor, AdminSection.INVENTORY, PermissionAction.EXPORT, networkId)
        val cards = _inventory.value.filter { it.networkId == networkId }
        recordAudit(actor, AdminSection.INVENTORY, "تصدير المخزون", "عدد الكروت: ${cards.size}", "نجاح", networkId = networkId)
        CardSpreadsheetEngine.buildInventoryExportXlsx(cards, includeFullNumbers = canSeeFull)
    }

    fun cancelPendingOrderByAdmin(orderId: String): Result<Order> = runCatching {
        val order = _orders.value.firstOrNull { it.id == orderId } ?: error("الطلب غير موجود")
        val actor = requirePermission(AdminSection.ORDERS, PermissionAction.EDIT, order.networkId)
        if (order.status != OrderStatus.PENDING_PAYMENT) {
            error("يمكن إلغاء الطلبات التي بانتظار الدفع فقط.")
        }
        val now = System.currentTimeMillis()
        _inventory.value = _inventory.value.map { card ->
            if (card.reservedOrderId == order.id && card.status == CardStatus.RESERVED) {
                card.copy(status = CardStatus.AVAILABLE, reservedOrderId = null)
            } else {
                card
            }
        }
        val updated = order.copy(
            status = OrderStatus.CANCELLED,
            history = order.history + OrderStatusEvent(OrderStatus.CANCELLED, now, "إلغاء إداري وإعادة المخزون", actor.fullName),
        )
        _orders.value = _orders.value.map { if (it.id == order.id) updated else it }
        recordAudit(actor, AdminSection.ORDERS, "إلغاء طلب", order.orderNumber, "نجاح", networkId = order.networkId)
        updated
    }

    fun toggleCustomerSuspension(customerId: String): Result<UserProfile> = runCatching {
        val actor = requirePermission(AdminSection.CUSTOMERS, PermissionAction.EDIT)
        val target = _customers.value.firstOrNull { it.id == customerId && it.role == UserRole.CUSTOMER }
            ?: error("العميل غير موجود")
        val newStatus = if (target.accountStatus == AccountStatus.ACTIVE) AccountStatus.SUSPENDED else AccountStatus.ACTIVE
        val updated = target.copy(accountStatus = newStatus)
        _customers.value = _customers.value.map { if (it.id == customerId) updated else it }
        recordAudit(actor, AdminSection.CUSTOMERS, "تغيير حالة عميل", target.fullName, "نجاح", "الحالة الجديدة: ${newStatus.arabicLabel}")
        updated
    }

    fun createOrUpdateStaffMember(
        existingUserId: String?,
        fullName: String,
        contact: String,
        password: String?,
        roleId: String,
        scopedNetworkId: String?,
        isActive: Boolean,
    ): Result<UserProfile> = runCatching {
        val action = if (existingUserId == null) PermissionAction.CREATE else PermissionAction.EDIT
        val actor = requirePermission(AdminSection.TEAM, action, scopedNetworkId)
        if (existingUserId == actor.id) {
            error("يُمنع على المستخدم تعديل صلاحياته أو ترقية نفسه.")
        }
        val targetRole = _roles.value.firstOrNull { it.id == roleId } ?: error("الدور غير موجود")
        if (actor.role != UserRole.OWNER) {
            if (targetRole.isOwner) error("لا يمكن لغير المالك منح دور المالك.")
            val actorRole = _roles.value.firstOrNull { it.id == actor.roleId }
            val actorPerms = actorRole?.permissions.orEmpty()
            if (!actorPerms.containsAll(targetRole.permissions)) {
                error("يُمنع منح صلاحيات أعلى مما يملكها المستخدم الحالي.")
            }
        }
        require(fullName.trim().length >= 2) { "الاسم مطلوب." }
        require(contact.trim().length >= 5) { "بيانات التواصل مطلوبة." }

        val isEmail = contact.contains("@")
        val saved = if (existingUserId == null) {
            require(!password.isNullOrBlank() && password.length >= 8) { "كلمة المرور مطلوبة (8 أحرف على الأقل)." }
            val id = "staff-${UUID.randomUUID().toString().take(8)}"
            staffCredentials[id] = hashPassword(password)
            UserProfile(
                id = id,
                fullName = fullName.trim(),
                phone = if (!isEmail) contact.trim() else "",
                email = if (isEmail) contact.trim() else "",
                role = UserRole.STAFF,
                accountStatus = if (isActive) AccountStatus.ACTIVE else AccountStatus.SUSPENDED,
                roleId = targetRole.id,
                scopedNetworkId = scopedNetworkId,
            ).also { _customers.value = _customers.value + it }
        } else {
            val prev = _customers.value.firstOrNull { it.id == existingUserId && it.role == UserRole.STAFF }
                ?: error("الموظف غير موجود")
            if (!password.isNullOrBlank()) {
                require(password.length >= 8) { "كلمة المرور يجب أن تكون 8 أحرف على الأقل." }
                staffCredentials[prev.id] = hashPassword(password)
            }
            prev.copy(
                fullName = fullName.trim(),
                phone = if (!isEmail) contact.trim() else prev.phone,
                email = if (isEmail) contact.trim() else prev.email,
                roleId = targetRole.id,
                scopedNetworkId = scopedNetworkId,
                accountStatus = if (isActive) AccountStatus.ACTIVE else AccountStatus.SUSPENDED,
            ).also { updated ->
                _customers.value = _customers.value.map { if (it.id == existingUserId) updated else it }
            }
        }
        recordAudit(actor, AdminSection.TEAM, if (existingUserId == null) "إضافة موظف" else "تعديل صلاحيات موظف", saved.fullName, "نجاح", "الدور: ${targetRole.nameAr}", scopedNetworkId)
        saved
    }

    fun updateRolePermissions(roleId: String, newPermissions: Set<PermissionGrant>): Result<RoleDefinition> = runCatching {
        val actor = requirePermission(AdminSection.TEAM, PermissionAction.EDIT)
        val role = _roles.value.firstOrNull { it.id == roleId } ?: error("الدور غير موجود")
        if (role.isOwner) error("لا يمكن تقليص صلاحيات دور المالك.")
        if (actor.role != UserRole.OWNER) {
            val actorPerms = _roles.value.firstOrNull { it.id == actor.roleId }?.permissions.orEmpty()
            if (!actorPerms.containsAll(newPermissions)) {
                error("يُمنع منح صلاحية لا يملكها المستخدم الحالي.")
            }
        }
        val added = newPermissions - role.permissions
        val removed = role.permissions - newPermissions
        val updated = role.copy(permissions = newPermissions)
        _roles.value = _roles.value.map { if (it.id == roleId) updated else it }
        recordAudit(actor, AdminSection.TEAM, "تحديث صلاحيات الدور", role.nameAr, "نجاح", "مضافة: ${added.size} | مزالة: ${removed.size}")
        updated
    }

    fun updateSettings(newConfig: AppSettingsConfig): Result<AppSettingsConfig> = runCatching {
        val actor = requirePermission(AdminSection.SETTINGS, PermissionAction.EDIT)
        require(newConfig.currencyCode.isNotBlank()) { "العملة مطلوبة." }
        _settings.value = newConfig
        // Apply currency label to future displays
        recordAudit(actor, AdminSection.SETTINGS, "تحديث الإعدادات", "إعدادات النظام والسياسات", "نجاح")
        newConfig
    }

    fun buildReport(
        period: ReportPeriod,
        customStartMillis: Long?,
        customEndMillis: Long?,
        networkFilterId: String?,
        statusFilter: OrderStatus?,
    ): Result<ReportSummary> = runCatching {
        val actor = requirePermission(AdminSection.REPORTS, PermissionAction.VIEW, networkFilterId)
        val effectiveNetworkId = actor.scopedNetworkId ?: networkFilterId
        val now = System.currentTimeMillis()
        val dayMs = 86_400_000L
        val (start, end) = when (period) {
            ReportPeriod.DAILY -> (now - dayMs) to now
            ReportPeriod.WEEKLY -> (now - 7 * dayMs) to now
            ReportPeriod.MONTHLY -> (now - 30 * dayMs) to now
            ReportPeriod.YEARLY -> (now - 365 * dayMs) to now
            ReportPeriod.CUSTOM -> (customStartMillis ?: (now - 30 * dayMs)) to (customEndMillis ?: now)
        }
        require(start <= end) { "تاريخ البداية يجب أن يكون قبل تاريخ النهاية." }

        val filteredOrders = _orders.value.filter { ord ->
            ord.createdAtMillis in start..end &&
                (effectiveNetworkId == null || ord.networkId == effectiveNetworkId) &&
                (statusFilter == null || ord.status == statusFilter)
        }

        val scopedCards = _inventory.value.filter { effectiveNetworkId == null || it.networkId == effectiveNetworkId }
        val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.US)

        val rows = filteredOrders.map { ord ->
            ReportRow(
                orderNumber = ord.orderNumber,
                dateFormatted = fmt.format(Date(ord.createdAtMillis)),
                networkName = ord.networkName,
                packageName = ord.packageName,
                quantity = ord.quantity,
                totalAmount = ord.totalAmount,
                currency = ord.currency,
                status = ord.status,
            )
        }

        ReportSummary(
            period = period,
            startDateMillis = start,
            endDateMillis = end,
            networkFilterId = effectiveNetworkId,
            statusFilter = statusFilter,
            totalOrders = filteredOrders.size,
            completedOrders = filteredOrders.count { it.status == OrderStatus.COMPLETED },
            failedOrCancelledOrders = filteredOrders.count { it.status == OrderStatus.PAYMENT_FAILED || it.status == OrderStatus.CANCELLED },
            grossRevenue = filteredOrders.filter { it.status == OrderStatus.COMPLETED }.sumOf { it.totalAmount },
            currency = _settings.value.currencyCode,
            availableStock = scopedCards.count { it.status == CardStatus.AVAILABLE },
            reservedStock = scopedCards.count { it.status == CardStatus.RESERVED },
            soldStock = scopedCards.count { it.status == CardStatus.SOLD },
            rows = rows,
            generatedAtMillis = now,
        )
    }

    // ==================== HELPERS ====================

    private fun recordAudit(
        actor: UserProfile,
        section: AdminSection,
        action: String,
        targetSummary: String,
        result: String,
        details: String = "",
        networkId: String? = null,
    ) {
        val entry = AuditLogEntry(
            id = "aud-${UUID.randomUUID().toString().take(8)}",
            actorId = actor.id,
            actorName = actor.fullName,
            actorRole = actor.role.arabicLabel,
            networkId = networkId ?: actor.scopedNetworkId,
            section = section,
            action = action,
            targetSummary = targetSummary,
            result = result,
            details = details,
            createdAtMillis = System.currentTimeMillis(),
        )
        _auditLogs.value = listOf(entry) + _auditLogs.value
    }

    private fun checkRateLimit(scope: String): Result<Unit> {
        val now = System.currentTimeMillis()
        val attempts = failedAttemptsByScope.getOrPut(scope) { mutableListOf() }
        attempts.removeAll { now - it > 60_000L }
        if (attempts.size >= 5) {
            return Result.failure(IllegalStateException("تم تجاوز عدد المحاولات المسموح. يرجى الانتظار دقيقة ثم المحاولة."))
        }
        return Result.success(Unit)
    }

    private fun recordFailedAttempt(scope: String) {
        val attempts = failedAttemptsByScope.getOrPut(scope) { mutableListOf() }
        attempts += System.currentTimeMillis()
    }

    private fun hashPassword(password: String): Pair<String, String> {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val spec = PBEKeySpec(password.toCharArray(), salt, 10_000, 256)
        val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(salt, Base64.NO_WRAP) to Base64.encodeToString(hash, Base64.NO_WRAP)
    }

    private fun verifyPassword(password: String, saltB64: String, expectedHashB64: String): Boolean {
        val salt = Base64.decode(saltB64, Base64.NO_WRAP)
        val expected = Base64.decode(expectedHashB64, Base64.NO_WRAP)
        val spec = PBEKeySpec(password.toCharArray(), salt, 10_000, 256)
        val actual = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return MessageDigest.isEqual(expected, actual)
    }
}
