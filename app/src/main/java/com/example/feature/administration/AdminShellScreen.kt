package com.example.feature.administration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.database.EmployeeEntity
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.formatLocalizedAdminRole
import com.example.core.localization.toBengaliDigits
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminShellScreen(
    viewModel: AdminViewModel,
    onExitAdmin: () -> Unit,
    onOpenEnrollment: (EmployeeEntity) -> Unit,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val language = LocalAppLanguage.current
    val isBn = language == AppLanguage.BENGALI
    val statusColors = LocalTerminalStatusColors.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showExitConfirm by remember { mutableStateOf(false) }

    fun fmtNum(n: Int): String = if (isBn) toBengaliDigits(n.toString()) else n.toString()

    BackHandler {
        when {
            state.selectedEmployeeForAttendance != null -> viewModel.selectEmployeeForAttendance(null)
            showMoreSheet -> showMoreSheet = false
            showExitConfirm -> showExitConfirm = false
            state.selectedSection != AdminSection.OVERVIEW -> viewModel.selectSection(AdminSection.OVERVIEW)
            else -> showExitConfirm = true
        }
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    LaunchedEffect(state.currentAdmin?.id, state.config.adminSessionTimeoutMinutes) {
        if (state.currentAdmin == null) return@LaunchedEffect
        viewModel.recordAdminInteraction()
        while (true) {
            delay(10_000L)
            if (viewModel.isSessionTimedOut()) {
                viewModel.logoutAdmin(timedOut = true)
                onExitAdmin()
                break
            }
        }
    }

    val primaryNavItems = listOf(
        AdminNavEntry(AdminSection.OVERVIEW, strings.navOverview, Icons.Filled.Dashboard),
        AdminNavEntry(AdminSection.EMPLOYEES, strings.navEmployees, Icons.Filled.People),
        AdminNavEntry(AdminSection.ATTENDANCE, strings.navAttendance, Icons.AutoMirrored.Filled.FactCheck),
        AdminNavEntry(AdminSection.REPORTS, strings.navReports, Icons.Filled.Assessment)
    )
    val secondaryNavItems = listOf(
        AdminNavEntry(
            section = AdminSection.SHIFTS,
            label = strings.navShifts,
            icon = Icons.Filled.AccessTime,
            subtitle = if (isBn) "${fmtNum(state.shifts.size)}টি শিফট" else "${state.shifts.size} shift schedule(s)"
        ),
        AdminNavEntry(
            section = AdminSection.SETTINGS,
            label = strings.navSettings,
            icon = Icons.Filled.Settings,
            subtitle = if (isBn) "টার্মিনাল, বায়োমেট্রিক ও ভয়েস নীতি" else "Terminal, biometric & voice policies"
        ),
        AdminNavEntry(
            section = AdminSection.AUDIT,
            label = strings.navAudit,
            icon = Icons.Filled.History,
            subtitle = if (isBn) "${fmtNum(state.auditLogs.size)}টি অডিট লগ" else "${state.auditLogs.size} audit trail event(s)"
        )
    )
    val allNavItems = primaryNavItems + secondaryNavItems
    val currentNav = allNavItems.first { it.section == state.selectedSection }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        viewModel.recordAdminInteraction()
                    }
                }
            }
    ) {
        val useRail = maxWidth >= 760.dp

        if (state.selectedEmployeeForAttendance != null) {
            EmployeeAttendanceDetailScreen(
                employee = state.selectedEmployeeForAttendance!!,
                punches = state.selectedEmployeeAttendance,
                timezone = state.config.organizationTimezone,
                onBack = { viewModel.selectEmployeeForAttendance(null) }
            )
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                titleContentColor = MaterialTheme.colorScheme.onSurface
                            ),
                            title = {
                                Column {
                                    Text(
                                        text = currentNav.label,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    state.currentAdmin?.let { admin ->
                                        Text(
                                            text = "${admin.fullName} • ${formatLocalizedAdminRole(admin.role, language)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            },
                            actions = {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable(onClick = viewModel::toggleLanguage)
                                        .padding(horizontal = 12.dp)
                                        .testTag("admin_language_toggle_button")
                                ) {
                                    Text(
                                        text = if (language == AppLanguage.ENGLISH) "বাংলা" else "EN",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Spacer(Modifier.width(2.dp))
                                IconButton(
                                    onClick = {
                                        viewModel.logoutAdmin()
                                        onExitAdmin()
                                    },
                                    modifier = Modifier.testTag("admin_exit_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Logout,
                                        contentDescription = strings.signOut,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        )
                        HorizontalDivider(color = statusColors.borderSubtle)
                    }
                },
                bottomBar = {
                    if (!useRail) {
                        val moreSelected = state.selectedSection in setOf(
                            AdminSection.SHIFTS,
                            AdminSection.SETTINGS,
                            AdminSection.AUDIT
                        )
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = statusColors.borderSubtle)
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surface,
                                windowInsets = WindowInsets.navigationBars,
                                tonalElevation = 0.dp
                            ) {
                                primaryNavItems.forEach { item ->
                                    NavigationBarItem(
                                        selected = state.selectedSection == item.section,
                                        onClick = { viewModel.selectSection(item.section) },
                                        icon = { Icon(item.icon, contentDescription = item.label) },
                                        label = {
                                            Text(
                                                text = item.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("admin_tab_${item.section.name.lowercase()}")
                                    )
                                }
                                NavigationBarItem(
                                    selected = moreSelected,
                                    onClick = { showMoreSheet = true },
                                    icon = {
                                        Icon(
                                            imageVector = Icons.Filled.Apps,
                                            contentDescription = if (isBn) "আরও" else "More"
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = if (isBn) "আরও" else "More",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("admin_tab_more")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                if (useRail) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .navigationBarsPadding()
                    ) {
                        NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                            Spacer(Modifier.height(8.dp))
                            allNavItems.forEach { item ->
                                NavigationRailItem(
                                    selected = state.selectedSection == item.section,
                                    onClick = { viewModel.selectSection(item.section) },
                                    icon = { Icon(item.icon, contentDescription = item.label) },
                                    label = { Text(item.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    colors = NavigationRailItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    modifier = Modifier.testTag("admin_tab_${item.section.name.lowercase()}")
                                )
                            }
                        }
                        VerticalDivider(color = statusColors.borderSubtle)
                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                            AdminSectionContent(
                                state = state,
                                viewModel = viewModel,
                                onOpenEnrollment = onOpenEnrollment,
                                onStartLockTask = onStartLockTask,
                                onStopLockTask = onStopLockTask
                            )
                        }
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        AdminSectionContent(
                            state = state,
                            viewModel = viewModel,
                            onOpenEnrollment = onOpenEnrollment,
                            onStartLockTask = onStartLockTask,
                            onStopLockTask = onStopLockTask
                        )
                    }
                }
            }
        }
    }

    if (showMoreSheet) {
        AdminMoreBottomSheet(
            isBn = isBn,
            selectedSection = state.selectedSection,
            secondaryNavItems = secondaryNavItems,
            onDismiss = { showMoreSheet = false },
            onSelectSection = viewModel::selectSection,
            onExitAdmin = {
                viewModel.logoutAdmin()
                onExitAdmin()
            }
        )
    }

    if (showExitConfirm) {
        ConfirmActionDialog(
            title = strings.exitAdminConfirmTitle,
            body = strings.exitAdminConfirmBody,
            confirmLabel = strings.signOut,
            icon = Icons.AutoMirrored.Filled.Logout,
            accentColor = statusColors.warning,
            confirmContentColor = MaterialTheme.colorScheme.onTertiary,
            onConfirm = {
                showExitConfirm = false
                viewModel.logoutAdmin()
                onExitAdmin()
            },
            onDismiss = { showExitConfirm = false }
        )
    }
}

@Composable
private fun AdminSectionContent(
    state: AdminUiState,
    viewModel: AdminViewModel,
    onOpenEnrollment: (EmployeeEntity) -> Unit,
    onStartLockTask: () -> Unit,
    onStopLockTask: () -> Unit
) {
    AnimatedContent(
        targetState = state.selectedSection,
        transitionSpec = { fadeIn(tween(140)) togetherWith fadeOut(tween(100)) },
        label = "admin_section_transition"
    ) { section ->
        when (section) {
            AdminSection.OVERVIEW -> OverviewTab(state, viewModel)
            AdminSection.EMPLOYEES -> EmployeesTab(state, viewModel, onOpenEnrollment, onSelectEmployee = { viewModel.selectEmployeeForAttendance(it) })
            AdminSection.ATTENDANCE -> AttendanceTab(state, viewModel)
            AdminSection.REPORTS -> ReportsTab(state, viewModel)
            AdminSection.SHIFTS -> ShiftsTab(state, viewModel)
            AdminSection.SETTINGS -> SettingsTab(state, viewModel, onStartLockTask, onStopLockTask)
            AdminSection.AUDIT -> AuditTab(state)
        }
    }
}
