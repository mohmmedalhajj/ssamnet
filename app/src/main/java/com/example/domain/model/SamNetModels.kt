package com.example.domain.model

import kotlinx.serialization.Serializable

enum class UserRole(val arabicLabel: String) {
    CUSTOMER("عميل"),
    STAFF("موظف إدارة"),
    OWNER("مالك الشبكة"),
}

enum class AccountStatus(val arabicLabel: String) {
    ACTIVE("نشط"),
    SUSPENDED("موقوف"),
    DELETE_REQUESTED("طلب حذف"),
}

enum class EntityStatus(val arabicLabel: String) {
    ACTIVE("مفعّلة"),
    INACTIVE("معطّلة"),
    ARCHIVED("مؤرشفة"),
}

enum class AdminSection(val arabicLabel: String) {
    DASHBOARD("لوحة المتابعة"),
    NETWORKS("إدارة الشبكات"),
    PACKAGES("الفئات والأسعار"),
    INVENTORY("المخزون وExcel"),
    ORDERS("الطلبات والمدفوعات"),
    CUSTOMERS("العملاء"),
    TEAM("الفريق والصلاحيات"),
    REPORTS("التقارير وPDF"),
    SETTINGS("الإعدادات"),
    AUDIT("سجل العمليات"),
}

enum class PermissionAction(val arabicLabel: String) {
    VIEW("عرض"),
    CREATE("إضافة"),
    EDIT("تعديل"),
    DELETE("حذف"),
    IMPORT("استيراد"),
    EXPORT("تصدير"),
    MANAGE_PRICES("إدارة الأسعار"),
}

@Serializable
data class PermissionGrant(
    val section: AdminSection,
    val action: PermissionAction,
)

@Serializable
data class RoleDefinition(
    val id: String,
    val code: String,
    val nameAr: String,
    val isOwner: Boolean = false,
    val permissions: Set<PermissionGrant> = emptySet(),
)

