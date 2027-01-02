package com.umfluten.lighttimeclouds.config

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.umfluten.lighttimeclouds.R
import com.umfluten.lighttimeclouds.data.DisplayMode
import com.umfluten.lighttimeclouds.data.WidgetSettings
import com.umfluten.lighttimeclouds.widget.ClockWidgetProvider
import com.umfluten.lighttimeclouds.widget.WidgetIds
import kotlinx.coroutines.launch

/**
 * Entry point of the config UI: edits [initialWidgetId] directly, or - when opened from the
 * launcher icon - the template (no widget placed), the only widget, or one picked from a list.
 * With [startOnSettings] the editor opens on its settings instead of the first tab.
 */
@Composable
fun ConfigRoot(initialWidgetId: Int, startOnSettings: Boolean, onFinishedWithResult: (Int) -> Unit) {
    val context = LocalContext.current
    ConfigTheme {
        if (initialWidgetId != WidgetIds.NO_WIDGET_ID) {
            WidgetEditorScreen(widgetId = initialWidgetId, startOnSettings, onDone = { onFinishedWithResult(initialWidgetId) })
        } else {
            var chosenWidgetId by rememberSaveable { mutableStateOf<Int?>(null) }
            val activeIds = remember { WidgetIds.activeWidgetIds(context).toList() }
            val editId = chosenWidgetId?.takeIf { it in activeIds } ?: when (activeIds.size) {
                0 -> WidgetSettings.DEFAULT_WIDGET_ID
                1 -> activeIds.first()
                else -> null
            }
            if (editId != null) {
                WidgetEditorScreen(widgetId = editId, startOnSettings = false, onDone = { onFinishedWithResult(editId) })
            } else {
                WidgetPickerScreen(widgetIds = activeIds, onPicked = { chosenWidgetId = it })
            }
        }
    }
}

@Composable
private fun WidgetPickerScreen(widgetIds: List<Int>, onPicked: (Int) -> Unit) {
    val context = LocalContext.current
    var settingsById by remember { mutableStateOf<Map<Int, WidgetSettings>>(emptyMap()) }
    LaunchedEffect(widgetIds) {
        settingsById = widgetIds.associateWith { ClockWidgetProvider.effectiveSettings(context, it) }
    }
    ConfigScaffold(subtitle = stringResource(R.string.picker_subtitle), actions = { AppMenu() }) { padding ->
        LazyColumn(contentPadding = padding) {
            items(widgetIds) { id ->
                val settings = settingsById[id]
                ListItem(
                    onClick = { onPicked(id) },
                    supportingContent = settings?.let { s ->
                        {
                            val mode = stringResource(
                                if (s.displayMode == DisplayMode.TWELVE_HOUR) R.string.picker_display_mode_12h else R.string.picker_display_mode_24h,
                            )
                            Text("${s.place.zone.id} · $mode")
                        }
                    },
                ) { Text(settings?.place?.name ?: stringResource(R.string.picker_widget_fallback, id)) }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun WidgetEditorScreen(widgetId: Int, startOnSettings: Boolean, onDone: () -> Unit) {
    val application = LocalContext.current.applicationContext as Application
    // Keyed by widget: the view model outlives a rotation, and must not serve another widget picked after it.
    val viewModel: ConfigViewModel = viewModel(key = "widget_$widgetId", factory = ConfigViewModel.Factory(application, widgetId))
    val loaded by viewModel.settings.collectAsState()
    val settings = loaded
    val subtitle = stringResource(
        if (widgetId == WidgetSettings.DEFAULT_WIDGET_ID) R.string.editor_subtitle_template else R.string.editor_subtitle_widget,
    )

    if (settings == null) {
        ConfigScaffold(subtitle = subtitle) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        return
    }

    // Tabs and pager share one state, so a tab can be chosen by tapping it or by swiping. The weather
    // tab only exists while the weather ring is on, since only then is a forecast downloaded. What
    // the place looks like today comes first, so the app opens on it; the widget's setup follows,
    // and is where editing a widget from the home screen starts.
    val tabs = buildList {
        if (settings.showWeather) add(R.string.tab_weather)
        add(R.string.tab_times)
        add(R.string.tab_settings)
        add(R.string.tab_preview)
    }
    // Page count and page keys read the same state, so the pager never sees a count and keys from
    // two different tab lists while the weather tab comes or goes.
    val currentTabs by rememberUpdatedState(tabs)
    val pagerState = rememberPagerState(initialPage = if (startOnSettings) tabs.indexOf(R.string.tab_settings) else 0) {
        currentTabs.size
    }
    val currentTab = tabs.getOrNull(pagerState.currentPage)
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    fun report(message: String) {
        scope.launch { snackbar.showSnackbar(message) }
    }
    val resetDone = stringResource(R.string.reset_done)
    val settingsFile = rememberSettingsFileActions(widgetId, viewModel, ::report)
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    if (confirmReset) {
        ResetDialog(
            onReset = {
                viewModel.resetToDefaults()
                report(resetDone)
            },
            onDismiss = { confirmReset = false },
        )
    }
    ConfigScaffold(
        subtitle = subtitle,
        actions = { AppMenu() },
        snackbarHost = { SnackbarHost(snackbar) },
        tabs = {
            PrimaryTabRow(selectedTabIndex = pagerState.currentPage) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        // Long titles shrink to one line rather than wrap, now that four tabs share the width.
                        text = {
                            Text(
                                stringResource(title),
                                maxLines = 1,
                                autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = LocalTextStyle.current.fontSize),
                            )
                        },
                    )
                }
            }
        },
        bottomBar = {
            if (currentTab == R.string.tab_settings) {
                Surface(tonalElevation = 3.dp) {
                    Button(
                        onClick = { viewModel.save(onDone) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        },
    ) { padding ->
        // Keyed by tab, so switching the weather ring on or off (which adds or removes the first tab)
        // keeps the settings tab in view instead of shifting to its neighbor. All tabs stay composed:
        // otherwise a tab is built only when it slides into view, which stalls a frame mid-swipe.
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = MAX_TABS - 1,
            key = { page -> currentTabs[page] },
            verticalAlignment = Alignment.Top,
        ) { page ->
            when (currentTabs[page]) {
                R.string.tab_preview -> PreviewTab(settings, padding)
                R.string.tab_times -> TimesTab(settings, padding)
                R.string.tab_weather -> WeatherTab(settings, padding)
                else -> SettingsTab(widgetId, settings, viewModel, settingsFile, padding, onReset = { confirmReset = true })
            }
        }
    }
}

/** Weather, times, settings and preview. */
private const val MAX_TABS = 4
