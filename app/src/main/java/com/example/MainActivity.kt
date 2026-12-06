package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoGraph
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.brand.Brand
import com.example.ui.FlowFrameViewModel
import com.example.ui.MainTab
import com.example.ui.components.FlowLogoMark
import com.example.ui.components.FlowWatermarkFooter
import com.example.ui.screens.ConvertScreen
import com.example.ui.screens.LivePlayScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.WorkflowScreen
import com.example.ui.theme.FlowAccentHorizontalGradient
import com.example.ui.theme.FlowBackground
import com.example.ui.theme.FlowBlue
import com.example.ui.theme.FlowBorder
import com.example.ui.theme.FlowFrameTheme
import com.example.ui.theme.FlowSurface
import com.example.ui.theme.FlowTextMuted
import com.example.ui.theme.FlowTextPrimary
import com.example.ui.theme.FlowViolet
import com.example.ui.theme.SpaceGroteskFamily

class MainActivity : ComponentActivity() {

    private val viewModel: FlowFrameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FlowFrameTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()

                Crossfade(targetState = state.showSplash, label = "splashCrossfade") { isSplash ->
                    if (isSplash) {
                        SplashScreen()
                    } else {
                        if (state.selectedTab != MainTab.CONVERT) {
                            BackHandler {
                                viewModel.selectTab(MainTab.CONVERT)
                            }
                        }
                        FlowFrameShell(
                            state = state,
                            viewModel = viewModel
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FlowFrameShell(
    state: com.example.ui.FlowUiState,
    viewModel: FlowFrameViewModel
) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBackground)
    ) {
        val useRail = maxWidth >= 720.dp

        if (useRail) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
            ) {
                NavigationRail(
                    containerColor = FlowSurface,
                    contentColor = FlowTextPrimary,
                    modifier = Modifier.fillMaxHeight()
                ) {
                    FlowLogoMark(size = 36.dp, modifier = Modifier.padding(vertical = 16.dp))
                    MainTab.entries.forEach { tab ->
                        val selected = state.selectedTab == tab
                        NavigationRailItem(
                            selected = selected,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { TabIcon(tab, selected) },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = FlowViolet,
                                selectedTextColor = FlowTextPrimary,
                                indicatorColor = FlowBlue.copy(alpha = 0.22f),
                                unselectedIconColor = FlowTextMuted,
                                unselectedTextColor = FlowTextMuted
                            ),
                            modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    FlowTopHeader(state)
                    Box(modifier = Modifier.weight(1f)) {
                        ActiveTabContent(state, viewModel)
                    }
                    FlowWatermarkFooter()
                }
            }
        } else {
            Scaffold(
                containerColor = FlowBackground,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    Box(modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)) {
                        FlowTopHeader(state)
                    }
                },
                bottomBar = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(FlowSurface)
                            .windowInsetsPadding(WindowInsets.navigationBars)
                    ) {
                        HorizontalDivider(color = FlowBorder, thickness = 1.dp)
                        FlowWatermarkFooter()
                        NavigationBar(
                            containerColor = FlowSurface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets(0, 0, 0, 0)
                        ) {
                            MainTab.entries.forEach { tab ->
                                val selected = state.selectedTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { viewModel.selectTab(tab) },
                                    icon = { TabIcon(tab, selected) },
                                    label = {
                                        Text(
                                            text = tab.label,
                                            style = MaterialTheme.typography.labelLarge
                                        )
                                    },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = FlowViolet,
                                        selectedTextColor = FlowTextPrimary,
                                        indicatorColor = FlowBlue.copy(alpha = 0.22f),
                                        unselectedIconColor = FlowTextMuted,
                                        unselectedTextColor = FlowTextMuted
                                    ),
                                    modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    ActiveTabContent(state, viewModel)
                }
            }
        }
    }
}

@Composable
private fun FlowTopHeader(state: com.example.ui.FlowUiState) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(FlowBackground)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FlowLogoMark(size = 30.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                text = Brand.APP_NAME,
                style = TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 21.sp,
                    brush = FlowAccentHorizontalGradient
                ),
                modifier = Modifier.weight(1f)
            )
            val hz = state.capabilities?.effectiveRefreshHz?.toInt()
            if (hz != null) {
                Text(
                    text = "${hz}Hz GPU",
                    style = MaterialTheme.typography.labelMedium,
                    color = FlowBlue
                )
            }
        }
        HorizontalDivider(color = FlowBorder, thickness = 1.dp)
    }
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean) {
    val icon = when (tab) {
        MainTab.CONVERT -> if (selected) Icons.Rounded.Speed else Icons.Outlined.Speed
        MainTab.LIVE_PLAY -> if (selected) Icons.Rounded.PlayCircle else Icons.Outlined.PlayCircle
        MainTab.WORKFLOW -> if (selected) Icons.Rounded.AutoGraph else Icons.Outlined.AutoGraph
    }
    Icon(imageVector = icon, contentDescription = tab.label)
}

@Composable
private fun ActiveTabContent(
    state: com.example.ui.FlowUiState,
    viewModel: FlowFrameViewModel
) {
    Crossfade(targetState = state.selectedTab, label = "tabCrossfade") { tab ->
        when (tab) {
            MainTab.CONVERT -> ConvertScreen(
                state = state,
                onVideoPicked = viewModel::onVideoSelected,
                onSelectPresetFps = viewModel::selectPresetFps,
                onSelectCustomFpsMode = viewModel::selectCustomFpsMode,
                onSetCustomFps = viewModel::setCustomFps,
                onSetQualityPreset = viewModel::setQualityPreset,
                onSetOutputSize = viewModel::setOutputSize,
                onSetCodec = viewModel::setCodec,
                onSetBitrateOption = viewModel::setBitrateOption,
                onToggleAllow144 = viewModel::setAllow144AnyDevice,
                onToggleBurnWatermark = viewModel::setBurnWatermark,
                onStartConversion = viewModel::startConversion,
                onCancelConversion = viewModel::cancelConversion,
                onSaveToMovies = viewModel::saveToMovies,
                onDismissError = viewModel::dismissError,
                onDismissBanner = viewModel::dismissBanner
            )
            MainTab.LIVE_PLAY -> LivePlayScreen(
                state = state,
                onVideoPicked = viewModel::onVideoSelected,
                onSetQualityPreset = viewModel::setQualityPreset
            )
            MainTab.WORKFLOW -> WorkflowScreen(
                state = state,
                onRefreshCapabilities = viewModel::refreshCapabilities,
                onToggleAllow144 = viewModel::setAllow144AnyDevice,
                onToggleBurnWatermark = viewModel::setBurnWatermark
            )
        }
    }
}
