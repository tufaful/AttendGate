package com.example

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.core.designsystem.AttendGateTheme
import com.example.core.settings.TerminalConfig
import com.example.feature.administration.AdminAuthScreen
import com.example.feature.administration.AdminShellScreen
import com.example.feature.administration.AdminViewModel
import com.example.feature.enrollment.FaceEnrollmentScreen
import com.example.feature.terminal.TerminalScreen
import com.example.feature.terminal.TerminalViewModel

object AppRoutes {
    const val TERMINAL = "terminal"
    const val ADMIN_AUTH = "admin_auth"
    const val ADMIN_CONSOLE = "admin_console"
    const val FACE_ENROLLMENT = "face_enrollment/{employeeId}"
    fun faceEnrollment(employeeId: String) = "face_enrollment/$employeeId"
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val container = (application as AttendGateApplication).container

        setContent {
            val config by container.preferencesStore.configFlow
                .collectAsStateWithLifecycle(initialValue = TerminalConfig())

            LaunchedEffect(config.keepScreenAwake) {
                if (config.keepScreenAwake) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            AttendGateTheme(language = config.language) {
                val navController = rememberNavController()
                val terminalViewModel: TerminalViewModel = viewModel(factory = TerminalViewModel.factory(container))
                val adminViewModel: AdminViewModel = viewModel(factory = AdminViewModel.factory(container))

                NavHost(
                    navController = navController,
                    startDestination = AppRoutes.TERMINAL
                ) {
                    composable(AppRoutes.TERMINAL) {
                        TerminalScreen(
                            viewModel = terminalViewModel,
                            onOpenAdmin = {
                                val target = if (adminViewModel.uiState.value.currentAdmin != null) {
                                    AppRoutes.ADMIN_CONSOLE
                                } else {
                                    AppRoutes.ADMIN_AUTH
                                }
                                navController.navigate(target) { launchSingleTop = true }
                            }
                        )
                    }

                    composable(AppRoutes.ADMIN_AUTH) {
                        AttendGateTheme(language = config.language, darkTheme = false) {
                            AdminAuthScreen(
                                viewModel = adminViewModel,
                                onBackToTerminal = { navController.popBackStack() },
                                onAuthenticated = {
                                    navController.navigate(AppRoutes.ADMIN_CONSOLE) {
                                        popUpTo(AppRoutes.ADMIN_AUTH) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                }
                            )
                        }
                    }

                    composable(AppRoutes.ADMIN_CONSOLE) {
                        val adminState by adminViewModel.uiState.collectAsStateWithLifecycle()
                        LaunchedEffect(adminState.currentAdmin) {
                            if (adminState.currentAdmin == null) {
                                navController.popBackStack(AppRoutes.TERMINAL, inclusive = false)
                            }
                        }
                        AttendGateTheme(language = config.language, darkTheme = false) {
                            AdminShellScreen(
                                viewModel = adminViewModel,
                                onExitAdmin = {
                                    terminalViewModel.refreshModelStatus()
                                    navController.popBackStack(AppRoutes.TERMINAL, inclusive = false)
                                },
                                onOpenEnrollment = { employee ->
                                    navController.navigate(AppRoutes.faceEnrollment(employee.id))
                                },
                                onStartLockTask = { enterLockTaskSafely(config.language) },
                                onStopLockTask = { exitLockTaskSafely() }
                            )
                        }
                    }

                    composable(
                        route = AppRoutes.FACE_ENROLLMENT,
                        arguments = listOf(navArgument("employeeId") { type = NavType.StringType })
                    ) { entry ->
                        val employeeId = entry.arguments?.getString("employeeId").orEmpty()
                        val adminState by adminViewModel.uiState.collectAsStateWithLifecycle()
                        val employee = adminState.employees.firstOrNull { it.id == employeeId }
                        if (employee != null && adminState.currentAdmin != null) {
                            AttendGateTheme(language = config.language, darkTheme = true) {
                                FaceEnrollmentScreen(
                                    employee = employee,
                                    adminViewModel = adminViewModel,
                                    embeddingEngine = container.faceEmbeddingEngine,
                                    onBack = {
                                        navController.popBackStack(AppRoutes.FACE_ENROLLMENT, inclusive = true)
                                    }
                                )
                            }
                        } else {
                            LaunchedEffect(Unit) {
                                navController.popBackStack(AppRoutes.FACE_ENROLLMENT, inclusive = true)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun enterLockTaskSafely(language: com.example.core.localization.AppLanguage) {
        runCatching { startLockTask() }
            .onFailure {
                val msg = if (language == com.example.core.localization.AppLanguage.BENGALI) {
                    "সাধারণ ডিভাইসে লক টাস্ক মোড উপলব্ধ নয় (Device Owner প্রয়োজন)।"
                } else {
                    "Lock Task Mode unavailable on this unmanaged device."
                }
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
            }
    }

    private fun exitLockTaskSafely() {
        runCatching { stopLockTask() }
    }
}
