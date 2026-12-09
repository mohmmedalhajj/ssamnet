package com.example

import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.domain.model.CardStatus
import com.example.domain.model.UserRole
import com.example.ui.AppDestination
import com.example.ui.SamNetViewModel
import com.example.ui.screens.*
import com.example.ui.theme.SamNetTheme

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val viewModel: SamNetViewModel = viewModel()
            SamNetApp(viewModel = viewModel)
        }
    }
}

@Composable
fun SamNetApp(viewModel: SamNetViewModel) {
    val darkTheme by viewModel.darkTheme.collectAsState()
    val destination by viewModel.destination.collectAsState()
    val currentUser by viewModel.currentUser.collectAsState()
    val networks by viewModel.networks.collectAsState()
    val packages by viewModel.packages.collectAsState()
    val inventory by viewModel.inventory.collectAsState()
    val orders by viewModel.orders.collectAsState()
    val offlineCards by viewModel.offlineCards.collectAsState()
    val notifications by viewModel.notifications.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val selectedNetworkId by viewModel.selectedNetworkId.collectAsState()
    val selectedPackageId by viewModel.selectedPackageId.collectAsState()
    val checkoutQuantity by viewModel.checkoutQuantity.collectAsState()
    val activeOrder by viewModel.activeOrder.collectAsState()
    val isBusy by viewModel.isBusy.collectAsState()
    val statusMessage by viewModel.statusMessage.collectAsState()
    val ownerPasscodeClaimed by viewModel.ownerPasscodeClaimed.collectAsState()
    val biometricOptedInUserId by viewModel.biometricOptedInUserId.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMessage) {
        statusMessage?.let { (msg, _) ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearMessage()
        }
    }

    // BackHandler on all secondary screens so system back returns inside the app properly
    BackHandler(
        enabled = destination in setOf(
            AppDestination.NETWORK_DETAIL,
            AppDestination.CHECKOUT,
            AppDestination.CUSTOMER_ORDERS,
            AppDestination.CUSTOMER_CARDS,
            AppDestination.CUSTOMER_SETTINGS,
            AppDestination.ADMIN_AUTH,
        ),
    ) {
        viewModel.handleBackFromSecondary()
    }

    SamNetTheme(darkTheme = darkTheme) {
        val showCustomerBottomNav = destination in setOf(
            AppDestination.CUSTOMER_HOME,
            AppDestination.CUSTOMER_ORDERS,
            AppDestination.CUSTOMER_CARDS,
            AppDestination.CUSTOMER_SETTINGS,
        )

        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (showCustomerBottomNav) {
                    CustomerBottomBar(
                        destination = destination,
                        onNavigate = viewModel::navigateTo,
                    )
                }
            },
        ) { innerPadding ->
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                val contentModifier = if (maxWidth > 720.dp) {
                    Modifier.widthIn(max = 860.dp).align(Alignment.TopCenter).fillMaxSize()
                } else {
                    Modifier.fillMaxSize()
                }

                Box(modifier = contentModifier) {
                    when (destination) {
                        AppDestination.SPLASH -> SplashScreen()

                        AppDestination.ONBOARDING -> OnboardingScreen(
                            isSandboxMode = viewModel.repository.isSandboxMode,
                            onFinish = viewModel::completeOnboarding,
                        )

                        AppDestination.CUSTOMER_AUTH -> CustomerAuthScreen(
                            isSandboxMode = viewModel.repository.isSandboxMode,
                            isBusy = isBusy,
                            settings = settings,
                            biometricOptedIn = biometricOptedInUserId != null,
                            onSignIn = viewModel::signInCustomer,
                            onQuickDemoCustomer = viewModel::signInDemoCustomerQuick,
                            onRegister = viewModel::registerCustomer,
                            onRecover = viewModel::recoverAccount,
                            onBiometricSuccess = viewModel::completeBiometricQuickUnlock,
                            onBiometricMessage = viewModel::showMessage,
                            onSecretLogoTap = viewModel::onSecretAdminLogoTap,
                        )

                        AppDestination.CUSTOMER_HOME -> {
                            val unread = notifications.count {
                                it.userId == currentUser?.id && !it.isRead
                            }
                            val staleNotice by viewModel.staleNotice.collectAsState()
                            CustomerHomeScreen(
                                isSandboxMode = viewModel.repository.isSandboxMode,
                                user = currentUser,
                                networks = networks,
                                packages = packages,
                                inventory = inventory,
                                unreadNotificationsCount = unread,
                                staleNotice = staleNotice,
                                onRefreshCatalog = viewModel::refreshCustomerCatalog,
                                onOpenNetwork = viewModel::openNetwork,
                                onOpenNotifications = { viewModel.navigateTo(AppDestination.CUSTOMER_SETTINGS) },
                                onSecretLogoTap = viewModel::onSecretAdminLogoTap,
                            )
                        }

                        AppDestination.NETWORK_DETAIL -> {
                            val net = networks.firstOrNull { it.id == selectedNetworkId }
                            NetworkDetailScreen(
                                network = net,
                                packages = packages,
                                inventory = inventory,
                                settings = settings,
                                onBack = { viewModel.navigateTo(AppDestination.CUSTOMER_HOME) },
                                onBuyPackage = viewModel::startCheckout,
                            )
                        }

                        AppDestination.CHECKOUT -> {
                            val net = networks.firstOrNull { it.id == selectedNetworkId }
                            val pkg = packages.firstOrNull { it.id == selectedPackageId }
                            val stock = if (net != null && pkg != null) {
                                inventory.count {
                                    it.networkId == net.id && it.packageId == pkg.id && it.status == CardStatus.AVAILABLE
                                }
                            } else {
                                0
                            }
                            CheckoutScreen(
                                isSandboxMode = viewModel.repository.isSandboxMode,
                                network = net,
                                pkg = pkg,
                                availableStock = stock,
                                quantity = checkoutQuantity,
                                activeOrder = activeOrder,
                                isBusy = isBusy,
                                onQuantityChange = viewModel::updateCheckoutQuantity,
                                onCreateOrder = viewModel::submitOrderForPayment,
                                onSimulateKuraimiOutcome = viewModel::verifyKuraimiSandboxOutcome,
                                onCopyCard = viewModel::copyCardNumberExplicitly,
                                onBack = { viewModel.navigateTo(AppDestination.NETWORK_DETAIL) },
                                onGoToCards = { viewModel.navigateTo(AppDestination.CUSTOMER_CARDS) },
                            )
                        }

                        AppDestination.CUSTOMER_ORDERS -> {
                            val myOrders = orders.filter { it.customerId == currentUser?.id }
                            CustomerOrdersScreen(
                                orders = myOrders,
                                onCopyCard = viewModel::copyCardNumberExplicitly,
                            )
                        }

                        AppDestination.CUSTOMER_CARDS -> CustomerCardsScreen(
                            offlineCards = offlineCards,
                            biometricOptedIn = biometricOptedInUserId == currentUser?.id && currentUser != null,
                            onCopyCard = viewModel::copyCardNumberExplicitly,
                            onBiometricError = { msg -> viewModel.showMessage(msg, true) },
                        )

                        AppDestination.CUSTOMER_SETTINGS -> {
                            val myNotifs = notifications.filter { it.userId == currentUser?.id }
                            CustomerSettingsScreen(
                                user = currentUser,
                                notifications = myNotifs,
                                settings = settings,
                                darkTheme = darkTheme,
                                biometricOptedIn = biometricOptedInUserId == currentUser?.id && currentUser != null,
                                onToggleTheme = viewModel::toggleTheme,
                                onSetBiometric = viewModel::setBiometricOptIn,
                                onMarkNotificationRead = viewModel::markNotificationRead,
                                onChangePassword = viewModel::changePassword,
                                onSignOut = viewModel::signOut,
                                onDeleteAccount = viewModel::deleteAccount,
                                onMessage = viewModel::showMessage,
                            )
                        }

                        AppDestination.ADMIN_AUTH -> AdminAuthScreen(
                            isSandboxMode = viewModel.repository.isSandboxMode,
                            ownerPasscodeClaimed = ownerPasscodeClaimed,
                            isBusy = isBusy,
                            onClaimOwnerPasscode = viewModel::claimInitialOwnerPasscode,
                            onSignInAdmin = viewModel::signInAdmin,
                            onBack = { viewModel.handleBackFromSecondary() },
                        )

                        AppDestination.ADMIN_PANEL -> {
                            val adminUser = currentUser
                            if (adminUser == null || adminUser.role == UserRole.CUSTOMER) {
                                viewModel.navigateTo(AppDestination.ADMIN_AUTH)
                            } else {
                                AdminPanelShell(
                                    viewModel = viewModel,
                                    user = adminUser,
                                    onExitToCustomerMode = viewModel::signOut,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CustomerBottomBar(
    destination: AppDestination,
    onNavigate: (AppDestination) -> Unit,
) {
    NavigationBar {
        NavigationBarItem(
            selected = destination == AppDestination.CUSTOMER_HOME,
            onClick = { onNavigate(AppDestination.CUSTOMER_HOME) },
            icon = { Icon(Icons.Filled.Wifi, contentDescription = null) },
            label = { Text("الشبكات") },
            modifier = Modifier.testTag("nav_home"),
        )
        NavigationBarItem(
            selected = destination == AppDestination.CUSTOMER_ORDERS,
            onClick = { onNavigate(AppDestination.CUSTOMER_ORDERS) },
            icon = { Icon(Icons.AutoMirrored.Filled.ReceiptLong, contentDescription = null) },
            label = { Text("طلباتي") },
            modifier = Modifier.testTag("nav_orders"),
        )
        NavigationBarItem(
            selected = destination == AppDestination.CUSTOMER_CARDS,
            onClick = { onNavigate(AppDestination.CUSTOMER_CARDS) },
            icon = { Icon(Icons.Filled.CreditCard, contentDescription = null) },
            label = { Text("كروتي") },
            modifier = Modifier.testTag("nav_cards"),
        )
        NavigationBarItem(
            selected = destination == AppDestination.CUSTOMER_SETTINGS,
            onClick = { onNavigate(AppDestination.CUSTOMER_SETTINGS) },
            icon = { Icon(Icons.Filled.Tune, contentDescription = null) },
            label = { Text("المزيد") },
            modifier = Modifier.testTag("nav_settings"),
        )
    }
}
