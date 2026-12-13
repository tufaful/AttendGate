package com.example.feature.administration

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.database.EmployeeEntity
import com.example.core.designsystem.LocalTerminalStatusColors
import com.example.core.localization.AppLanguage
import com.example.core.localization.LocalAppLanguage
import com.example.core.localization.LocalAppStrings
import com.example.core.localization.toBengaliDigits

private data class AdminNavEntry(
    val section: AdminSection,
    val label: String,
    val icon: ImageVector,
    val subtitle: String = ""
)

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

    fun fmtNum(n: Int): String = if (isBn) toBengaliDigits(n.toString()) else n.toString()

    BackHandler {
        when {
            state.selectedEmployeeForAttendance != null -> viewModel.selectEmployeeForAttendance(null)
            showMoreSheet -> showMoreSheet = false
            state.selectedSection != AdminSection.OVERVIEW -> viewModel.selectSection(AdminSection.OVERVIEW)
            else -> {
                viewModel.logoutAdmin()
                onExitAdmin()
            }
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
        AdminNavEntry(AdminSection.ATTENDANCE, strings.navAttendance, Icons.Filled.FactCheck),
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
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.5.dp, statusColors.borderSubtle)
                ) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                        title = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = currentNav.icon,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = currentNav.label,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    state.currentAdmin?.let { admin ->
                                        Text(
                                            text = "${admin.fullName} • ${admin.role}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, statusColors.border),
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(onClick = viewModel::toggleLanguage)
                                    .testTag("admin_language_toggle_button")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp)
                                ) {
                                    Text(
                                        text = if (language == AppLanguage.ENGLISH) "বাংলা" else "EN",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            IconButton(
                                onClick = {
                                    viewModel.logoutAdmin()
                                    onExitAdmin()
                                },
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainer)
                                    .testTag("admin_exit_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = strings.signOut,
                                    tint = statusColors.warning
                                )
                            }
                        }
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    val moreSelected = state.selectedSection in setOf(
                        AdminSection.SHIFTS,
                        AdminSection.SETTINGS,
                        AdminSection.AUDIT
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, statusColors.borderSubtle)
                    ) {
                        NavigationBar(
                            containerColor = Color.Transparent,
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
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(0.5.dp, statusColors.borderSubtle),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        NavigationRail(containerColor = Color.Transparent) {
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
                    }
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
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = if (isBn) "আরও ব্যবস্থাপনা ও সেটিংস" else "Management & Configuration",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
                secondaryNavItems.forEach { item ->
                    val selected = state.selectedSection == item.section
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            else statusColors.borderSubtle
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                viewModel.selectSection(item.section)
                                showMoreSheet = false
                            }
                            .testTag("admin_tab_${item.section.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = null,
                                        tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(
                    color = statusColors.borderSubtle,
                    modifier = Modifier.padding(vertical = 4.dp)
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = statusColors.warningContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, statusColors.warning.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            showMoreSheet = false
                            viewModel.logoutAdmin()
                            onExitAdmin()
                        }
                        .testTag("admin_more_exit_button")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Logout,
                            contentDescription = null,
                            tint = statusColors.warning
                        )
                        Text(
                            text = strings.signOut,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColors.warningOnContainer
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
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
        transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(110)) },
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
