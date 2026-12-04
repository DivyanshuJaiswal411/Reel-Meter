package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.navigation.ReelMeterApp
import com.example.ui.theme.ReelMeterTheme
import com.example.ui.viewmodel.AnalyticsViewModel
import com.example.ui.viewmodel.AuthViewModel
import com.example.ui.viewmodel.DashboardViewModel
import com.example.ui.viewmodel.InsightsViewModel
import com.example.ui.viewmodel.OpportunityCostViewModel
import com.example.ui.viewmodel.ReelMeterViewModel

class MainActivity : ComponentActivity() {

    private var pendingTargetRoute by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingTargetRoute = intent?.getStringExtra(EXTRA_TARGET_ROUTE)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            ReelMeterTheme {
                val viewModel: ReelMeterViewModel = viewModel()
                val authViewModel: AuthViewModel = viewModel(
                    factory = AuthViewModel.provideFactory(applicationContext)
                )
                val dashboardViewModel: DashboardViewModel = viewModel(
                    factory = DashboardViewModel.provideFactory(applicationContext)
                )
                val analyticsViewModel: AnalyticsViewModel = viewModel(
                    factory = AnalyticsViewModel.provideFactory(applicationContext)
                )
                val insightsViewModel: InsightsViewModel = viewModel(
                    factory = InsightsViewModel.provideFactory(applicationContext)
                )
                val opportunityCostViewModel: OpportunityCostViewModel = viewModel(
                    factory = OpportunityCostViewModel.provideFactory(applicationContext)
                )
                ReelMeterApp(
                    viewModel = viewModel,
                    authViewModel = authViewModel,
                    dashboardViewModel = dashboardViewModel,
                    analyticsViewModel = analyticsViewModel,
                    insightsViewModel = insightsViewModel,
                    opportunityCostViewModel = opportunityCostViewModel,
                    pendingTargetRoute = pendingTargetRoute,
                    onConsumeTargetRoute = { pendingTargetRoute = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val route = intent.getStringExtra(EXTRA_TARGET_ROUTE)
        if (!route.isNullOrBlank()) {
            pendingTargetRoute = route
        }
    }

    companion object {
        const val EXTRA_TARGET_ROUTE = "reelmeter_target_route"
        const val ROUTE_EXTRA_HOME = "home"
        const val ROUTE_EXTRA_ANALYTICS = "analytics"
        const val ROUTE_EXTRA_INSIGHTS = "insights"
        const val ROUTE_EXTRA_OPPORTUNITY = "opportunity_cost"
        const val ROUTE_EXTRA_ISLAND = "reel_island"
    }
}
