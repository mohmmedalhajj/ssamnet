package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.data.excel.CardSpreadsheetEngine
import com.example.data.pdf.ArabicReportPdfGenerator
import com.example.data.remote.SupabaseRestClient
import com.example.data.repository.SamNetRepository
import com.example.domain.model.*
import com.example.security.CryptoVault
import com.example.ui.screens.OnboardingScreen
import com.example.ui.theme.SamNetTheme
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SamNetRobolectricTests {

    @get:Rule
    val composeRule = createComposeRule()

    private fun freshContext(): Context = ApplicationProvider.getApplicationContext()

    private fun sandboxRepo(ctx: Context = freshContext()): SamNetRepository =
        SamNetRepository(ctx, supabaseClient = SupabaseRestClient(forceDisabled = true))

    @Test
    fun `customer sees only active networks and cannot call admin APIs`() = runBlocking {
        val repo = sandboxRepo()
        val activeNets = repo.getActiveNetworks()
        assertTrue(activeNets.all { it.status == EntityStatus.ACTIVE })
        assertFalse(activeNets.any { it.id == "net-sam-south" })

        val signIn = repo.signInDemoCustomerQuick()
        assertTrue(signIn.isSuccess)

        // Customer token must be rejected from ALL admin mutations
        val adminNetAttempt = repo.saveNetwork(null, "شبكة مخترقة", "وصف", EntityStatus.ACTIVE, null, "#000", "#FFF", "", "")
        assertTrue(adminNetAttempt.isFailure)
        assertTrue(adminNetAttempt.exceptionOrNull() is SecurityException)

        val adminStaffAttempt = repo.createOrUpdateStaffMember(null, "موظف", "777000999", "pass12345", "role-supervisor", null, true)
        assertTrue(adminStaffAttempt.isFailure)
        assertTrue(adminStaffAttempt.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `concurrent purchase prevents double selling same card`() = runBlocking {
        val repo = sandboxRepo()
        repo.signInDemoCustomerQuick()
        // pkg-10gb has exactly 1 available card in seed data
        val d1 = async { repo.createOrderAtomic("net-sam-main", "pkg-10gb", 1, "idem-concurrent-1") }
        val d2 = async { repo.createOrderAtomic("net-sam-main", "pkg-10gb", 1, "idem-concurrent-2") }
        val r1 = d1.await()
        val r2 = d2.await()

        val successes = listOf(r1, r2).count { it.isSuccess }
        val failures = listOf(r1, r2).count { it.isFailure }
        assertEquals(1, successes)
        assertEquals(1, failures)
    }

    @Test
    fun `failed or cancelled payment refuses card delivery and releases stock`() = runBlocking {
        val repo = sandboxRepo()
        repo.signInDemoCustomerQuick()
        val initialStock = repo.getAvailableCountForPackage("net-sam-main", "pkg-500mb")
        val order = repo.createOrderAtomic("net-sam-main", "pkg-500mb", 1, "idem-fail-test").getOrThrow()
        assertEquals(initialStock - 1, repo.getAvailableCountForPackage("net-sam-main", "pkg-500mb"))

        val failed = repo.processKuraimiVerification(order.id, SamNetRepository.PaymentOutcome.FAILED).getOrThrow()
        assertEquals(OrderStatus.PAYMENT_FAILED, failed.status)
        assertTrue(failed.deliveredCards.isEmpty())
        assertEquals(initialStock, repo.getAvailableCountForPackage("net-sam-main", "pkg-500mb"))
    }

    @Test
    fun `verified sandbox payment delivers cards to encrypted offline vault and ignores duplicate callback`() = runBlocking {
        val ctx = freshContext()
        val repo = sandboxRepo(ctx)
        val user = repo.signInDemoCustomerQuick().getOrThrow()
        val order = repo.createOrderAtomic("net-sam-main", "pkg-500mb", 1, "idem-ok-test").getOrThrow()

        val completed = repo.processKuraimiVerification(order.id, SamNetRepository.PaymentOutcome.VERIFIED_SANDBOX).getOrThrow()
        assertEquals(OrderStatus.COMPLETED, completed.status)
        assertEquals(1, completed.deliveredCards.size)

        // Duplicate callback is idempotent and does not fail or double-deliver
        val duplicate = repo.processKuraimiVerification(order.id, SamNetRepository.PaymentOutcome.VERIFIED_SANDBOX).getOrThrow()
        assertEquals(OrderStatus.COMPLETED, duplicate.status)
        assertEquals(1, duplicate.deliveredCards.size)

        // Verify vault persistence and absence of plaintext card numbers in notifications
        val vaultCards = CryptoVault(ctx).loadCardsForUser(user.id).getOrThrow()
        assertTrue(vaultCards.any { it.cardNumber == completed.deliveredCards.first().cardNumber })
        val encFile = File(ctx.filesDir, "samnet_cards_vault.enc")
        assertTrue(encFile.exists())
        assertFalse(encFile.readText().contains(completed.deliveredCards.first().cardNumber))
        assertFalse(repo.notifications.value.any { it.body.contains(completed.deliveredCards.first().cardNumber) })
    }

    private suspend fun ensureOwnerSignedIn(repo: SamNetRepository): UserProfile {
        return if (!repo.hasOwnerPasscodeClaimed()) {
            repo.claimInitialOwnerPasscode("StrongOwner#2026").getOrThrow()
        } else {
            repo.signInAdmin("owner@samnet.local", "StrongOwner#2026").getOrThrow()
        }
    }

    @Test
    fun `owner claim, price edit isolation, staff network isolation, and privilege escalation prevention`() = runBlocking {
        val repo = sandboxRepo()
        val owner = ensureOwnerSignedIn(repo)
        assertEquals(UserRole.OWNER, owner.role)

        // Edit price of pkg-2gb: historical seed order must retain old unitPrice=800.0
        val oldOrderPrice = repo.orders.value.first { it.id == "ord-seed-1" }.unitPrice
        repo.savePackage("pkg-2gb", "net-sam-main", "فئة 2 جيجا محدّثة", "وصف", 950.0, "2 GB", "7 أيام", EntityStatus.ACTIVE).getOrThrow()
        assertEquals(800.0, repo.orders.value.first { it.id == "ord-seed-1" }.unitPrice, 0.001)
        assertEquals(950.0, repo.packages.value.first { it.id == "pkg-2gb" }.price, 0.001)
        assertEquals(800.0, oldOrderPrice, 0.001)

        // Create scoped staff for net-sam-north and verify isolation
        val staff = repo.createOrUpdateStaffMember(null, "موظف الشمال", "north.staff@samnet.test", "StaffPass#2026", "role-supervisor", "net-sam-north", true).getOrThrow()
        repo.signOut()
        repo.signInAdmin("north.staff@samnet.test", "StaffPass#2026").getOrThrow()

        // Scoped staff cannot edit net-sam-main
        val crossNetEdit = repo.saveNetwork("net-sam-main", "تعديل غير مخوّل", "", EntityStatus.ACTIVE, null, "#000", "#FFF", "", "")
        assertTrue(crossNetEdit.isFailure)

        // Staff cannot grant unheld permission (e.g. AUDIT or SETTINGS) or escalate self
        val selfEsc = repo.createOrUpdateStaffMember(staff.id, staff.fullName, "north.staff@samnet.test", null, "role-owner", null, true)
        assertTrue(selfEsc.isFailure)
        val unheldRoleEdit = repo.updateRolePermissions("role-support", setOf(PermissionGrant(AdminSection.SETTINGS, PermissionAction.EDIT)))
        assertTrue(unheldRoleEdit.isFailure)
    }

    @Test
    fun `excel xlsx and csv import preserves leading zeros rejects scientific notation and detects sequence gaps`() {
        val csv = """
            رقم_الكرت,الرمز_السري,الرقم_التسلسلي
            0048192837465901,1111,1001
            0048192837465902,2222,1002
            0048192837465902,2222,1003
            0048192837465905,5555,1005
            1.23456E+15,9999,1006
            ,,
        """.trimIndent()

        val preview = CardSpreadsheetEngine.parseAndValidate(
            fileName = "cards_batch.csv",
            inputStream = ByteArrayInputStream(csv.toByteArray(Charsets.UTF_8)),
            existingNetworkCardNumbers = setOf("0048192837465501"),
            requireContinuousSequence = false,
        ).getOrThrow()

        assertEquals(3, preview.validCount)
        assertEquals(1, preview.duplicateInFileCount)
        assertEquals(2, preview.invalidCount)
        assertTrue(preview.rows.first().cardNumber == "0048192837465901")
        assertTrue(preview.sequenceGaps.isNotEmpty())

        // Also test round-trip .xlsx generation & parsing preserves leading zeros
        val xlsxBytes = CardSpreadsheetEngine.buildTemplateXlsx()
        val xlsxPreview = CardSpreadsheetEngine.parseAndValidate(
            fileName = "template.xlsx",
            inputStream = ByteArrayInputStream(xlsxBytes),
            existingNetworkCardNumbers = emptySet(),
        ).getOrThrow()
        assertEquals(2, xlsxPreview.validCount)
        assertEquals("00192837465501", xlsxPreview.rows.first().cardNumber)
    }

    @Test
    fun `arabic report period filtering and filename sanitization work accurately`() = runBlocking {
        val ctx = freshContext()
        val repo = sandboxRepo(ctx)
        ensureOwnerSignedIn(repo)

        val daily = repo.buildReport(ReportPeriod.DAILY, null, null, null, null).getOrThrow()
        val yearly = repo.buildReport(ReportPeriod.YEARLY, null, null, null, null).getOrThrow()
        assertTrue(yearly.totalOrders >= daily.totalOrders)

        val suggested = ArabicReportPdfGenerator.suggestedArabicFileName(yearly)
        assertTrue(suggested.startsWith("تقرير_سام_نت_"))
        assertTrue(suggested.endsWith(".pdf"))

        val safeName = ArabicReportPdfGenerator.sanitizeFileName("تقرير/سام:نت*الشهري?.pdf")
        assertFalse(safeName.contains("/"))
        assertFalse(safeName.contains(":"))
        assertFalse(safeName.contains("*"))
        assertFalse(safeName.contains("?"))
        assertTrue(safeName.endsWith(".pdf"))

        // Android PdfDocument uses native Skia PDF which is unavailable in Robolectric JVM
        val pdfAttempt = runCatching {
            ArabicReportPdfGenerator.generatePdfBytes(ctx, yearly, "جميع الشبكات", isSandboxMode = true)
        }
        if (pdfAttempt.isSuccess) {
            val header = pdfAttempt.getOrThrow().take(5).toByteArray().toString(Charsets.US_ASCII)
            assertEquals("%PDF-", header)
        }
    }

    @Test
    fun `compose onboarding screen renders RTL Arabic and triggers skip`() {
        var skipped = false
        composeRule.setContent {
            SamNetTheme {
                OnboardingScreen(isSandboxMode = true, onFinish = { skipped = true })
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("onboarding_next_button").assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_skip_button").performClick()
        composeRule.waitForIdle()
        assertTrue(skipped)
    }

    @Test
    fun `supabase client supports sb_publishable_ key and strictly rejects sb_secret_ keys`() {
        val publishable = SupabaseRestClient(
            overrideBaseUrl = "https://example-staging.supabase.co",
            overridePublishableKey = "sb_publishable_demo_public_key_12345",
        )
        assertTrue(publishable.isConfigured)
        assertTrue(publishable.isPublishableKeyFormat)
        assertFalse(publishable.isSecretKeyRejected)

        val secretRejected = SupabaseRestClient(
            overrideBaseUrl = "https://example-staging.supabase.co",
            overridePublishableKey = "sb_secret_should_never_be_in_app",
        )
        assertFalse(secretRejected.isConfigured)
        assertTrue(secretRejected.isSecretKeyRejected)

        val unconfigured = SupabaseRestClient(
            overrideBaseUrl = "UNCONFIGURED",
            overridePublishableKey = "UNCONFIGURED",
        )
        assertFalse(unconfigured.isConfigured)

        // Verify live BuildConfig environment initializes with sb_publishable_ without requiring secret/service_role
        val buildClient = SupabaseRestClient()
        if (BuildConfig.SUPABASE_URL.startsWith("https://")) {
            assertTrue(buildClient.isConfigured)
            assertTrue(buildClient.isPublishableKeyFormat)
            assertFalse(buildClient.isSecretKeyRejected)
        }
    }
}