@Serializable
data class UserProfile(
    val id: String,
    val fullName: String,
    val phone: String,
    val email: String,
    val role: UserRole,
    val accountStatus: AccountStatus = AccountStatus.ACTIVE,
    val roleId: String? = null,
    val scopedNetworkId: String? = null,
    val biometricEnabled: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class NetworkItem(
    val id: String,
    val name: String,
    val description: String,
    val status: EntityStatus = EntityStatus.ACTIVE,
    val customLogoUri: String? = null,
    val useBrandLogo: Boolean = true,
    val primaryColorHex: String = "#0B63F6",
    val accentColorHex: String = "#E2A93B",
    val loginPortalUrl: String = "",
    val playStoreUrl: String = "",
    val supportPhone: String = "",
    val supportWhatsapp: String = "",
    val coverageNote: String = "",
)

@Serializable
data class CardPackage(
    val id: String,
    val networkId: String,
    val name: String,
    val description: String,
    val price: Double,
    val currency: String = "ر.ي",
    val dataQuotaLabel: String,
    val validityLabel: String,
    val status: EntityStatus = EntityStatus.ACTIVE,
)

enum class CardStatus(val arabicLabel: String) {
    AVAILABLE("متاح"),
    RESERVED("محجوز"),
    SOLD("مباع"),
    CANCELLED("ملغى"),
}

@Serializable
data class InventoryCard(
    val id: String,
    val networkId: String,
    val packageId: String,
    val cardNumber: String,
    val cardPin: String = "",
    val serialNumber: String = "",
    val batchId: String = "",
    val status: CardStatus = CardStatus.AVAILABLE,
    val reservedOrderId: String? = null,
    val soldOrderId: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val soldAtMillis: Long? = null,
) {
    fun maskedNumber(): String {
        val clean = cardNumber.trim()
        if (clean.length <= 4) return "••••"
        val tail = clean.takeLast(4)
        return "•••• •••• $tail"
    }
}

enum class OrderStatus(val arabicLabel: String) {
    PENDING_PAYMENT("بانتظار الدفع"),
    PAID("مدفوع"),
    DELIVERING("قيد التسليم"),
    COMPLETED("مكتمل"),
    PAYMENT_FAILED("فشل الدفع"),
    CANCELLED("ملغى"),
}

@Serializable
data class OrderStatusEvent(
    val status: OrderStatus,
    val timestampMillis: Long,
    val note: String,
    val actorLabel: String,
)

@Serializable
data class DeliveredCard(
    val cardId: String,
    val networkId: String,
    val networkName: String,
    val packageName: String,
    val cardNumber: String,
    val cardPin: String = "",
    val serialNumber: String = "",
    val purchasedAtMillis: Long,
    val orderNumber: String,
) {
    fun maskedNumber(): String {
        val clean = cardNumber.trim()
        if (clean.length <= 4) return "••••"
        return "•••• •••• ${clean.takeLast(4)}"
    }
}

@Serializable
data class Order(
    val id: String,
    val orderNumber: String,
    val customerId: String,
    val customerName: String,
    val networkId: String,
    val networkName: String,
    val packageId: String,
    val packageName: String,
    val quantity: Int,
    val unitPrice: Double,
    val totalAmount: Double,
    val currency: String,
    val status: OrderStatus,
    val idempotencyKey: String,
    val paymentProvider: String,
    val paymentReference: String,
    val deliveredCards: List<DeliveredCard> = emptyList(),
    val history: List<OrderStatusEvent> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class AppNotification(
    val id: String,
    val userId: String,
    val title: String,
    val body: String,
    val category: String,
    val isRead: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class AuditLogEntry(
    val id: String,
    val actorId: String,
    val actorName: String,
    val actorRole: String,
    val networkId: String? = null,
    val section: AdminSection,
    val action: String,
    val targetSummary: String,
    val result: String,
    val details: String = "",
    val createdAtMillis: Long = System.currentTimeMillis(),
)

@Serializable
data class AppSettingsConfig(
    val currencyCode: String = "ر.ي",
    val timezoneId: String = "Asia/Aden",
    val supportPhone: String = "",
    val supportWhatsapp: String = "",
    val supportEmail: String = "",
    val termsText: String = "يُرجى إدخال نص الشروط والأحكام المعتمد من مالك الشبكة في إعدادات الإدارة قبل النشر.",
    val privacyText: String = "تُجمع فقط بيانات الحساب الأساسية (الاسم ووسيلة التواصل) لتسليم الكروت وحفظ سجل الطلبات. الكروت المحفوظة دون إنترنت تُشفّر محليًا بمفتاح الجهاز ولا تُشارك في الإشعارات.",
    val refundPolicyText: String = "يُرجى إدخال سياسة الاسترجاع المعتمدة من مالك الشبكة في إعدادات الإدارة قبل النشر.",
    val playStoreUrl: String = "",
    val kuraimiMode: String = "sandbox",
    val allowManualRetryDelivery: Boolean = false,
    val requireContinuousSequenceOnImport: Boolean = false,
)

@Serializable
data class CheckoutDraft(
    val networkId: String,
    val packageId: String,
    val quantity: Int,
    val savedAtMillis: Long = System.currentTimeMillis(),
)

data class ImportRowPreview(
    val rowNumber: Int,
    val cardNumber: String,
    val cardPin: String,
    val serialNumber: String,
    val isValid: Boolean,
    val rejectionReason: String = "",
)

data class ImportPreviewResult(
    val fileName: String,
    val rows: List<ImportRowPreview>,
    val validCount: Int,
    val duplicateInFileCount: Int,
    val duplicateInInventoryCount: Int,
    val invalidCount: Int,
    val sequenceGaps: List<String>,
)

data class ImportExecutionResult(
    val acceptedCount: Int,
    val rejectedCount: Int,
    val rejectionSummary: List<String>,
    val sequenceGapsDetected: List<String>,
)

enum class ReportPeriod(val arabicLabel: String) {
    DAILY("يومي"),
    WEEKLY("أسبوعي"),
    MONTHLY("شهري"),
    YEARLY("سنوي"),
    CUSTOM("فترة مخصصة"),
}

data class ReportRow(
    val orderNumber: String,
    val dateFormatted: String,
    val networkName: String,
    val packageName: String,
    val quantity: Int,
    val totalAmount: Double,
    val currency: String,
    val status: OrderStatus,
)

data class ReportSummary(
    val period: ReportPeriod,
    val startDateMillis: Long,
    val endDateMillis: Long,
    val networkFilterId: String?,
    val statusFilter: OrderStatus?,
    val totalOrders: Int,
    val completedOrders: Int,
    val failedOrCancelledOrders: Int,
    val grossRevenue: Double,
    val currency: String,
    val availableStock: Int,
    val reservedStock: Int,
    val soldStock: Int,
    val rows: List<ReportRow>,
    val generatedAtMillis: Long,
)
